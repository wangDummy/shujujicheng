package com.credithc.udf.kms;

import java.io.Serializable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Process-wide shared {@link GatewayKeyClient} so kms_get_key / kms_get_key_id /
 * kms_gcm_aad share one DEK+keyId cache.
 *
 * <p>Resolution order: explicit args → UDF/context map → JVM system properties → env.
 * Empty URL falls back to env/properties singleton ("env" key).
 */
public final class KmsClients implements Serializable {

    private static final long serialVersionUID = 1L;

    private static final String ENV_KEY = "env";

    private static final ConcurrentHashMap<String, GatewayKeyClient> SHARED =
            new ConcurrentHashMap<String, GatewayKeyClient>();

    private KmsClients() {
    }

    /** Existing entry point: url/token empty → env/properties singleton. */
    public static GatewayKeyClient get(String url, String token, long cacheTtlMs) {
        return get(url, token, cacheTtlMs, null);
    }

    /**
     * @param overlay optional keys from UDF context / pipeline config:
     *                kms.gateway.url, kms.gateway.token, kms.cache.ttl.seconds
     */
    public static GatewayKeyClient get(String url, String token, long cacheTtlMs, Map<String, String> overlay) {
        String u = firstNonEmpty(url, mapGet(overlay, "kms.gateway.url"), prop("kms.gateway.url"), env("KMS_GATEWAY_URL"));
        String t = firstNonEmpty(token, mapGet(overlay, "kms.gateway.token"), prop("kms.gateway.token"), env("KMS_GATEWAY_TOKEN"));
        long ttl = cacheTtlMs > 0 ? cacheTtlMs : resolveTtl(overlay);

        if (u == null || u.isEmpty()) {
            throw new IllegalArgumentException(missingUrlMessage());
        }

        String key = u + "|" + (t == null ? "" : t) + "|" + ttl;
        GatewayKeyClient c = SHARED.get(key);
        if (c == null) {
            c = new GatewayKeyClient(u, t == null ? "" : t, ttl);
            GatewayKeyClient prev = SHARED.putIfAbsent(key, c);
            if (prev != null) {
                c = prev;
            }
        }
        return c;
    }

    public static String missingUrlMessage() {
        return "KMS gateway URL is required. Configure one of: "
                + "env KMS_GATEWAY_URL | -Dkms.gateway.url | pipeline/UDF key kms.gateway.url. "
                + "These must be visible to the Flink TaskManager process "
                + "(export on every TM node, or env.java.opts in flink-conf.yaml).";
    }

    private static long resolveTtl(Map<String, String> overlay) {
        String s = firstNonEmpty(mapGet(overlay, "kms.cache.ttl.seconds"),
                prop("kms.cache.ttl.seconds"), env("KMS_CACHE_TTL_SECONDS"));
        if (s == null) {
            return 0L; // GatewayKeyClient default 30min
        }
        try {
            return Math.max(30L, Long.parseLong(s.trim())) * 1000L;
        } catch (Exception e) {
            return 0L;
        }
    }

    private static String mapGet(Map<String, String> map, String key) {
        if (map == null) {
            return null;
        }
        return map.get(key);
    }

    private static String prop(String key) {
        return System.getProperty(key);
    }

    private static String env(String key) {
        return System.getenv(key);
    }

    private static String firstNonEmpty(String... vs) {
        for (String v : vs) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return null;
    }

    /** For tests: clear shared clients so env-configured singleton can be re-checked. */
    public static void clearForTests() {
        SHARED.clear();
    }

    /** For tests: number of shared clients currently held. */
    public static int sizeForTests() {
        return SHARED.size();
    }
}
