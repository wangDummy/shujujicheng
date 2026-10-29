package com.credithc.udf.api;

import com.credithc.udf.config.UdfOptions;
import com.credithc.udf.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 基于 HttpURLConnection 的解密 API 客户端。
 *
 * <p>请求/响应字段名可通过 {@link UdfOptions} 配置，便于对接公司内部加解密服务，
 * 而不必改代码。自带：超时、重试、限流、熔断。
 */
public final class HttpDecryptApiClient implements DecryptApiClient {

    private final UdfOptions options;
    private final String urlOverride;
    private final RateLimiter rateLimiter;
    private final CircuitBreaker circuitBreaker;
    private volatile boolean closed = false;

    public HttpDecryptApiClient(UdfOptions options) {
        this(options, null);
    }

    /**
     * @param urlOverride 覆盖默认 KMS 地址（多 KMS / 多业务线）
     */
    public HttpDecryptApiClient(UdfOptions options, String urlOverride) {
        this.options = options;
        this.urlOverride = (urlOverride == null || urlOverride.trim().isEmpty()) ? null : urlOverride.trim();
        this.rateLimiter = new RateLimiter(options.apiRatePerSecond());
        this.circuitBreaker = new CircuitBreaker(options.circuitFailureThreshold(), options.circuitOpenMs());
    }

    @Override
    public KeyMaterial resolveKey(String key) throws DecryptApiException {
        Map<String, String> body = new LinkedHashMap<String, String>();
        body.put(options.get("decrypt.api.request.key.field", "key"), key);
        String resp = invoke(body, "resolveKey");
        return parseKeyMaterial(key, resp);
    }

    @Override
    public String decryptRemote(String ciphertext, String key) throws DecryptApiException {
        Map<String, String> body = new LinkedHashMap<String, String>();
        body.put(options.get("decrypt.api.request.key.field", "key"), key);
        body.put(options.get("decrypt.api.request.cipher.field", "ciphertext"), ciphertext);
        String resp = invoke(body, "decryptRemote");
        ensureOkCode(resp);
        String plainField = options.get("decrypt.api.response.plaintext.field", "data.plaintext");
        String plain = Json.getString(resp, plainField);
        if (plain == null) {
            throw new DecryptApiException("decrypt API response missing field: " + plainField, false);
        }
        return plain;
    }

    private KeyMaterial parseKeyMaterial(String key, String resp) throws DecryptApiException {
        ensureOkCode(resp);
        String matField = options.get("decrypt.api.response.material.field", "data.keyMaterial");
        String mat = Json.getString(resp, matField);
        if (mat == null || mat.isEmpty()) {
            throw new DecryptApiException("resolveKey API response missing field: " + matField, false);
        }
        String algo = Json.getString(resp, "data.algorithm");
        if (algo == null) {
            algo = Json.getString(resp, "algorithm");
        }
        String ttlStr = Json.getString(resp, "data.expiresInSeconds");
        if (ttlStr == null) {
            ttlStr = Json.getString(resp, "expiresInSeconds");
        }
        long ttl = 0L;
        try {
            if (ttlStr != null) {
                ttl = Long.parseLong(ttlStr.trim());
            }
        } catch (NumberFormatException ignore) {
            ttl = 0L;
        }
        byte[] secret = com.credithc.udf.util.Base64s.decode(mat);
        return KeyMaterial.builder(key)
                .secretKey(secret)
                .algorithm(algo == null ? "AES" : algo)
                .ttlSeconds(ttl)
                .attribute("source", "http")
                .build();
    }

    private void ensureOkCode(String resp) throws DecryptApiException {
        String codeField = options.get("decrypt.api.response.code.field", "code");
        String okCode = options.get("decrypt.api.response.ok.code", "0");
        String code = Json.getString(resp, codeField);
        if (code == null) {
            // 无 code 字段时视为成功，交由业务字段解析
            return;
        }
        if (!okCode.equals(code.trim())) {
            String msg = Json.getString(resp, "message");
            if (msg == null) {
                msg = Json.getString(resp, "msg");
            }
            throw new DecryptApiException("decrypt API business error, code=" + code + ", message=" + msg, false);
        }
    }

    private String invoke(Map<String, String> body, String op) throws DecryptApiException {
        if (closed) {
            throw new DecryptApiException("client closed", false);
        }
        String url = urlOverride != null ? urlOverride : options.apiUrl();
        if (url == null || url.trim().isEmpty()) {
            throw new DecryptApiException("decrypt.api.url is not configured", false);
        }
        if (!circuitBreaker.allow()) {
            throw new DecryptApiException("circuit breaker open, skip API call: " + circuitBreaker.snapshot(), true);
        }
        if (!rateLimiter.tryAcquire()) {
            throw new DecryptApiException("API rate limit exceeded (" + options.apiRatePerSecond() + "/s)", true);
        }

        int maxRetries = options.maxRetries();
        DecryptApiException last = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            if (attempt > 0) {
                try {
                    Thread.sleep(options.retryBackoffMs() * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new DecryptApiException("interrupted during retry", true, ie);
                }
            }
            try {
                String resp = doPost(url, body);
                circuitBreaker.onSuccess();
                return resp;
            } catch (DecryptApiException e) {
                last = e;
                if (!e.isRetryable()) {
                    circuitBreaker.onSuccess(); // 业务错误不算熔断失败
                    throw e;
                }
            } catch (Exception e) {
                last = new DecryptApiException(op + " call failed: " + e.getMessage(), true, e);
            }
        }
        circuitBreaker.onFailure();
        throw last != null ? last : new DecryptApiException(op + " failed after retries", true);
    }

    private String doPost(String urlStr, Map<String, String> body) throws IOException, DecryptApiException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod(options.get("decrypt.api.method", "POST"));
        conn.setConnectTimeout(options.connectTimeoutMs());
        conn.setReadTimeout(options.readTimeoutMs());
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        conn.setRequestProperty("Accept", "application/json");
        String authHeader = options.get("decrypt.api.auth.header", "");
        String authValue = options.get("decrypt.api.auth.value", "");
        if (!authHeader.isEmpty() && !authValue.isEmpty()) {
            conn.setRequestProperty(authHeader, authValue);
        }

        byte[] payload = Json.object(body).getBytes(StandardCharsets.UTF_8);
        OutputStream os = null;
        try {
            os = conn.getOutputStream();
            os.write(payload);
            os.flush();
        } finally {
            if (os != null) {
                try {
                    os.close();
                } catch (IOException ignore) {
                    // ignore
                }
            }
        }

        int status = conn.getResponseCode();
        InputStream in = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String respBody = readAll(in);
        if (status >= 500) {
            throw new DecryptApiException("HTTP " + status + " from decrypt API: " + truncate(respBody), true);
        }
        if (status >= 400) {
            throw new DecryptApiException("HTTP " + status + " from decrypt API: " + truncate(respBody), false);
        }
        return respBody;
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) {
            return "";
        }
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try {
                in.close();
            } catch (IOException ignore) {
                // ignore
            }
        }
    }

    private static String truncate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }

    @Override
    public void close() {
        closed = true;
    }
}
