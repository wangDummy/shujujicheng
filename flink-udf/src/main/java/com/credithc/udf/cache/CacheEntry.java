package com.credithc.udf.cache;

import com.credithc.udf.api.KeyMaterial;

import java.io.Serializable;

/**
 * 单个解密 Key 的缓存条目。
 *
 * <p>时间戳单位统一为毫秒，便于 TTL / 空闲淘汰 / 失败退避计算。
 */
public final class CacheEntry implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String keyId;
    private volatile KeyState state;
    private volatile KeyMaterial material;
    private volatile long createdAt;
    private volatile long writeAt;
    private volatile long lastAccessAt;
    private volatile long expireAt;
    private volatile long retryAt;
    private volatile int failCount;
    private volatile String lastError;

    private CacheEntry(String keyId, KeyState state) {
        this.keyId = keyId;
        this.state = state;
        long now = System.currentTimeMillis();
        this.createdAt = now;
        this.writeAt = now;
        this.lastAccessAt = now;
    }

    public static CacheEntry resolving(String keyId) {
        return new CacheEntry(keyId, KeyState.RESOLVING);
    }

    public static CacheEntry failed(String keyId, String error, long retryAt, int failCount) {
        CacheEntry e = new CacheEntry(keyId, KeyState.FAILED);
        e.lastError = error;
        e.retryAt = retryAt;
        e.failCount = failCount;
        return e;
    }

    public String keyId() {
        return keyId;
    }

    public KeyState state() {
        return state;
    }

    public KeyMaterial material() {
        return material;
    }

    public long createdAt() {
        return createdAt;
    }

    public long writeAt() {
        return writeAt;
    }

    public long lastAccessAt() {
        return lastAccessAt;
    }

    public long expireAt() {
        return expireAt;
    }

    public long retryAt() {
        return retryAt;
    }

    public int failCount() {
        return failCount;
    }

    public String lastError() {
        return lastError;
    }

    public void markFresh(KeyMaterial mat, long ttlMillis) {
        long now = System.currentTimeMillis();
        this.material = mat;
        this.state = KeyState.FRESH;
        this.writeAt = now;
        this.lastAccessAt = now;
        this.expireAt = now + Math.max(1L, ttlMillis);
        this.failCount = 0;
        this.lastError = null;
        this.retryAt = 0L;
    }

    public void touch() {
        this.lastAccessAt = System.currentTimeMillis();
    }

    public boolean isUsable(long now) {
        return state == KeyState.FRESH && material != null && now < expireAt;
    }

    public boolean isExpired(long now) {
        return now >= expireAt;
    }

    public boolean isFailedAndBackingOff(long now) {
        return state == KeyState.FAILED && now < retryAt;
    }

    public boolean isIdle(long now, long idleEvictMs) {
        return now - lastAccessAt >= idleEvictMs;
    }

    /** 距离写入过了 ratio 比例 TTL，可触发后台刷新。 */
    public boolean isNearExpiry(long now, long ttlMillis, double ratio) {
        if (state != KeyState.FRESH) {
            return false;
        }
        long age = now - writeAt;
        return age >= (long) (ttlMillis * ratio);
    }

    @Override
    public String toString() {
        return "CacheEntry{keyId=" + keyId + ", state=" + state
                + ", failCount=" + failCount
                + ", expireAt=" + expireAt
                + ", retryAt=" + retryAt
                + ", lastError=" + lastError + '}';
    }
}
