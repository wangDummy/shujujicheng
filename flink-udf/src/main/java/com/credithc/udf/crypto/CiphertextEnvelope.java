package com.credithc.udf.crypto;

import com.credithc.udf.util.Base64s;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 可配置密文信封。支持业务线自定义分隔符 / 段数 / 字段下标。
 *
 * <p>常见格式：
 * <pre>
 *   encv1$&lt;Base64URL(iv)&gt;$&lt;Base64URL(cipher)&gt;   # 3 段：key $ iv $ cipher
 *   encv1|&lt;iv&gt;|&lt;cipher&gt;                          # 自定义分隔符
 *   encv1:&lt;cipher&gt;                                 # 2 段：无 IV（IV 走前缀或固定）
 *   AES-256-CBC$encv1$&lt;iv&gt;$&lt;cipher&gt;               # 4 段：算法 $ key $ iv $ cipher
 * </pre>
 *
 * <p>配置项见 {@code decrypt.envelope.*}。
 */
public final class CiphertextEnvelope implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String keyId;
    private final byte[] iv;
    private final String cipherText;
    private final String algorithm;
    private final String raw;

    private CiphertextEnvelope(String keyId, byte[] iv, String cipherText, String algorithm, String raw) {
        this.keyId = keyId;
        this.iv = iv;
        this.cipherText = cipherText;
        this.algorithm = algorithm;
        this.raw = raw;
    }

    public String keyId() {
        return keyId;
    }

    public byte[] iv() {
        return iv;
    }

    public String cipherText() {
        return cipherText;
    }

    public String algorithm() {
        return algorithm;
    }

    public String raw() {
        return raw;
    }

    /**
     * 解析器配置。
     */
    public static final class Spec implements Serializable {
        private static final long serialVersionUID = 1L;

        public final boolean enabled;
        public final String separator;
        public final int partCount;
        public final int keyIndex;
        public final int ivIndex;
        public final int cipherIndex;
        public final int algorithmIndex;
        public final String ivEncoding;
        public final String cipherEncoding;
        public final boolean strict;

        public Spec(boolean enabled, String separator, int partCount,
                    int keyIndex, int ivIndex, int cipherIndex, int algorithmIndex,
                    String ivEncoding, String cipherEncoding, boolean strict) {
            this.enabled = enabled;
            this.separator = separator == null || separator.isEmpty() ? "$" : separator;
            this.partCount = partCount;
            this.keyIndex = keyIndex;
            this.ivIndex = ivIndex;
            this.cipherIndex = cipherIndex;
            this.algorithmIndex = algorithmIndex;
            this.ivEncoding = normalizeEnc(ivEncoding);
            this.cipherEncoding = normalizeEnc(cipherEncoding);
            this.strict = strict;
        }

        public static Spec legacy() {
            // 关闭信封：整串就是密文（可选外部 key 列）
            return new Spec(false, "$", 0, -1, -1, 0, -1, "base64url", "base64", true);
        }
    }

    /**
     * @param payload 整段密文字段
     * @param spec    信封规格；enabled=false 时只把整串当 cipher
     */
    public static CiphertextEnvelope parse(String payload, Spec spec) {
        if (payload == null) {
            payload = "";
        }
        String trimmed = payload.trim();
        if (spec == null || !spec.enabled) {
            return new CiphertextEnvelope(null, null, trimmed, null, payload);
        }

        String sep = spec.separator;
        // 按字面分隔符切分（不做正则）
        String[] parts = splitLiteral(trimmed, sep);
        if (spec.strict && spec.partCount > 0 && parts.length != spec.partCount) {
            throw new IllegalArgumentException("envelope part count mismatch: expected="
                    + spec.partCount + ", actual=" + parts.length + ", payload=" + mask(trimmed));
        }
        if (parts.length == 0) {
            throw new IllegalArgumentException("empty ciphertext");
        }

        String keyId = pick(parts, spec.keyIndex);
        String cipher = pick(parts, spec.cipherIndex);
        if (cipher == null || cipher.isEmpty()) {
            throw new IllegalArgumentException("envelope missing cipher part at index "
                    + spec.cipherIndex + ", payload=" + mask(trimmed));
        }
        byte[] iv = null;
        if (spec.ivIndex >= 0) {
            String ivPart = pick(parts, spec.ivIndex);
            if (ivPart != null && !ivPart.isEmpty()) {
                iv = decodeField(ivPart, spec.ivEncoding);
            }
        }
        String algo = pick(parts, spec.algorithmIndex);
        return new CiphertextEnvelope(keyId, iv, cipher, algo, payload);
    }

    private static String[] splitLiteral(String input, String sep) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        int idx;
        while ((idx = input.indexOf(sep, start)) >= 0) {
            out.add(input.substring(start, idx));
            start = idx + sep.length();
        }
        out.add(input.substring(start));
        return out.toArray(new String[0]);
    }

    private static String pick(String[] parts, int index) {
        if (index < 0 || index >= parts.length) {
            return null;
        }
        String v = parts[index];
        return v == null ? null : v.trim();
    }

    /** 解码 IV / cipher 字段（支持 base64 / base64url / hex）。 */
    public static byte[] decodeField(String value, String encoding) {
        String enc = normalizeEnc(encoding);
        if (value == null || value.isEmpty()) {
            return new byte[0];
        }
        if ("hex".equals(enc)) {
            return hexDecode(value);
        }
        if ("raw".equals(enc) || "utf8".equals(enc)) {
            return value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }
        // base64 / base64url：Base64s 已兼容 URL-safe
        return Base64s.decode(value);
    }

    private static String normalizeEnc(String encoding) {
        if (encoding == null || encoding.trim().isEmpty()) {
            return "base64url";
        }
        String e = encoding.trim().toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
        if ("base64url".equals(e) || "base64urlnopad".equals(e)) {
            return "base64url";
        }
        if ("base64".equals(e) || "std".equals(e)) {
            return "base64";
        }
        if ("hex".equals(e)) {
            return "hex";
        }
        if ("raw".equals(e) || "utf8".equals(e)) {
            return "raw";
        }
        return e;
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

    private static String mask(String s) {
        if (s == null || s.length() <= 12) {
            return s;
        }
        return s.substring(0, 8) + "...(len=" + s.length() + ")";
    }
}
