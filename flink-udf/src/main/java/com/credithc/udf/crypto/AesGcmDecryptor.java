package com.credithc.udf.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * AES-GCM decrypt. Envelope: encvid$iv$cipher (iv/cipher Base64URL).
 * Mirrors Spark com.credithc.sync.crypto.AesGcmDecryptor.
 */
public final class AesGcmDecryptor {

    private static final char NUL = (char) 0;

    private AesGcmDecryptor() {
    }

    /**
     * @param envelope encvid$iv$cipher
     * @param key 16/24/32 byte DEK
     * @param aad nullable; business uses version + NUL + keyId + NUL + context
     */
    public static byte[] decryptEnvelope(String envelope, byte[] key, byte[] aad) {
        if (envelope == null || envelope.trim().isEmpty()) {
            throw new IllegalArgumentException("envelope is empty");
        }
        if (key == null || !(key.length == 16 || key.length == 24 || key.length == 32)) {
            throw new IllegalArgumentException("key must be 16/24/32 bytes");
        }
        String[] p = envelope.trim().split("\\$");
        if (p.length < 3) {
            throw new IllegalArgumentException("envelope must be encvid$iv$cipher, nparts=" + p.length);
        }
        byte[] iv = b64url(p[p.length - 2]);
        byte[] body = b64url(p[p.length - 1]);
        return decrypt(iv, body, key, aad);
    }

    /** body = cipher||tag (GCM). */
    public static byte[] decrypt(byte[] iv, byte[] body, byte[] key, byte[] aad) {
        try {
            javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            javax.crypto.spec.SecretKeySpec ks = new javax.crypto.spec.SecretKeySpec(key, "AES");
            javax.crypto.spec.GCMParameterSpec spec = new javax.crypto.spec.GCMParameterSpec(128, iv);
            c.init(javax.crypto.Cipher.DECRYPT_MODE, ks, spec);
            if (aad != null && aad.length > 0) {
                c.updateAAD(aad);
            }
            return c.doFinal(body);
        } catch (javax.crypto.AEADBadTagException e) {
            throw new IllegalStateException("GCM Tag mismatch (wrong DEK / AAD / cipher layout)", e);
        } catch (Exception e) {
            throw new IllegalStateException("GCM decrypt failed: " + e.getMessage(), e);
        }
    }

    /** version + NUL + keyId + NUL + context */
    public static byte[] compositeAad(String version, String keyId, String context) {
        return utf8(compositeAadString(version, keyId, context));
    }

    public static String compositeAadString(String version, String keyId, String context) {
        if (version == null || keyId == null || context == null) {
            throw new IllegalArgumentException("gcm_aad requires version, keyId, context");
        }
        return version + NUL + keyId + NUL + context;
    }

    public static byte[] utf8(String s) {
        return s == null ? null : s.getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] b64url(String s) {
        String t = s.trim().replace('-', '+').replace('_', '/');
        int mod = t.length() % 4;
        if (mod > 0) {
            t = t + "====".substring(mod);
        }
        return Base64.getDecoder().decode(t);
    }
}
