package com.credithc.kmsgw.kms;

import java.io.Serializable;

/**
 * encvN mapping entry (KMS metadata). Plaintext DEK is never stored here.
 */
public final class EncvConfig implements Serializable {

    private static final long serialVersionUID = 1L;

    public final String id;
    public final String region;
    public final String projectId;
    public final String keyId;
    public final String cipherTransformation;
    public final String dataKeyCiphertext;
    public final String datakeyCipherLength;
    public final String additionalAuthenticatedData;
    /**
     * Optional: AES-GCM salt (or other secret) encrypted with the datakey.
     * Hex of (iv(12) || cipher||tag). If set, /v1/dek returns plaintext salt, not DEK.
     */
    public final String saltCiphertext;

    public EncvConfig(String id, String region, String projectId, String keyId,
                      String cipherTransformation, String dataKeyCiphertext,
                      String datakeyCipherLength, String additionalAuthenticatedData) {
        this(id, region, projectId, keyId, cipherTransformation, dataKeyCiphertext,
                datakeyCipherLength, additionalAuthenticatedData, null);
    }

    public EncvConfig(String id, String region, String projectId, String keyId,
                      String cipherTransformation, String dataKeyCiphertext,
                      String datakeyCipherLength, String additionalAuthenticatedData,
                      String saltCiphertext) {
        this.id = id;
        this.region = region;
        this.projectId = projectId;
        this.keyId = keyId;
        this.cipherTransformation = cipherTransformation;
        this.dataKeyCiphertext = dataKeyCiphertext;
        this.datakeyCipherLength = datakeyCipherLength;
        this.additionalAuthenticatedData = additionalAuthenticatedData;
        this.saltCiphertext = saltCiphertext;
    }

    public boolean hasSalt() {
        return saltCiphertext != null && !saltCiphertext.trim().isEmpty();
    }

    public String endpoint() {
        return "https://kms." + region + ".myhuaweicloud.com";
    }

    public void validate() {
        if (region == null || region.isEmpty()) {
            throw new IllegalArgumentException(id + ".region is required");
        }
        if (projectId == null || projectId.isEmpty()) {
            throw new IllegalArgumentException(id + ".project_id is required");
        }
        if (keyId == null || keyId.isEmpty()) {
            throw new IllegalArgumentException(id + ".key_id is required");
        }
        if (dataKeyCiphertext == null || dataKeyCiphertext.isEmpty()) {
            throw new IllegalArgumentException(id + ".data_key_ciphertext is required");
        }
        if (datakeyCipherLength == null || datakeyCipherLength.isEmpty()) {
            throw new IllegalArgumentException(id + ".datakey_cipher_length is required");
        }
    }

    @Override
    public String toString() {
        return "EncvConfig{" + id + ", region=" + region + ", keyId=" + keyId
                + ", algo=" + cipherTransformation
                + ", datakeyCipherLength=" + datakeyCipherLength
                + ", cipherLen=" + (dataKeyCiphertext == null ? 0 : dataKeyCiphertext.length() / 2)
                + "}";
    }
}
