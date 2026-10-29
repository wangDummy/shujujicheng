package com.credithc.sync.transform;

import org.apache.spark.sql.api.java.UDF1;

import java.io.Serializable;

/** kms_get_key_id(encvid) -> KMS key_id (same cache as DEK). */
public final class KmsGetKeyIdUdf implements UDF1<String, String>, Serializable {

    private static final long serialVersionUID = 1L;
    private final KmsUdfSupport support;

    public KmsGetKeyIdUdf(String gatewayUrl, String gatewayToken, long cacheTtlMs) {
        this.support = new KmsUdfSupport(gatewayUrl, gatewayToken, cacheTtlMs);
    }

    @Override
    public String call(String encvid) {
        if (encvid == null || encvid.trim().isEmpty()) {
            return null;
        }
        String kid = support.client().getKeyInfo(encvid.trim()).keyId;
        if (kid == null || kid.isEmpty()) {
            throw new IllegalStateException("gateway response missing key_id for " + encvid);
        }
        return kid;
    }
}
