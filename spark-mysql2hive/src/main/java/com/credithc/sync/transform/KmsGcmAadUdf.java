package com.credithc.sync.transform;

import com.credithc.sync.crypto.AesGcmDecryptor;
import org.apache.spark.sql.api.java.UDF2;

import java.io.Serializable;

/** kms_gcm_aad(encvid, context) -> version + NUL + keyId + NUL + context */
public final class KmsGcmAadUdf implements UDF2<String, String, String>, Serializable {

    private static final long serialVersionUID = 1L;
    private final KmsUdfSupport support;

    public KmsGcmAadUdf(String gatewayUrl, String gatewayToken, long cacheTtlMs) {
        this.support = new KmsUdfSupport(gatewayUrl, gatewayToken, cacheTtlMs);
    }

    @Override
    public String call(String encvid, String context) {
        if (encvid == null || encvid.trim().isEmpty() || context == null) {
            return null;
        }
        String version = encvid.trim();
        String keyId = support.client().getKeyInfo(version).keyId;
        if (keyId == null || keyId.isEmpty()) {
            throw new IllegalStateException("gateway response missing key_id for " + version);
        }
        return AesGcmDecryptor.compositeAadString(version, keyId, context);
    }
}
