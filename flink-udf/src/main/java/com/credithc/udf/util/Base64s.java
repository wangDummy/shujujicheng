package com.credithc.udf.util;

/** Base64 编解码（兼容 URL-safe / 无 padding，Java 8）。 */
public final class Base64s {

    private static final char[] ENCODE_TABLE =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    private static final int[] DECODE_TABLE = new int[256];

    static {
        for (int i = 0; i < DECODE_TABLE.length; i++) {
            DECODE_TABLE[i] = -1;
        }
        for (int i = 0; i < ENCODE_TABLE.length; i++) {
            DECODE_TABLE[ENCODE_TABLE[i]] = i;
        }
        DECODE_TABLE['='] = -2;
    }

    private Base64s() {
    }

    public static byte[] decode(String s) {
        if (s == null) {
            return new byte[0];
        }
        String cleaned = s.replaceAll("\\s", "");
        // URL-safe -> standard
        cleaned = cleaned.replace('-', '+').replace('_', '/');
        int len = cleaned.length();
        if (len == 0) {
            return new byte[0];
        }
        // 补齐 padding，交给 JDK（正确处理无 padding 的 Base64URL）
        int rem = len % 4;
        if (rem == 2) {
            cleaned = cleaned + "==";
        } else if (rem == 3) {
            cleaned = cleaned + "=";
        }
        try {
            return java.util.Base64.getMimeDecoder().decode(cleaned);
        } catch (IllegalArgumentException e) {
            return decodeManual(cleaned);
        }
    }

    private static byte[] decodeManual(String cleaned) {
        int len = cleaned.length();
        int pad = 0;
        if (cleaned.endsWith("==")) {
            pad = 2;
        } else if (cleaned.endsWith("=")) {
            pad = 1;
        }
        int outLen = len / 4 * 3 - pad;
        byte[] out = new byte[outLen];
        int o = 0;
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < len; i++) {
            char c = cleaned.charAt(i);
            if (c > 255 || DECODE_TABLE[c] < 0) {
                if (c == '=') {
                    break;
                }
                throw new IllegalArgumentException("invalid base64 char: " + c);
            }
            buffer = (buffer << 6) | DECODE_TABLE[c];
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                if (o < outLen) {
                    out[o++] = (byte) ((buffer >> bits) & 0xFF);
                }
            }
        }
        return out;
    }

    public static String encode(byte[] data) {
        if (data == null || data.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder((data.length + 2) / 3 * 4);
        int i = 0;
        while (i + 2 < data.length) {
            int n = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8) | (data[i + 2] & 0xFF);
            sb.append(ENCODE_TABLE[(n >> 18) & 63]);
            sb.append(ENCODE_TABLE[(n >> 12) & 63]);
            sb.append(ENCODE_TABLE[(n >> 6) & 63]);
            sb.append(ENCODE_TABLE[n & 63]);
            i += 3;
        }
        int rem = data.length - i;
        if (rem == 1) {
            int n = (data[i] & 0xFF) << 16;
            sb.append(ENCODE_TABLE[(n >> 18) & 63]);
            sb.append(ENCODE_TABLE[(n >> 12) & 63]);
            sb.append("==");
        } else if (rem == 2) {
            int n = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8);
            sb.append(ENCODE_TABLE[(n >> 18) & 63]);
            sb.append(ENCODE_TABLE[(n >> 12) & 63]);
            sb.append(ENCODE_TABLE[(n >> 6) & 63]);
            sb.append('=');
        }
        return sb.toString();
    }
}
