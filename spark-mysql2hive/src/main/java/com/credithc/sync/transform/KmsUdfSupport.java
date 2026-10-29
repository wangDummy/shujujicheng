package com.credithc.sync.transform;

import com.credithc.sync.kms.GatewayKeyClient;
import com.credithc.sync.kms.KmsClients;

import java.io.Serializable;

/** Shared KMS client for UDFs (static cache). */
final class KmsUdfSupport implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String gatewayUrl;
    private final String gatewayToken;
    private final long cacheTtlMs;

    KmsUdfSupport(String gatewayUrl, String gatewayToken, long cacheTtlMs) {
        this.gatewayUrl = gatewayUrl == null ? "" : gatewayUrl.trim();
        this.gatewayToken = gatewayToken == null ? "" : gatewayToken.trim();
        this.cacheTtlMs = cacheTtlMs;
    }

    GatewayKeyClient client() {
        return KmsClients.get(gatewayUrl, gatewayToken, cacheTtlMs);
    }
}
