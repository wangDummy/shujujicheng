package com.credithc.udf.api;

import java.io.Serializable;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * 解密 API / KMS 返回的密钥材料。
 *
 * <p>key_material 模式下用于本地解密；remote_decrypt 模式下 material 可为空，
 * 明文直接由 {@code plaintext} 承载。
 */
public final class KeyMaterial implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String keyId;
    private final byte[] secretKey;
    private final String algorithm;
    private final long ttlSeconds;
    private final String plaintext;
    private final Map<String, String> attributes;

    private KeyMaterial(Builder b) {
        this.keyId = b.keyId;
        this.secretKey = b.secretKey;
        this.algorithm = b.algorithm;
        this.ttlSeconds = b.ttlSeconds;
        this.plaintext = b.plaintext;
        this.attributes = Collections.unmodifiableMap(new HashMap<String, String>(b.attributes));
    }

    public String keyId() {
        return keyId;
    }

    public byte[] secretKey() {
        return secretKey;
    }

    public String algorithm() {
        return algorithm;
    }

    public long ttlSeconds() {
        return ttlSeconds;
    }

    /** remote_decrypt 模式下，API 直接返回的明文。 */
    public String plaintext() {
        return plaintext;
    }

    public Map<String, String> attributes() {
        return attributes;
    }

    public boolean hasSecretKey() {
        return secretKey != null && secretKey.length > 0;
    }

    public static Builder builder(String keyId) {
        return new Builder(keyId);
    }

    public static final class Builder {
        private final String keyId;
        private byte[] secretKey;
        private String algorithm = "AES";
        private long ttlSeconds = 0L;
        private String plaintext;
        private final Map<String, String> attributes = new HashMap<String, String>();

        private Builder(String keyId) {
            this.keyId = keyId;
        }

        public Builder secretKey(byte[] secretKey) {
            this.secretKey = secretKey;
            return this;
        }

        public Builder algorithm(String algorithm) {
            if (algorithm != null && !algorithm.trim().isEmpty()) {
                this.algorithm = algorithm.trim();
            }
            return this;
        }

        public Builder ttlSeconds(long ttlSeconds) {
            this.ttlSeconds = ttlSeconds;
            return this;
        }

        public Builder plaintext(String plaintext) {
            this.plaintext = plaintext;
            return this;
        }

        public Builder attribute(String k, String v) {
            if (k != null && v != null) {
                attributes.put(k, v);
            }
            return this;
        }

        public KeyMaterial build() {
            return new KeyMaterial(this);
        }
    }
}
