package com.credithc.sync.kms;

import java.io.Serializable;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Process-wide shared {@link GatewayKeyClient} (one per url+token) so
 * kms_get_key / kms_get_key_id / kms_gcm_aad share one DEK+keyId cache.
 */
public final class KmsClients implements Serializable {

    private static final long serialVersionUID = 1L;

    private static final ConcurrentHashMap<String, GatewayKeyClient> SHARED =
            new ConcurrentHashMap<String, GatewayKeyClient>();

    private KmsClients() {
    }

    public static GatewayKeyClient get(String url, String token, long cacheTtlMs) {
        String u = url == null ? "" : url.trim();
        String t = token == null ? "" : token.trim();
        if (u.isEmpty()) {
            // fall back to env on this JVM
            return GatewayKeyClient.fromEnv();
        }
        String key = u + "|" + t + "|" + cacheTtlMs;
        GatewayKeyClient c = SHARED.get(key);
        if (c == null) {
            c = new GatewayKeyClient(u, t, cacheTtlMs);
            GatewayKeyClient prev = SHARED.putIfAbsent(key, c);
            if (prev != null) {
                c = prev;
            }
        }
        return c;
    }
}
