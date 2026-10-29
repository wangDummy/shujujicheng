package com.credithc.udf.api;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 简单令牌桶限流，保护解密接口不被并行子任务打爆。
 *
 * <p>线程安全；tryAcquire 非阻塞，拿不到令牌直接失败，由调用方决定快速失败还是退避。
 */
public final class RateLimiter {

    private final double permitsPerSecond;
    private final double maxPermits;
    private double storedPermits;
    private long lastRefillNanos;

    public RateLimiter(double permitsPerSecond) {
        if (permitsPerSecond <= 0) {
            throw new IllegalArgumentException("permitsPerSecond must be > 0");
        }
        this.permitsPerSecond = permitsPerSecond;
        this.maxPermits = Math.max(1.0, permitsPerSecond);
        this.storedPermits = maxPermits;
        this.lastRefillNanos = System.nanoTime();
    }

    public synchronized boolean tryAcquire() {
        refill();
        if (storedPermits >= 1.0) {
            storedPermits -= 1.0;
            return true;
        }
        return false;
    }

    public synchronized boolean tryAcquire(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + Math.max(0L, timeoutMs);
        while (true) {
            if (tryAcquire()) {
                return true;
            }
            long now = System.currentTimeMillis();
            if (now >= deadline) {
                return false;
            }
            long sleep = Math.min(5L, deadline - now);
            Thread.sleep(Math.max(1L, sleep));
        }
    }

    private void refill() {
        long now = System.nanoTime();
        double elapsedSec = (now - lastRefillNanos) / 1_000_000_000.0;
        if (elapsedSec <= 0) {
            return;
        }
        double add = elapsedSec * permitsPerSecond;
        storedPermits = Math.min(maxPermits, storedPermits + add);
        lastRefillNanos = now;
    }

    public double permitsPerSecond() {
        return permitsPerSecond;
    }

    /** 统计拒绝次数，便于观测。 */
    public static final class Metrics {
        public final AtomicLong acquired = new AtomicLong();
        public final AtomicLong rejected = new AtomicLong();
    }
}
