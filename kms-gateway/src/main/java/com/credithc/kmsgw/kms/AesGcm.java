package com.credithc.kmsgw.kms;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-GCM for salt (or other material) wrapped by datakey.
 * Layout: iv(12) || ciphertext||tag  (hex or raw).
 */
public final class AesGcm {

    private AesGcm() {
    }

    public static byte[] decrypt(byte[] dek, byte[] ivAndCipher) throws Exception {
        if (dek == null || dek.length == 0) {
            throw new IllegalArgumentException("dek empty");
        }
        if (ivAndCipher == null || ivAndCipher.length <= 12) {
            throw new IllegalArgumentException("salt cipher too short");
        }
        byte[] iv = new byte[12];
        System.arraycopy(ivAndCipher, 0, iv, 0, 12);
        byte[] body = new byte[ivAndCipher.length - 12];
        System.arraycopy(ivAndCipher, 12, body, 0, body.length);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(normalize(dek), "AES"), new GCMParameterSpec(128, iv));
        return c.doFinal(body);
    }

    public static byte[] encrypt(byte[] dek, byte[] plain, byte[] iv) throws Exception {
        if (iv == null || iv.length != 12) {
            throw new IllegalArgumentException("iv must be 12 bytes");
        }
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(normalize(dek), "AES"), new GCMParameterSpec(128, iv));
        byte[] body = c.doFinal(plain);
        byte[] out = new byte[12 + body.length];
        System.arraycopy(iv, 0, out, 0, 12);
        System.arraycopy(body, 0, out, 12, body.length);
        return out;
    }

    /** AES key must be 16/24/32 bytes — no silent pad/truncate. */
    private static byte[] normalize(byte[] key) {
        if (key == null || key.length == 0) {
            throw new IllegalArgumentException("AES key empty");
        }
        if (key.length == 16 || key.length == 24 || key.length == 32) {
            return key;
        }
        throw new IllegalArgumentException(
                "AES key length must be 16, 24 or 32 bytes, got " + key.length
                        + " — use CreateDatakey datakey_length=256 (32-byte DEK)");
    }
}
