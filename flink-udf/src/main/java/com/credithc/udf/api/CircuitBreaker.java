package com.credithc.udf.api;

/**
 * 熔断器：连续失败达到阈值后打开，打开期间快速失败，避免雪崩拖垮 Flink 任务。
 *
 * <pre>
 * CLOSED --(failure &gt;= threshold)--> OPEN --(timeout)--> HALF_OPEN --(success)--> CLOSED
 * </pre>
 */
public final class CircuitBreaker {

    private enum State {CLOSED, OPEN, HALF_OPEN}

    private final int failureThreshold;
    private final long openMs;

    private State state = State.CLOSED;
    private int consecutiveFailures = 0;
    private long openUntil = 0L;

    public CircuitBreaker(int failureThreshold, long openMs) {
        this.failureThreshold = Math.max(1, failureThreshold);
        this.openMs = Math.max(100L, openMs);
    }

    public synchronized boolean allow() {
        long now = System.currentTimeMillis();
        if (state == State.OPEN) {
            if (now >= openUntil) {
                state = State.HALF_OPEN;
                return true;
            }
            return false;
        }
        return true;
    }

    public synchronized void onSuccess() {
        consecutiveFailures = 0;
        state = State.CLOSED;
    }

    public synchronized void onFailure() {
        consecutiveFailures++;
        if (state == State.HALF_OPEN || consecutiveFailures >= failureThreshold) {
            state = State.OPEN;
            openUntil = System.currentTimeMillis() + openMs;
        }
    }

    public synchronized boolean isOpen() {
        return state == State.OPEN && System.currentTimeMillis() < openUntil;
    }

    public synchronized String snapshot() {
        return "CircuitBreaker{state=" + state + ", failures=" + consecutiveFailures
                + ", openUntil=" + openUntil + '}';
    }
}
