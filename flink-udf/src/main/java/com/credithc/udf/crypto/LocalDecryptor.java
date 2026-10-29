package com.credithc.udf.crypto;

import com.credithc.udf.util.Base64s;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Locale;

/**
 * 本地解密器：拿到 key material 后进程内解密。
 *
 * <p>支持布局：
 * <ul>
 *   <li>{@code iv_mode=explicit}：IV 来自信封/入参（如 encv1$iv$ct）</li>
 *   <li>{@code iv_mode=prefix}：payload = iv || cipher（旧 GCM/ CBC 前缀布局）</li>
 *   <li>{@code iv_mode=zero}：无 IV，用全 0（少见）</li>
 * </ul>
 *
 * <p>算法默认 {@code AES/CBC/PKCS5Padding}（业务 encv1 + 12 字节 IV），
 * 亦可配 {@code AES/GCM/NoPadding}。
 * CBC 需要 16 字节 IV：若业务给 12 字节，按 {@code iv_pad} 补齐或报错。
 */
public final class LocalDecryptor {

    public static final String IV_MODE_EXPLICIT = "explicit";
    public static final String IV_MODE_PREFIX = "prefix";
    public static final String IV_MODE_ZERO = "zero";

    public static final String IV_PAD_ZERO = "zero";
    public static final String IV_PAD_ERROR = "error";
    /** 左侧补 0，保留右侧（IV 在前的语义） */
    public static final String IV_PAD_LEFT_ZERO = "left_zero";
    /** 右侧补 0 */
    public static final String IV_PAD_RIGHT_ZERO = "right_zero";

    private final String algorithm;
    private final int ivBytes;
    private final int aesKeyBits;
    private final String inputEncoding;
    private final Charset outputCharset;
    private final String ivMode;
    private final String ivPad;
    private final int cipherIvRequiredBytes;

    public LocalDecryptor(String algorithm,
                          int ivBytes,
                          int aesKeyBits,
                          String inputEncoding,
                          String outputCharset) {
        this(algorithm, ivBytes, aesKeyBits, inputEncoding, outputCharset,
                IV_MODE_PREFIX, IV_PAD_ZERO);
    }

    public LocalDecryptor(String algorithm,
                          int ivBytes,
                          int aesKeyBits,
                          String inputEncoding,
                          String outputCharset,
                          String ivMode,
                          String ivPad) {
        this.algorithm = (algorithm == null || algorithm.trim().isEmpty())
                ? "AES/CBC/PKCS5Padding" : algorithm.trim();
        this.ivBytes = ivBytes > 0 ? ivBytes : 12;
        this.aesKeyBits = aesKeyBits > 0 ? aesKeyBits : 256;
        this.inputEncoding = (inputEncoding == null ? "base64" : inputEncoding.trim().toLowerCase(Locale.ROOT));
        this.outputCharset = charsetOrUtf8(outputCharset);
        this.ivMode = normalizeMode(ivMode);
        this.ivPad = normalizePad(ivPad);
        this.cipherIvRequiredBytes = this.algorithm.toUpperCase(Locale.ROOT).contains("GCM")
                ? this.ivBytes : 16;
    }

    /**
     * 解密（信封已拆出 cipher/iv）。
     *
     * @param cipherPart 密文字段（已去掉 key/iv 前缀）
     * @param secretKey  KMS 返回的密钥
     * @param explicitIv 信封里的 IV，可为 null
     */
    public String decrypt(String cipherPart, byte[] secretKey, byte[] explicitIv)
            throws GeneralSecurityException {
        if (cipherPart == null || cipherPart.isEmpty()) {
            return "";
        }
        if (secretKey == null || secretKey.length == 0) {
            throw new GeneralSecurityException("secret key is empty");
        }
        byte[] key = normalizeKey(secretKey);
        byte[] raw = decodeInput(cipherPart);
        byte[] iv = resolveIv(raw, explicitIv);
        byte[] body = stripIvFromPayload(raw, explicitIv);

        if (isGcm()) {
            return decryptGcm(body, key, iv);
        }
        return decryptCbc(body, key, iv);
    }

    /** 兼容旧调用：整段 payload 内嵌 IV 或纯密文。 */
    public String decrypt(String ciphertext, byte[] secretKey) throws GeneralSecurityException {
        return decrypt(ciphertext, secretKey, null);
    }

    public boolean isGcm() {
        return algorithm.toUpperCase(Locale.ROOT).contains("GCM");
    }

    private byte[] resolveIv(byte[] raw, byte[] explicitIv) throws GeneralSecurityException {
        if (IV_MODE_EXPLICIT.equals(ivMode)) {
            if (explicitIv == null || explicitIv.length == 0) {
                if (IV_MODE_ZERO.equals(ivMode) || IV_PAD_ZERO.equals(ivPad)) {
                    // explicit 但缺失时允许 zero 兜底（可配置为 error）
                    if (IV_PAD_ERROR.equals(ivPad)) {
                        throw new GeneralSecurityException("explicit IV is required but missing");
                    }
                }
                return fitIv(new byte[0]);
            }
            return fitIv(explicitIv);
        }
        if (IV_MODE_ZERO.equals(ivMode)) {
            return fitIv(new byte[0]);
        }
        // prefix
        int need = ivBytes;
        if (raw.length <= need) {
            throw new GeneralSecurityException("ciphertext too short for IV prefix, rawLen=" + raw.length);
        }
        byte[] iv = new byte[need];
        System.arraycopy(raw, 0, iv, 0, need);
        return fitIv(iv);
    }

    private byte[] stripIvFromPayload(byte[] raw, byte[] explicitIv) {
        if (IV_MODE_EXPLICIT.equals(ivMode) || IV_MODE_ZERO.equals(ivMode)) {
            return raw;
        }
        // prefix：去掉前缀 IV
        int need = ivBytes;
        byte[] body = new byte[raw.length - need];
        System.arraycopy(raw, need, body, 0, body.length);
        return body;
    }

    /** 把业务 IV 调整到算法需要的长度。 */
    private byte[] fitIv(byte[] iv) throws GeneralSecurityException {
        int need = Math.max(1, cipherIvRequiredBytes);
        if (iv == null || iv.length == 0) {
            if (IV_PAD_ERROR.equals(ivPad) && !IV_MODE_PREFIX.equals(ivMode)) {
                throw new GeneralSecurityException("IV is empty and iv_pad=error");
            }
            return new byte[need];
        }
        if (iv.length == need) {
            return iv;
        }
        if (iv.length > need) {
            // Never silently truncate IV — wrong length means wrong configuration.
            throw new GeneralSecurityException("IV length " + iv.length
                    + " > required " + need + " (truncate is not allowed)");
        }
        if (IV_PAD_ERROR.equals(ivPad)) {
            throw new GeneralSecurityException("IV length " + iv.length
                    + " != required " + need + " and iv_pad=error");
        }
        byte[] out = new byte[need];
        if (IV_PAD_LEFT_ZERO.equals(ivPad)) {
            // 原 IV 靠右
            System.arraycopy(iv, 0, out, need - iv.length, iv.length);
        } else {
            // zero / right_zero：原 IV 靠左
            System.arraycopy(iv, 0, out, 0, iv.length);
        }
        return out;
    }

    private byte[] normalizeKey(byte[] secretKey) {
        // AES keys must be exactly 16/24/32 bytes. Never pad or truncate —
        // that would hide KMS/config errors and produce a wrong key.
        if (secretKey == null
                || !(secretKey.length == 16 || secretKey.length == 24 || secretKey.length == 32)) {
            int len = secretKey == null ? -1 : secretKey.length;
            throw new IllegalArgumentException(
                    "AES key must be 16/24/32 bytes, got " + len);
        }
        // decrypt.cipher.aes.key.bits is an expected-size check (not a pad/truncate target).
        int expected = aesKeyBits / 8;
        if (secretKey.length != expected) {
            throw new IllegalArgumentException(
                    "AES key length " + secretKey.length + " != configured "
                            + "decrypt.cipher.aes.key.bits=" + aesKeyBits
                            + " (expected " + expected + " bytes)");
        }
        return secretKey;
    }

    private String decryptGcm(byte[] body, byte[] key, byte[] iv) throws GeneralSecurityException {
        if (body.length < 16) {
            throw new GeneralSecurityException("ciphertext too short for GCM");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        GCMParameterSpec spec = new GCMParameterSpec(128, iv);
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), spec);
        byte[] plain = cipher.doFinal(body);
        return new String(plain, outputCharset);
    }

    private String decryptCbc(byte[] body, byte[] key, byte[] iv) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(algorithm);
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        byte[] plain = cipher.doFinal(body);
        return new String(plain, outputCharset);
    }

    private byte[] decodeInput(String ciphertext) {
        if ("hex".equals(inputEncoding)) {
            return hexDecode(ciphertext);
        }
        if ("raw".equals(inputEncoding) || "utf8".equals(inputEncoding)) {
            return ciphertext.getBytes(StandardCharsets.UTF_8);
        }
        // base64 / base64url 均走 Base64s（已兼容 URL-safe）
        return Base64s.decode(ciphertext);
    }

    private static String normalizeMode(String ivMode) {
        if (ivMode == null || ivMode.trim().isEmpty()) {
            return IV_MODE_PREFIX;
        }
        String s = ivMode.trim().toLowerCase(Locale.ROOT);
        if ("explicit".equals(s) || "envelope".equals(s) || "external".equals(s)) {
            return IV_MODE_EXPLICIT;
        }
        if ("zero".equals(s) || "none".equals(s) || "fixed".equals(s)) {
            return IV_MODE_ZERO;
        }
        return IV_MODE_PREFIX;
    }

    private static String normalizePad(String ivPad) {
        if (ivPad == null || ivPad.trim().isEmpty()) {
            return IV_PAD_ZERO;
        }
        String s = ivPad.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        if ("error".equals(s) || "strict".equals(s)) {
            return IV_PAD_ERROR;
        }
        if ("left_zero".equals(s) || "left".equals(s)) {
            return IV_PAD_LEFT_ZERO;
        }
        if ("right_zero".equals(s) || "right".equals(s)) {
            return IV_PAD_RIGHT_ZERO;
        }
        return IV_PAD_ZERO;
    }

    private static Charset charsetOrUtf8(String name) {
        if (name == null || name.trim().isEmpty()) {
            return StandardCharsets.UTF_8;
        }
        try {
            return Charset.forName(name.trim());
        } catch (Exception e) {
            return StandardCharsets.UTF_8;
        }
    }

    private static byte[] hexDecode(String s) {
        String cleaned = s.replaceAll("\\s", "");
        if (cleaned.startsWith("0x") || cleaned.startsWith("0X")) {
            cleaned = cleaned.substring(2);
        }
        int len = cleaned.length();
        if (len % 2 != 0) {
            throw new IllegalArgumentException("hex length must be even");
        }
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            out[i / 2] = (byte) ((Character.digit(cleaned.charAt(i), 16) << 4)
                    + Character.digit(cleaned.charAt(i + 1), 16));
        }
        return out;
    }

    @Override
    public String toString() {
        return "LocalDecryptor{" + algorithm + ", ivBytes=" + ivBytes
                + ", ivMode=" + ivMode + ", ivPad=" + ivPad
                + ", inputEnc=" + inputEncoding + "}";
    }
}
