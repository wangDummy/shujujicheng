package com.credithc.kmsgw;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Simple token-bucket style QPS limiter (per process).
 * Config: rate.limit.qps, rate.limit.burst
 */
public final class RateLimiter {

    private final long nanosPerPermit;
    private final long burst;
    private final AtomicLong lastRefillNanos = new AtomicLong(System.nanoTime());
    private final AtomicLong permits = new AtomicLong();
    private final AtomicLong granted = new AtomicLong();
    private final AtomicLong rejected = new AtomicLong();

    public RateLimiter(int qps, int burst) {
        int q = Math.max(1, qps);
        this.nanosPerPermit = 1_000_000_000L / q;
        this.burst = Math.max(q, burst);
        this.permits.set(this.burst);
    }

    public boolean tryAcquire() {
        refill();
        while (true) {
            long p = permits.get();
            if (p <= 0) {
                rejected.incrementAndGet();
                return false;
            }
            if (permits.compareAndSet(p, p - 1)) {
                granted.incrementAndGet();
                return true;
            }
        }
    }

    private void refill() {
        long now = System.nanoTime();
        long last = lastRefillNanos.get();
        long elapsed = now - last;
        if (elapsed < nanosPerPermit) {
            return;
        }
        if (!lastRefillNanos.compareAndSet(last, now)) {
            return;
        }
        long add = elapsed / nanosPerPermit;
        if (add > 0) {
            permits.set(Math.min(burst, permits.addAndGet(add)));
        }
    }

    public long grantedCount() {
        return granted.get();
    }

    public long rejectedCount() {
        return rejected.get();
    }

    public long permits() {
        return permits.get();
    }

    public String snapshot() {
        return "qpsGranted=" + granted.get() + ",qpsRejected=" + rejected.get()
                + ",permits=" + permits.get();
    }
}
