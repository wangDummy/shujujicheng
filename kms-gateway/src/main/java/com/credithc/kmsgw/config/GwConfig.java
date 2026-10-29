package com.credithc.kmsgw.config;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Properties;

/**
 * Gateway settings from gw.properties (or defaults).
 */
public final class GwConfig {

    public final String listenHost;
    public final int listenPort;
    /** none | token */
    public final String authMode;
    public final String authToken;
    public final long dekCacheTtlMs;
    public final String encvMappingPath;
    public final String reloadToken;

    /** rate limit */
    public final int rateLimitQps;
    public final int rateLimitBurst;

    /** audit / access log */
    public final boolean auditEnabled;
    public final String auditLogPath;
    public final boolean accessLogEnabled;
    /** console access line (stdout) */
    public final boolean consoleAccessLog;
    public final int httpThreads;
    public final int shutdownGraceSec;

    private GwConfig(Builder b) {
        this.listenHost = b.listenHost;
        this.listenPort = b.listenPort;
        this.authMode = b.authMode;
        this.authToken = b.authToken;
        this.dekCacheTtlMs = b.dekCacheTtlMs;
        this.encvMappingPath = b.encvMappingPath;
        this.reloadToken = b.reloadToken;
        this.rateLimitQps = b.rateLimitQps;
        this.rateLimitBurst = b.rateLimitBurst;
        this.auditEnabled = b.auditEnabled;
        this.auditLogPath = b.auditLogPath;
        this.accessLogEnabled = b.accessLogEnabled;
        this.consoleAccessLog = b.consoleAccessLog;
        this.httpThreads = b.httpThreads;
        this.shutdownGraceSec = b.shutdownGraceSec;
    }

    public static GwConfig load(String path) {
        Builder b = new Builder();
        if (path != null && !path.trim().isEmpty() && new File(path).isFile()) {
            Properties p = new Properties();
            InputStream in = null;
            try {
                in = new FileInputStream(path);
                p.load(in);
            } catch (Exception e) {
                throw new RuntimeException("failed to load gw config: " + path, e);
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (Exception ignore) {
                        // ignore
                    }
                }
            }
            b.listenHost = p.getProperty("listen.host", b.listenHost).trim();
            b.listenPort = Integer.parseInt(p.getProperty("listen.port", String.valueOf(b.listenPort)).trim());
            b.authMode = p.getProperty("auth.mode", b.authMode).trim();
            b.authToken = firstNonEmpty(p.getProperty("auth.token"), System.getenv("KMS_GATEWAY_AUTH_TOKEN"), b.authToken);
            long ttlSec = Long.parseLong(p.getProperty("dek.cache.ttl.seconds", String.valueOf(b.dekCacheTtlMs / 1000)).trim());
            b.dekCacheTtlMs = Math.max(60L, ttlSec) * 1000L;
            b.encvMappingPath = p.getProperty("encv.mapping.path", b.encvMappingPath).trim();
            b.reloadToken = firstNonEmpty(p.getProperty("reload.token"), System.getenv("KMS_GATEWAY_RELOAD_TOKEN"), b.reloadToken);

            b.rateLimitQps = Integer.parseInt(p.getProperty("rate.limit.qps", String.valueOf(b.rateLimitQps)).trim());
            b.rateLimitBurst = Integer.parseInt(p.getProperty("rate.limit.burst", String.valueOf(b.rateLimitBurst)).trim());

            b.auditEnabled = Boolean.parseBoolean(p.getProperty("audit.enabled", String.valueOf(b.auditEnabled)).trim());
            b.auditLogPath = p.getProperty("audit.log.path", b.auditLogPath).trim();
            b.accessLogEnabled = Boolean.parseBoolean(p.getProperty("access.log.enabled", String.valueOf(b.accessLogEnabled)).trim());
            b.consoleAccessLog = Boolean.parseBoolean(p.getProperty("access.log.console", String.valueOf(b.consoleAccessLog)).trim());
            b.httpThreads = Integer.parseInt(p.getProperty("http.threads", String.valueOf(b.httpThreads)).trim());
            b.shutdownGraceSec = Integer.parseInt(p.getProperty("shutdown.grace.seconds", String.valueOf(b.shutdownGraceSec)).trim());
        }
        if ("token".equalsIgnoreCase(b.authMode) && (b.authToken == null || b.authToken.isEmpty())) {
            throw new IllegalStateException(
                    "auth.mode=token but auth.token / KMS_GATEWAY_AUTH_TOKEN is empty — refuse to start");
        }
        return new GwConfig(b);
    }

    private static String firstNonEmpty(String... vs) {
        for (String v : vs) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return "";
    }

    public static final class Builder {
        String listenHost = "0.0.0.0";
        int listenPort = 8080;
        String authMode = "none";
        String authToken = "";
        long dekCacheTtlMs = 24L * 3600L * 1000L;
        String encvMappingPath = "config/encv-mapping.properties";
        String reloadToken = "";
        int rateLimitQps = 200;
        int rateLimitBurst = 400;
        boolean auditEnabled = true;
        String auditLogPath = "logs/audit.log";
        boolean accessLogEnabled = true;
        boolean consoleAccessLog = true;
        int httpThreads = 16;
        int shutdownGraceSec = 10;
    }
}
