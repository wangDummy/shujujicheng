package com.credithc.sync.kms;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Serializable;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Calls local KMS gateway POST /v1/dek (no Huawei AK/SK on this node).
 *
 * <pre>
 * export KMS_GATEWAY_URL=http://kms-gw.internal:8080
 * </pre>
 */
public final class GatewayKeyClient implements Serializable {

    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(GatewayKeyClient.class);

    private final String baseUrl;
    private final String token;
    private final int timeoutMs;
    private final ConcurrentHashMap<String, byte[]> cache = new ConcurrentHashMap<String, byte[]>();
    private final ConcurrentHashMap<String, String> keyIds = new ConcurrentHashMap<String, String>();
    private final ConcurrentHashMap<String, Long> expireAt = new ConcurrentHashMap<String, Long>();
    private final long cacheTtlMs;

    public GatewayKeyClient(String baseUrl, String token, long cacheTtlMs) {
        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("KMS_GATEWAY_URL is required");
        }
        String u = baseUrl.trim();
        if (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        this.baseUrl = u;
        this.token = token == null ? "" : token.trim();
        this.timeoutMs = 15000;
        this.cacheTtlMs = cacheTtlMs > 0 ? cacheTtlMs : (30L * 60L * 1000L);
    }

    public static GatewayKeyClient fromEnv() {
        String url = firstNonEmpty(System.getenv("KMS_GATEWAY_URL"), System.getProperty("kms.gateway.url"));
        String token = firstNonEmpty(System.getenv("KMS_GATEWAY_TOKEN"), System.getProperty("kms.gateway.token"));
        long ttl = 30L * 60L * 1000L;
        String t = firstNonEmpty(System.getenv("KMS_CACHE_TTL_SECONDS"), System.getProperty("kms.cache.ttl.seconds"));
        if (t != null) {
            try {
                ttl = Math.max(30L, Long.parseLong(t.trim())) * 1000L;
            } catch (Exception ignore) {
                // keep default
            }
        }
        return new GatewayKeyClient(url, token, ttl);
    }

    private static String firstNonEmpty(String... vs) {
        for (String v : vs) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return null;
    }

    public byte[] getDek(String encvid) {
        return getKeyInfo(encvid).dek;
    }

    /** DEK + KMS key_id（同一缓存/TTL）。 */
    public KeyInfo getKeyInfo(String encvid) {
        long now = System.currentTimeMillis();
        byte[] c = cache.get(encvid);
        Long exp = expireAt.get(encvid);
        if (c != null && exp != null && now < exp) {
            return new KeyInfo(c, keyIds.get(encvid));
        }
        synchronized (this) {
            c = cache.get(encvid);
            exp = expireAt.get(encvid);
            if (c != null && exp != null && now < exp) {
                return new KeyInfo(c, keyIds.get(encvid));
            }
            KeyInfo info = fetch(encvid);
            cache.put(encvid, info.dek);
            if (info.keyId != null) {
                keyIds.put(encvid, info.keyId);
            }
            expireAt.put(encvid, System.currentTimeMillis() + cacheTtlMs);
            return info;
        }
    }

    public static final class KeyInfo {
        public final byte[] dek;
        public final String keyId;

        public KeyInfo(byte[] dek, String keyId) {
            this.dek = dek;
            this.keyId = keyId;
        }
    }

    private void purgeExpired() {
        long now = System.currentTimeMillis();
        for (java.util.Map.Entry<String, Long> e : expireAt.entrySet()) {
            if (e.getValue() != null && now >= e.getValue()) {
                cache.remove(e.getKey());
                keyIds.remove(e.getKey());
                expireAt.remove(e.getKey());
            }
        }
    }

    private KeyInfo fetch(String encvid) {
        purgeExpired();
        try {
            URL url = new URL(baseUrl + "/v1/dek");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (!token.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token);
            }
            byte[] body = ("{\"encvid\":\"" + encvid.replace("\"", "") + "\"}").getBytes(StandardCharsets.UTF_8);
            OutputStream os = conn.getOutputStream();
            try {
                os.write(body);
            } finally {
                os.close();
            }
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String resp = readAll(in);
            if (code != 200) {
                throw new IllegalStateException("gateway HTTP " + code + ": " + resp);
            }
            String b64 = extractJsonString(resp, "dek_b64");
            if (b64 == null || b64.isEmpty()) {
                throw new IllegalStateException("gateway response missing dek_b64");
            }
            String keyId = extractJsonString(resp, "key_id");
            LOG.info("gateway dek ok encvid={}, dekBytes={}, keyId={}", encvid, b64.length(), keyId);
            return new KeyInfo(Base64.getDecoder().decode(b64.trim()), keyId);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("kms gateway call failed encvid=" + encvid + ": " + e.getMessage(), e);
        }
    }

    static String extractJsonString(String json, String field) {
        String key = "\"" + field + "\"";
        int i = json.indexOf(key);
        if (i < 0) {
            return null;
        }
        int colon = json.indexOf(':', i + key.length());
        if (colon < 0) {
            return null;
        }
        int q1 = json.indexOf('"', colon + 1);
        if (q1 < 0) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int p = q1 + 1; p < json.length(); p++) {
            char c = json.charAt(p);
            if (c == '\\' && p + 1 < json.length()) {
                sb.append(json.charAt(p + 1));
                p++;
                continue;
            }
            if (c == '"') {
                break;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) {
            return "";
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        in.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
}
