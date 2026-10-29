package com.credithc.sync.transform;

import com.credithc.sync.kms.GatewayKeyClient;
import org.apache.spark.sql.api.java.UDF1;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Serializable;

/**
 * kms_get_key(encv_id) -> plaintext DEK (binary) via KMS gateway.
 *
 * <p>Gateway URL/token are injected at registration time so they ship to executors
 * (YAML / env on the driver). Fallback: {@link GatewayKeyClient#fromEnv()} on the executor.
 */
public final class KmsGetKeyUdf implements UDF1<String, byte[]>, Serializable {

    private static final long serialVersionUID = 2L;
    private static final Logger LOG = LoggerFactory.getLogger(KmsGetKeyUdf.class);

    private final String gatewayUrl;
    private final String gatewayToken;
    private final long cacheTtlMs;

    private transient GatewayKeyClient client;

    /** Prefer explicit config (serialized to executors); empty fields fall back to env. */
    public KmsGetKeyUdf(String gatewayUrl, String gatewayToken, long cacheTtlMs) {
        this.gatewayUrl = gatewayUrl == null ? "" : gatewayUrl.trim();
        this.gatewayToken = gatewayToken == null ? "" : gatewayToken.trim();
        this.cacheTtlMs = cacheTtlMs;
    }

    @Override
    public byte[] call(String encvId) {
        if (encvId == null || encvId.trim().isEmpty()) {
            return null;
        }
        try {
            ensure();
            return client.getDek(encvId.trim());
        } catch (RuntimeException e) {
            throw new RuntimeException("kms_get_key failed encvid=" + encvId + ": " + e.getMessage(), e);
        }
    }

    private void ensure() {
        if (client != null) {
            return;
        }
        synchronized (this) {
            if (client == null) {
                client = com.credithc.sync.kms.KmsClients.get(gatewayUrl, gatewayToken, cacheTtlMs);
                LOG.info("KmsGetKeyUdf ready. gateway={}", client);
            }
        }
    }
}
