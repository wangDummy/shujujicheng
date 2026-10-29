package com.credithc.kmstools;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * One-time: encrypt salt with DEK (AES-GCM).
 * Output: hex(iv(12) || cipher||tag) for encv-mapping salt1.salt_ciphertext
 *
 * Supply DEK_HEX and KMS_SALT through environment variables. Never commit them.
 */
public final class EncryptSaltMain {

    public static void main(String[] args) throws Exception {
        String dekHex = requiredEnv("DEK_HEX");
        String saltValue = requiredEnv("KMS_SALT");
        if (dekHex == null || saltValue == null) {
            System.err.println("请通过 DEK_HEX 和 KMS_SALT 环境变量配置，勿写入源码");
            System.exit(2);
        }

        byte[] dek = hexDecode(dekHex);
        byte[] salt = saltValue.getBytes(StandardCharsets.UTF_8);
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(normalize(dek), "AES"), new GCMParameterSpec(128, iv));
        byte[] body = cipher.doFinal(salt);

        byte[] out = new byte[12 + body.length];
        System.arraycopy(iv, 0, out, 0, 12);
        System.arraycopy(body, 0, out, 12, body.length);

        String saltCtHex = hexEncode(out);
        System.out.println("==== SUCCESS ====");
        System.out.println("dek_bytes     = " + dek.length);
        System.out.println("salt_utf8_len = " + salt.length);
        System.out.println();
        System.out.println("salt1.salt_ciphertext=" + saltCtHex);
        System.out.println();
        System.out.println("encv-mapping 片段示例：");
        System.out.println("  salt1.data_key_ciphertext=<CreateDatakey 的 cipher_text>");
        System.out.println("  salt1.datakey_cipher_length=256");
        System.out.println("  salt1.salt_ciphertext=" + saltCtHex);
        System.out.println();
        System.out.println("用完请不要保存 DEK_HEX / SALT 明文。");
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    private static byte[] normalize(byte[] key) {
        if (key == null || key.length == 0) {
            throw new IllegalArgumentException("AES key empty");
        }
        if (key.length == 16 || key.length == 24 || key.length == 32) {
            return key;
        }
        throw new IllegalArgumentException(
                "DEK must be 16/24/32 bytes, got " + key.length
                        + " — use CreateDatakey datakey_length=256");
    }

    private static byte[] hexDecode(String s) {
        String c = s.trim();
        if (c.startsWith("0x") || c.startsWith("0X")) {
            c = c.substring(2);
        }
        int len = c.length();
        if (len % 2 != 0) {
            throw new IllegalArgumentException("hex length must be even");
        }
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            int hi = Character.digit(c.charAt(i), 16);
            int lo = Character.digit(c.charAt(i + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new IllegalArgumentException("invalid hex at " + i);
            }
            out[i / 2] = (byte) ((hi << 4) + lo);
        }
        return out;
    }

    private static String hexEncode(byte[] raw) {
        char[] hex = "0123456789abcdef".toCharArray();
        char[] out = new char[raw.length * 2];
        for (int i = 0; i < raw.length; i++) {
            int v = raw[i] & 0xFF;
            out[i * 2] = hex[v >>> 4];
            out[i * 2 + 1] = hex[v & 0x0F];
        }
        return new String(out);
    }
}
