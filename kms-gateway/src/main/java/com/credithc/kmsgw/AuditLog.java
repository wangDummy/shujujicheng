package com.credithc.kmsgw;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Append-only audit / access log. Never writes DEK or AK/SK.
 *
 * <pre>
 * ts | status | encvid | clientIp | requestId | cacheHit | ms | detail
 * </pre>
 */
public final class AuditLog {

    private final Object lock = new Object();
    private final File file;
    private final boolean enabled;

    public AuditLog(String path, boolean enabled) {
        this.file = path == null || path.isEmpty() ? null : new File(path);
        this.enabled = enabled && this.file != null;
        if (this.enabled) {
            File dir = this.file.getParentFile();
            if (dir != null && !dir.isDirectory()) {
                dir.mkdirs();
            }
        }
    }

    public void log(String status, String encvid, String clientIp, String requestId,
                    boolean cacheHit, long ms, String detail) {
        if (!enabled) {
            return;
        }
        String ts = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS").format(new Date());
        StringBuilder sb = new StringBuilder();
        sb.append(ts).append(" | ").append(status)
                .append(" | ").append(nullToDash(encvid))
                .append(" | ").append(nullToDash(clientIp))
                .append(" | ").append(nullToDash(requestId))
                .append(" | ").append(cacheHit)
                .append(" | ").append(ms)
                .append(" | ").append(detail == null ? "-" : detail.replace('\n', ' '));
        synchronized (lock) {
            try {
                PrintWriter w = new PrintWriter(new BufferedWriter(new FileWriter(file, true)));
                try {
                    w.println(sb.toString());
                } finally {
                    w.close();
                }
            } catch (Exception e) {
                System.err.println("audit log write failed: " + e.getMessage());
            }
        }
    }

    public String path() {
        return file == null ? "" : file.getPath();
    }

    public boolean enabled() {
        return enabled;
    }

    private static String nullToDash(String s) {
        return s == null || s.isEmpty() ? "-" : s;
    }
}
