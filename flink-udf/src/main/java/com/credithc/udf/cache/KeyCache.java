package com.credithc.udf.cache;

import com.credithc.udf.api.KeyMaterial;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * 解密 Key 缓存：状态机 + TTL + 负缓存 + single-flight + 容量上限。
 *
 * <p>设计目标（对应“避免拖垮任务”）：
 * <ol>
 *   <li>同一 key 并发穿透时只打一次 API（single-flight）</li>
 *   <li>失败 key 短期负缓存，避免坏 key 风暴</li>
 *   <li>容量上限 + 空闲淘汰，限制 TaskManager 堆内存</li>
 *   <li>加载有超时，避免调用线程无限等待</li>
 * </ol>
 *
 * <p>说明：缓存位于 UDF 实例内存，不在 Flink checkpoint 状态中。故障恢复后会冷启动，
 * 重新打 API 属于预期行为，不影响正确性。
 */
public final class KeyCache implements Serializable {

    private static final long serialVersionUID = 1L;

    private final long keyTtlMillis;
    private final long idleEvictMillis;
    private final long negativeTtlMillis;
    private final int maxKeys;
    private final double refreshRatio;
    private final long resolveTimeoutMs;

    private final transient ConcurrentHashMap<String, CacheEntry> map =
            new ConcurrentHashMap<String, CacheEntry>();
    private final transient ConcurrentHashMap<String, CompletableFuture<KeyMaterial>> inFlight =
            new ConcurrentHashMap<String, CompletableFuture<KeyMaterial>>();

    private final transient AtomicLong hits = new AtomicLong();
    private final transient AtomicLong misses = new AtomicLong();
    private final transient AtomicLong loads = new AtomicLong();
    private final transient AtomicLong loadFailures = new AtomicLong();
    private final transient AtomicLong evictions = new AtomicLong();
    private final transient AtomicLong negativeHits = new AtomicLong();

    public KeyCache(long keyTtlMillis,
                    long idleEvictMillis,
                    long negativeTtlMillis,
                    int maxKeys,
                    double refreshRatio,
                    long resolveTimeoutMs) {
        this.keyTtlMillis = Math.max(1000L, keyTtlMillis);
        this.idleEvictMillis = Math.max(keyTtlMillis, idleEvictMillis);
        this.negativeTtlMillis = Math.max(0L, negativeTtlMillis);
        this.maxKeys = Math.max(16, maxKeys);
        this.refreshRatio = refreshRatio <= 0 ? 0.7 : refreshRatio;
        this.resolveTimeoutMs = Math.max(100L, resolveTimeoutMs);
    }

    /**
     * 获取密钥材料：命中则直接返回；未命中则调用 loader（只打一次 API）。
     *
     * @throws KeyLoadingException 加载失败或超时
     */
    public KeyMaterial getOrResolve(String keyId, Function<String, KeyMaterial> loader) {
        long now = System.currentTimeMillis();
        // keep memory bounded
        cleanup();

        CacheEntry entry = map.get(keyId);
        if (entry != null) {
            if (entry.isUsable(now)) {
                entry.touch();
                hits.incrementAndGet();
                maybeAsyncRefresh(keyId, entry, loader);
                return entry.material();
            }
            if (entry.isFailedAndBackingOff(now)) {
                negativeHits.incrementAndGet();
                throw new KeyLoadingException(
                        "key in negative cache, lastError=" + entry.lastError()
                                + ", retryAt=" + entry.retryAt(), false);
            }
            misses.incrementAndGet();
        } else {
            misses.incrementAndGet();
        }

        return resolveWithSingleFlight(keyId, loader);
    }

    private void maybeAsyncRefresh(final String keyId, final CacheEntry entry,
                                   final Function<String, KeyMaterial> loader) {
        if (!entry.isNearExpiry(System.currentTimeMillis(), keyTtlMillis, refreshRatio)) {
            return;
        }
        // 已有刷新在飞则跳过
        if (inFlight.containsKey(keyId)) {
            return;
        }
        CompletableFuture.runAsync(new Runnable() {
            @Override
            public void run() {
                try {
                    resolveWithSingleFlight(keyId, loader);
                } catch (Exception ignore) {
                    // 后台刷新失败不影响当前可用材料
                }
            }
        });
    }

    private KeyMaterial resolveWithSingleFlight(String keyId, Function<String, KeyMaterial> loader) {
        long now = System.currentTimeMillis();
        CacheEntry existing = map.get(keyId);
        if (existing != null && existing.isUsable(now)) {
            existing.touch();
            hits.incrementAndGet();
            return existing.material();
        }

        CompletableFuture<KeyMaterial> myFuture = new CompletableFuture<KeyMaterial>();
        CompletableFuture<KeyMaterial> existingFuture = inFlight.putIfAbsent(keyId, myFuture);
        if (existingFuture != null) {
            // 已有别人在加载，等同一个结果
            try {
                KeyMaterial mat = existingFuture.get(resolveTimeoutMs, TimeUnit.MILLISECONDS);
                hits.incrementAndGet();
                return mat;
            } catch (TimeoutException te) {
                throw new KeyLoadingException("wait in-flight resolve timeout for key=" + keyId, true);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new KeyLoadingException("interrupted waiting resolve for key=" + keyId, true);
            } catch (Exception e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                if (cause instanceof KeyLoadingException) {
                    throw (KeyLoadingException) cause;
                }
                throw new KeyLoadingException("in-flight resolve failed for key=" + keyId + ": "
                        + cause.getMessage(), true);
            }
        }

        try {
            CacheEntry resolving = CacheEntry.resolving(keyId);
            map.put(keyId, resolving);
            loads.incrementAndGet();
            KeyMaterial material = loader.apply(keyId);
            if (material == null) {
                throw new KeyLoadingException("loader returned null material for key=" + keyId, true);
            }
            long ttl = keyTtlMillis;
            if (material.ttlSeconds() > 0) {
                // API 给了更明确的过期时间时取更小值，避免缓存比密钥本身更“长寿”
                ttl = Math.min(keyTtlMillis, material.ttlSeconds() * 1000L);
            }
            resolving.markFresh(material, ttl);
            myFuture.complete(material);
            return material;
        } catch (Exception e) {
            loadFailures.incrementAndGet();
            int failCount = 0;
            CacheEntry old = map.get(keyId);
            if (old != null) {
                failCount = old.failCount() + 1;
            }
            // 失败退避：基础负缓存 TTL * 失败次数，封顶 5 分钟
            long backoff = Math.min(300_000L, negativeTtlMillis * Math.max(1, failCount));
            if (backoff <= 0) {
                backoff = 30_000L;
            }
            map.put(keyId, CacheEntry.failed(keyId, String.valueOf(e.getMessage()),
                    System.currentTimeMillis() + backoff, failCount));
            KeyLoadingException kle = (e instanceof KeyLoadingException)
                    ? (KeyLoadingException) e
                    : new KeyLoadingException("resolve key failed: " + e.getMessage(), true, e);
            myFuture.completeExceptionally(kle);
            throw kle;
        } finally {
            inFlight.remove(keyId, myFuture);
        }
    }

    /** 定期/懒惰淘汰：过期、失败、空闲、超容量。 */
    public void cleanup() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, CacheEntry>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, CacheEntry> e = it.next();
            CacheEntry v = e.getValue();
            if (v.state() == KeyState.FAILED && now < v.retryAt()) {
                // negative cache still backing off — keep it
                continue;
            }
            if (v.isExpired(now) && v.state() != KeyState.RESOLVING) {
                it.remove();
                evictions.incrementAndGet();
                continue;
            }
            if (v.isIdle(now, idleEvictMillis)) {
                it.remove();
                evictions.incrementAndGet();
            }
        }
        if (map.size() > maxKeys) {
            evictOverflow(now);
        }
    }

    private void evictOverflow(long now) {
        List<Map.Entry<String, CacheEntry>> snapshot =
                new ArrayList<Map.Entry<String, CacheEntry>>(map.entrySet());
        snapshot.sort(new Comparator<Map.Entry<String, CacheEntry>>() {
            @Override
            public int compare(Map.Entry<String, CacheEntry> a, Map.Entry<String, CacheEntry> b) {
                return Long.compare(a.getValue().lastAccessAt(), b.getValue().lastAccessAt());
            }
        });
        int toRemove = map.size() - maxKeys;
        for (int i = 0; i < toRemove && i < snapshot.size(); i++) {
            CacheEntry v = snapshot.get(i).getValue();
            if (v.state() == KeyState.RESOLVING) {
                continue;
            }
            map.remove(snapshot.get(i).getKey());
            evictions.incrementAndGet();
        }
    }

    public int size() {
        return map.size();
    }

    public Map<String, Object> metricsSnapshot() {
        Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
        m.put("size", map.size());
        m.put("hits", hits.get());
        m.put("misses", misses.get());
        m.put("loads", loads.get());
        m.put("loadFailures", loadFailures.get());
        m.put("evictions", evictions.get());
        m.put("negativeHits", negativeHits.get());
        return m;
    }

    /** Key 加载异常。 */
    public static final class KeyLoadingException extends RuntimeException {
        private final boolean retryable;

        public KeyLoadingException(String message, boolean retryable) {
            super(message);
            this.retryable = retryable;
        }

        public KeyLoadingException(String message, boolean retryable, Throwable cause) {
            super(message, cause);
            this.retryable = retryable;
        }

        public boolean isRetryable() {
            return retryable;
        }
    }
}
