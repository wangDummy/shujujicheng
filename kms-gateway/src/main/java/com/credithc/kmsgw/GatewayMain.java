package com.credithc.kmsgw;

import com.credithc.kmsgw.cache.DekCache;
import com.credithc.kmsgw.config.EncvStore;
import com.credithc.kmsgw.config.GwConfig;
import com.credithc.kmsgw.kms.EncvConfig;
import com.credithc.kmsgw.kms.HuaweiKmsClient;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.Executors;

/**
 * KMS Gateway (single host).
 *
 * <pre>
 * POST /v1/dek     {"encvid":"encv1"} -> DEK base64 (cache 24h)
 * POST /v1/reload  manual encv-mapping reload
 * GET  /healthz
 * GET  /readyz
 * GET  /metrics    simple counters (qps, cache)
 * </pre>
 */
public final class GatewayMain {

    private static volatile GwConfig config;
    private static volatile EncvStore encvStore;
    private static volatile DekCache dekCache;
    private static volatile HuaweiKmsClient kmsClient;
    private static volatile RateLimiter rateLimiter;
    private static volatile AuditLog auditLog;

    public static void main(String[] args) throws Exception {
        String cfgPath = null;
        for (int i = 0; i < args.length; i++) {
            if ("--config".equals(args[i]) && i + 1 < args.length) {
                cfgPath = args[++i];
            } else if (args[i].endsWith(".properties") && cfgPath == null) {
                cfgPath = args[i];
            }
        }
        config = GwConfig.load(cfgPath);
        encvStore = new EncvStore(config.encvMappingPath);
        dekCache = new DekCache(config.dekCacheTtlMs);
        kmsClient = HuaweiKmsClient.fromEnv();
        rateLimiter = new RateLimiter(config.rateLimitQps, config.rateLimitBurst);
        auditLog = new AuditLog(config.auditLogPath, config.auditEnabled);

        HttpServer server = HttpServer.create(new InetSocketAddress(config.listenHost, config.listenPort), 0);
        server.createContext("/healthz", new HealthHandler(true));
        server.createContext("/readyz", new HealthHandler(false));
        server.createContext("/metrics", new MetricsHandler());
        server.createContext("/v1/dek", new DekHandler());
        server.createContext("/v1/reload", new ReloadHandler());
        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(
                Math.max(4, config.httpThreads),
                new java.util.concurrent.ThreadFactory() {
                    private final java.util.concurrent.atomic.AtomicInteger n =
                            new java.util.concurrent.atomic.AtomicInteger();

                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "kms-gw-" + n.incrementAndGet());
                        t.setDaemon(true);
                        return t;
                    }
                }));
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            @Override
            public void run() {
                System.out.println("kms-gateway shutting down...");
                try {
                    // stop(delaySeconds): finish in-flight, then close
                    server.stop(config.shutdownGraceSec);
                } catch (Exception ignore) {
                    // ignore
                }
            }
        }));
        server.start();
        System.out.println("kms-gateway started listen=" + config.listenHost + ":" + config.listenPort
                + " encvPath=" + config.encvMappingPath
                + " dekTtlH=" + (config.dekCacheTtlMs / 3600000L)
                + " auth=" + config.authMode
                + " rateQps=" + config.rateLimitQps + "/" + config.rateLimitBurst
                + " audit=" + config.auditEnabled + "@" + config.auditLogPath
                + " encvids=" + encvStore.ids());
    }

    static final int MAX_BODY_BYTES = 4096;

    static byte[] readBody(HttpExchange ex) throws IOException {
        InputStream in = ex.getRequestBody();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        int total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > MAX_BODY_BYTES) {
                throw new IllegalStateException("BODY_TOO_LARGE");
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    static void writeJson(HttpExchange ex, int status, String json) throws IOException {
        byte[] out = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, out.length);
        OutputStream os = ex.getResponseBody();
        os.write(out);
        os.close();
    }

    /** Escape string for embedding in JSON. */
    static String jsonEsc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    static boolean authOk(HttpExchange ex, String requiredToken) {
        if (requiredToken == null || requiredToken.isEmpty()) {
            return true;
        }
        String h = ex.getRequestHeaders().getFirst("Authorization");
        return h != null && h.equals("Bearer " + requiredToken);
    }

    static String clientIp(HttpExchange ex) {
        return ex.getRemoteAddress() == null ? "" : ex.getRemoteAddress().getAddress().getHostAddress();
    }

    static final class HealthHandler implements HttpHandler {
        private final boolean liveness;

        HealthHandler(boolean liveness) {
            this.liveness = liveness;
        }

        @Override
        public void handle(HttpExchange ex) throws IOException {
            if (liveness) {
                writeJson(ex, 200, "{\"status\":\"ok\"}");
                return;
            }
            boolean ready = !encvStore.ids().isEmpty() && encvStore.lastError().isEmpty();
            writeJson(ex, ready ? 200 : 503,
                    "{\"ready\":" + ready + ",\"encvids\":" + encvStore.ids()
                            + ",\"loadedAt\":\"" + encvStore.loadedAt() + "\"}");
        }
    }

    static final class MetricsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange ex) throws IOException {
            String json = String.format(java.util.Locale.ROOT,
                    "{\"rate\":{\"qpsGranted\":%d,\"qpsRejected\":%d,\"permits\":%d}"
                            + ",\"dek_cache_size\":%d,\"dek_cache_ttl_sec\":%d,\"encvids\":%s}",
                    rateLimiter.grantedCount(), rateLimiter.rejectedCount(), rateLimiter.permits(),
                    dekCache.size(), dekCache.ttlMs() / 1000L, encvStore.ids());
            writeJson(ex, 200, json);
        }
    }

    static final class DekHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange ex) throws IOException {
            long t0 = System.currentTimeMillis();
            String encvid = "-";
            String requestId = ex.getRequestHeaders().getFirst("X-Request-Id");
            String ip = clientIp(ex);
            boolean hit = false;
            try {
                if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
                    writeJson(ex, 405, "{\"error\":\"method not allowed\"}");
                    return;
                }
                if (!authOk(ex, config.authToken)) {
                    auditLog.log("401", "-", ip, requestId, false, System.currentTimeMillis() - t0, "unauthorized");
                    writeJson(ex, 401, "{\"error\":\"unauthorized\"}");
                    return;
                }
                if (!rateLimiter.tryAcquire()) {
                    auditLog.log("429", "-", ip, requestId, false, System.currentTimeMillis() - t0, "rate_limited");
                    writeJson(ex, 429, "{\"error\":\"rate limited\",\"qps\":" + config.rateLimitQps + "}");
                    return;
                }
                byte[] body = readBody(ex);
                String json = new String(body, StandardCharsets.UTF_8);
                encvid = extractJsonString(json, "encvid");
                if (encvid == null || encvid.trim().isEmpty()) {
                    auditLog.log("400", "-", ip, requestId, false, System.currentTimeMillis() - t0, "encvid required");
                    writeJson(ex, 400, "{\"error\":\"encvid required\"}");
                    return;
                }
                encvid = encvid.trim();

                EncvConfig cfg;
                try {
                    cfg = encvStore.get(encvid);
                } catch (IllegalArgumentException e) {
                    auditLog.log("404", encvid, ip, requestId, false,
                            System.currentTimeMillis() - t0, "unknown encvid");
                    writeJson(ex, 404, "{\"error\":\"unknown encvid\",\"encvid\":\"" + jsonEsc(encvid) + "\"}");
                    return;
                }

                byte[] dek = dekCache.get(encvid);
                hit = dek != null;
                if (dek == null) {
                    dek = kmsClient.decryptDataKey(cfg);
                    if (cfg.hasSalt()) {
                        // nested: AES-GCM(salt) under datakey
                        byte[] wrapped = com.credithc.kmsgw.kms.HuaweiKmsClient.hexDecode(cfg.saltCiphertext.trim());
                        dek = com.credithc.kmsgw.kms.AesGcm.decrypt(dek, wrapped);
                    }
                    dekCache.put(encvid, dek);
                }
                String dekB64 = Base64.getEncoder().encodeToString(java.util.Arrays.copyOf(dek, dek.length));
                String alg = cfg.cipherTransformation == null || cfg.cipherTransformation.isEmpty()
                        ? "AES/GCM/NoPadding" : cfg.cipherTransformation;
                String resp = "{\"encvid\":\"" + jsonEsc(encvid) + "\""
                        + ",\"dek_b64\":\"" + dekB64 + "\""
                        + ",\"key_id\":\"" + jsonEsc(cfg.keyId == null ? "" : cfg.keyId) + "\""
                        + ",\"alg\":\"" + jsonEsc(alg) + "\""
                        + ",\"expires_in\":" + (config.dekCacheTtlMs / 1000L)
                        + ",\"cache_hit\":" + hit
                        + ",\"request_id\":\"" + jsonEsc(requestId == null ? "" : requestId) + "\"}";
                long ms = System.currentTimeMillis() - t0;
                writeJson(ex, 200, resp);
                if (config.accessLogEnabled) {
                    String line = "dek ok encvid=" + encvid + " ip=" + ip + " hit=" + hit + " ms=" + ms;
                    if (config.consoleAccessLog) {
                        System.out.println(line);
                    }
                }
                auditLog.log("200", encvid, ip, requestId, hit, ms, "dekBytes=" + dek.length);
            } catch (Exception e) {
                long ms = System.currentTimeMillis() - t0;
                String detail = e.getMessage() == null ? "error" : e.getMessage().replace('\n', ' ');
                if ("BODY_TOO_LARGE".equals(detail)) {
                    auditLog.log("413", encvid, ip, requestId, hit, ms, "body too large");
                    writeJson(ex, 413, "{\"error\":\"request body too large\"}");
                    return;
                }
                auditLog.log("502", encvid, ip, requestId, hit, ms, detail);
                if (config.accessLogEnabled && config.consoleAccessLog) {
                    System.err.println("dek failed encvid=" + encvid + " ip=" + ip + " ms=" + ms
                            + " detail=" + detail);
                }
                // Do not leak internal/SDK detail to callers
                writeJson(ex, 502, "{\"error\":\"kms failed\",\"request_id\":\""
                        + jsonEsc(requestId == null ? "" : requestId) + "\"}");
            }
        }
    }

    static final class ReloadHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange ex) throws IOException {
            if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
                writeJson(ex, 405, "{\"error\":\"method not allowed\"}");
                return;
            }
            String token = config.reloadToken;
            if (token == null || token.isEmpty()) {
                token = config.authToken;
            }
            if (!authOk(ex, token)) {
                writeJson(ex, 401, "{\"error\":\"unauthorized\"}");
                return;
            }
            boolean ok = encvStore.reload();
            if (ok) {
                dekCache.clear();
                auditLog.log("200", "-", clientIp(ex), null, false, 0, "reload ok ids=" + encvStore.ids());
                writeJson(ex, 200, "{\"reloaded\":true,\"encvids\":" + encvStore.ids()
                        + ",\"loadedAt\":\"" + encvStore.loadedAt() + "\"}");
                System.out.println("encv-mapping reloaded, cache cleared, ids=" + encvStore.ids());
            } else {
                auditLog.log("500", "-", clientIp(ex), null, false, 0, "reload fail " + encvStore.lastError());
                writeJson(ex, 500, "{\"reloaded\":false,\"error\":\"" + encvStore.lastError().replace("\"", "'") + "\"}");
            }
        }
    }

    static String extractJsonString(String json, String field) {
        if (json == null) {
            return null;
        }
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
}
