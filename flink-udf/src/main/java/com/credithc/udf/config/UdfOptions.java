package com.credithc.udf.config;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * UDF 运行配置。优先级：Flink conf / Table conf（通过 open 注入） &gt; 环境变量 &gt; 默认值。
 *
 * <p>配置来源约定（任选其一即可）：
 * <ul>
 *   <li>环境变量：DECRYPT_API_URL、DECRYPT_KEY_TTL_SECONDS 等</li>
 *   <li>JVM 系统属性：-Ddecrypt.api.url=...</li>
 *   <li>作业参数：flink run -D decrypt.api.url=...</li>
 * </ul>
 */
public final class UdfOptions implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final String MODE_KEY_MATERIAL = "key_material";
    public static final String MODE_REMOTE_DECRYPT = "remote_decrypt";

    private final Map<String, String> values;

    private UdfOptions(Map<String, String> values) {
        this.values = values;
    }

    public static UdfOptions load() {
        Map<String, String> m = new HashMap<String, String>();
        putDefaults(m);
        overlayFromSystemAndEnv(m);
        return new UdfOptions(m);
    }

    public static UdfOptions load(Map<String, String> overlay) {
        Map<String, String> m = new HashMap<String, String>();
        putDefaults(m);
        overlayFromSystemAndEnv(m);
        if (overlay != null) {
            for (Map.Entry<String, String> e : overlay.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    m.put(normalizeKey(e.getKey()), e.getValue().trim());
                }
            }
        }
        return new UdfOptions(m);
    }

    private static void putDefaults(Map<String, String> m) {
        m.put("decrypt.mode", MODE_KEY_MATERIAL);
        m.put("decrypt.error.policy", ErrorPolicy.FAIL.name());
        m.put("decrypt.api.url", "");
        m.put("decrypt.api.method", "POST");
        m.put("decrypt.api.connect.timeout.ms", "2000");
        m.put("decrypt.api.read.timeout.ms", "3000");
        m.put("decrypt.api.max.retries", "2");
        m.put("decrypt.api.retry.backoff.ms", "200");
        m.put("decrypt.api.rate.per.second", "50");
        m.put("decrypt.api.circuit.failure.threshold", "5");
        m.put("decrypt.api.circuit.open.ms", "30000");
        m.put("decrypt.api.auth.header", "");
        m.put("decrypt.api.auth.value", "");
        m.put("decrypt.api.request.key.field", "key");
        m.put("decrypt.api.request.cipher.field", "ciphertext");
        m.put("decrypt.api.response.material.field", "data.keyMaterial");
        m.put("decrypt.api.response.plaintext.field", "data.plaintext");
        m.put("decrypt.api.response.code.field", "code");
        m.put("decrypt.api.response.ok.code", "0");
        // Key 轮换约 7 天；缓存 TTL 建议远小于轮换周期，并配合访问续期
        m.put("decrypt.cache.key.ttl.seconds", "21600");
        m.put("decrypt.cache.idle.evict.seconds", "86400");
        m.put("decrypt.cache.negative.ttl.seconds", "30");
        m.put("decrypt.cache.max.keys", "10000");
        m.put("decrypt.cache.refresh.ratio", "0.7");
        m.put("decrypt.cipher.algorithm", "AES/CBC/PKCS5Padding");
        m.put("decrypt.cipher.iv.bytes", "12");
        m.put("decrypt.cipher.aes.key.bits", "256"); // expected key size check (not pad/truncate)
        m.put("decrypt.cipher.input.encoding", "base64url");
        m.put("decrypt.cipher.output.charset", "UTF-8");
        // IV 来源：explicit=信封单独一段；prefix=iv||cipher；zero=无IV
        m.put("decrypt.cipher.iv.mode", "explicit");
        // CBC 需要 16 字节 IV，业务给 12 字节时：zero|left_zero|right_zero|error
        m.put("decrypt.cipher.iv.pad", "zero");
        // ---- 密文信封 encv1$iv$ct ----
        m.put("decrypt.envelope.enabled", "true");
        m.put("decrypt.envelope.separator", "$");
        m.put("decrypt.envelope.part_count", "3");
        m.put("decrypt.envelope.key_index", "0");
        m.put("decrypt.envelope.iv_index", "1");
        m.put("decrypt.envelope.cipher_index", "2");
        // 可选算法段下标，-1 表示无
        m.put("decrypt.envelope.algorithm_index", "-1");
        m.put("decrypt.envelope.iv.encoding", "base64url");
        m.put("decrypt.envelope.cipher.encoding", "base64url");
        // 段数是否严格匹配 part_count
        m.put("decrypt.envelope.strict", "true");
        // 多 KMS：keyId 前缀 -> URL，未命中走 decrypt.api.url
        // 例：encv1=https://kms1/api/v1/decrypt/resolve,encv2=https://kms2/api/v1/decrypt/resolve
        m.put("decrypt.api.url.map", "");
    }

    private static void overlayFromSystemAndEnv(Map<String, String> m) {
        for (String key : m.keySet()) {
            String sys = System.getProperty(key);
            if (sys != null && !sys.trim().isEmpty()) {
                m.put(key, sys.trim());
                continue;
            }
            String env = System.getenv(toEnvKey(key));
            if (env != null && !env.trim().isEmpty()) {
                m.put(key, env.trim());
            }
        }
    }

    private static String toEnvKey(String key) {
        return key.toUpperCase(Locale.ROOT).replace('.', '_');
    }

    private static String normalizeKey(String key) {
        String k = key.trim();
        if (k.startsWith("-D")) {
            k = k.substring(2);
        }
        return k.toLowerCase(Locale.ROOT);
    }

    public String get(String key) {
        String v = values.get(key);
        return v == null ? "" : v;
    }

    public String get(String key, String def) {
        String v = values.get(key);
        return v == null || v.isEmpty() ? def : v;
    }

    public int getInt(String key, int def) {
        String v = get(key);
        try {
            return Integer.parseInt(v.trim());
        } catch (Exception e) {
            return def;
        }
    }

    public long getLong(String key, long def) {
        String v = get(key);
        try {
            return Long.parseLong(v.trim());
        } catch (Exception e) {
            return def;
        }
    }

    public double getDouble(String key, double def) {
        String v = get(key);
        try {
            return Double.parseDouble(v.trim());
        } catch (Exception e) {
            return def;
        }
    }

    public boolean getBoolean(String key, boolean def) {
        String v = get(key);
        if (v.isEmpty()) {
            return def;
        }
        return "true".equalsIgnoreCase(v) || "1".equals(v) || "yes".equalsIgnoreCase(v);
    }

    public String mode() {
        return get("decrypt.mode", MODE_KEY_MATERIAL).toLowerCase(Locale.ROOT);
    }

    public boolean isRemoteDecryptMode() {
        return MODE_REMOTE_DECRYPT.equals(mode());
    }

    public ErrorPolicy errorPolicy() {
        return ErrorPolicy.from(get("decrypt.error.policy"), ErrorPolicy.FAIL);
    }

    public long keyTtlMillis() {
        return getLong("decrypt.cache.key.ttl.seconds", 21600L) * 1000L;
    }

    public long idleEvictMillis() {
        return getLong("decrypt.cache.idle.evict.seconds", 86400L) * 1000L;
    }

    public long negativeTtlMillis() {
        return getLong("decrypt.cache.negative.ttl.seconds", 30L) * 1000L;
    }

    public int maxCacheKeys() {
        return getInt("decrypt.cache.max.keys", 10000);
    }

    public double refreshRatio() {
        double r = getDouble("decrypt.cache.refresh.ratio", 0.7);
        if (r <= 0 || r > 1.0) {
            return 0.7;
        }
        return r;
    }

    public String apiUrl() {
        return get("decrypt.api.url", "");
    }

    /**
     * 按 keyId 前缀路由到不同 KMS；未命中返回默认 apiUrl()。
     * map 格式：{@code prefix1=url1,prefix2=url2}
     */
    public String apiUrlForKey(String keyId) {
        String def = apiUrl();
        if (keyId == null || keyId.trim().isEmpty()) {
            return def;
        }
        String map = get("decrypt.api.url.map", "");
        if (map.isEmpty()) {
            return def;
        }
        String k = keyId.trim();
        String bestPrefix = null;
        String bestUrl = null;
        for (String entry : map.split(",")) {
            String t = entry.trim();
            if (t.isEmpty()) {
                continue;
            }
            int eq = t.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String prefix = t.substring(0, eq).trim();
            String url = t.substring(eq + 1).trim();
            if (prefix.isEmpty() || url.isEmpty()) {
                continue;
            }
            if (k.startsWith(prefix)) {
                if (bestPrefix == null || prefix.length() > bestPrefix.length()) {
                    bestPrefix = prefix;
                    bestUrl = url;
                }
            }
        }
        return bestUrl != null ? bestUrl : def;
    }

    public boolean envelopeEnabled() {
        return getBoolean("decrypt.envelope.enabled", true);
    }

    public String envelopeSeparator() {
        return get("decrypt.envelope.separator", "$");
    }

    public int envelopePartCount() {
        return getInt("decrypt.envelope.part_count", 3);
    }

    public int envelopeKeyIndex() {
        return getInt("decrypt.envelope.key_index", 0);
    }

    public int envelopeIvIndex() {
        return getInt("decrypt.envelope.iv_index", 1);
    }

    public int envelopeCipherIndex() {
        return getInt("decrypt.envelope.cipher_index", 2);
    }

    public int envelopeAlgorithmIndex() {
        return getInt("decrypt.envelope.algorithm_index", -1);
    }

    public String envelopeIvEncoding() {
        return get("decrypt.envelope.iv.encoding", "base64url");
    }

    public String envelopeCipherEncoding() {
        return get("decrypt.envelope.cipher.encoding", "base64url");
    }

    public boolean envelopeStrict() {
        return getBoolean("decrypt.envelope.strict", true);
    }

    public String cipherIvMode() {
        return get("decrypt.cipher.iv.mode", "explicit");
    }

    public String cipherIvPad() {
        return get("decrypt.cipher.iv.pad", "zero");
    }

    public int connectTimeoutMs() {
        return getInt("decrypt.api.connect.timeout.ms", 2000);
    }

    public int readTimeoutMs() {
        return getInt("decrypt.api.read.timeout.ms", 3000);
    }

    public int maxRetries() {
        return Math.max(0, getInt("decrypt.api.max.retries", 2));
    }

    public long retryBackoffMs() {
        return getLong("decrypt.api.retry.backoff.ms", 200L);
    }

    public double apiRatePerSecond() {
        return getDouble("decrypt.api.rate.per.second", 50.0);
    }

    public int circuitFailureThreshold() {
        return getInt("decrypt.api.circuit.failure.threshold", 5);
    }

    public long circuitOpenMs() {
        return getLong("decrypt.api.circuit.open.ms", 30000L);
    }

    @Override
    public String toString() {
        Map<String, String> safe = new HashMap<String, String>(values);
        if (safe.containsKey("decrypt.api.auth.value")) {
            safe.put("decrypt.api.auth.value", mask(safe.get("decrypt.api.auth.value")));
        }
        return "UdfOptions" + safe;
    }

    private static String mask(String v) {
        if (v == null || v.isEmpty()) {
            return "";
        }
        return v.length() <= 4 ? "****" : v.substring(0, 2) + "****" + v.substring(v.length() - 2);
    }
}
