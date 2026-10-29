package com.credithc.udf.cache;

/**
 * Key 在缓存中的生命周期状态。
 *
 * <pre>
 *   (miss) ──resolve──► RESOLVING ──ok──► FRESH ──ttl──► EXPIRED ──reload──► RESOLVING
 *                            │                │
 *                            └──fail──► FAILED ──backoff 到期──► RESOLVING
 * </pre>
 */
public enum KeyState {
    /** 解析中（single-flight 占用）。 */
    RESOLVING,
    /** 解析成功，可直接使用。 */
    FRESH,
    /** 已过 TTL，需要重新解析。 */
    EXPIRED,
    /** 上次解析失败，处于负缓存/退避窗口。 */
    FAILED,
    /** 空闲过久，可被淘汰。 */
    IDLE
}
