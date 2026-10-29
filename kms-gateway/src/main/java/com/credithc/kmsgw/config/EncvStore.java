package com.credithc.kmsgw.config;

import com.credithc.kmsgw.kms.EncvConfig;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Loads encvN mapping from a local properties file.
 * No auto-reload; call {@link #reload()} explicitly (CLI / POST /v1/reload).
 */
public final class EncvStore {

    private final String filePath;
    private final AtomicReference<Map<String, EncvConfig>> snapshot =
            new AtomicReference<Map<String, EncvConfig>>(new LinkedHashMap<String, EncvConfig>());
    private volatile String loadedAt = "";
    private volatile String lastError = "";

    public EncvStore(String filePath) {
        this.filePath = filePath;
        reload();
    }

    public String filePath() {
        return filePath;
    }

    public String loadedAt() {
        return loadedAt;
    }

    public String lastError() {
        return lastError;
    }

    public synchronized boolean reload() {
        try {
            Properties props = new Properties();
            File f = new File(filePath);
            if (!f.isFile()) {
                lastError = "file not found: " + filePath;
                return false;
            }
            byte[] raw = Files.readAllBytes(Paths.get(filePath));
            props.load(new ByteArrayInputStream(raw));
            Map<String, Map<String, String>> grouped = new LinkedHashMap<String, Map<String, String>>();
            for (String name : props.stringPropertyNames()) {
                int dot = name.indexOf('.');
                if (dot <= 0) {
                    continue;
                }
                String id = name.substring(0, dot).trim();
                String field = name.substring(dot + 1).trim();
                Map<String, String> m = grouped.get(id);
                if (m == null) {
                    m = new LinkedHashMap<String, String>();
                    grouped.put(id, m);
                }
                m.put(field, props.getProperty(name).trim());
            }
            Map<String, EncvConfig> out = new LinkedHashMap<String, EncvConfig>();
            for (Map.Entry<String, Map<String, String>> e : grouped.entrySet()) {
                Map<String, String> m = e.getValue();
                EncvConfig c = new EncvConfig(
                        e.getKey(),
                        m.get("region"),
                        m.get("project_id"),
                        m.get("key_id"),
                        m.get("cipher_transformation"),
                        m.get("data_key_ciphertext"),
                        m.get("datakey_cipher_length"),
                        m.get("additional_authenticated_data"),
                        m.get("salt_ciphertext")
                );
                c.validate();
                out.put(e.getKey(), c);
            }
            if (out.isEmpty()) {
                lastError = "no encv entries in " + filePath;
                return false;
            }
            snapshot.set(out);
            loadedAt = new java.util.Date().toString();
            lastError = "";
            return true;
        } catch (Exception e) {
            lastError = e.getMessage();
            return false;
        }
    }

    public EncvConfig get(String encvId) {
        EncvConfig c = snapshot.get().get(encvId == null ? "" : encvId.trim());
        if (c == null) {
            throw new IllegalArgumentException("unknown encvid: " + encvId);
        }
        return c;
    }

    public java.util.Set<String> ids() {
        return snapshot.get().keySet();
    }
}
