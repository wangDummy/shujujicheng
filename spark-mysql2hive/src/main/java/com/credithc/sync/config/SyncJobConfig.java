package com.credithc.sync.config;

import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 作业配置：多表 + KMS。日期由 --biz-date 传入，无状态文件。 */
public final class SyncJobConfig implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String appName;
    private final boolean dryRun;
    private final List<TableSyncConfig> tables;
    private final Map<String, String> globalSparkConf;

    private SyncJobConfig(Builder b) {
        this.appName = b.appName;
        this.dryRun = b.dryRun;
        this.tables = Collections.unmodifiableList(b.tables);
        this.globalSparkConf = Collections.unmodifiableMap(b.globalSparkConf);
    }

    public static SyncJobConfig load(File file, String tablesFilter, boolean dryRun) throws Exception {
        Map<String, Object> root;
        InputStream in = new FileInputStream(file);
        try {
            root = new Yaml().load(in);
        } finally {
            in.close();
        }
        if (root == null) {
            throw new IllegalArgumentException("empty config: " + file);
        }
        Builder b = new Builder();
        b.appName = str(root, "app_name", b.appName);
        b.dryRun = dryRun;

        @SuppressWarnings("unchecked")
        Map<String, Object> sparkConf = (Map<String, Object>) root.get("spark_conf");
        if (sparkConf != null) {
            for (Map.Entry<String, Object> e : sparkConf.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    b.globalSparkConf.put(e.getKey().trim(), String.valueOf(e.getValue()).trim());
                }
            }
        }

        Object tablesObj = root.get("tables");
        if (tablesObj instanceof List) {
            for (Object o : (List<?>) tablesObj) {
                if (!(o instanceof Map)) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> tm = (Map<String, Object>) o;
                TableSyncConfig tc = new TableSyncConfig(tm);
                tc.validate();
                if (tablesFilter != null && !tablesFilter.trim().isEmpty()) {
                    boolean hit = false;
                    for (String a : tablesFilter.split(",")) {
                        if (tc.name().equalsIgnoreCase(a.trim())) {
                            hit = true;
                            break;
                        }
                    }
                    if (!hit) {
                        continue;
                    }
                }
                b.tables.add(tc);
            }
        }
        if (b.tables.isEmpty()) {
            throw new IllegalArgumentException("no tables to sync (filter=" + tablesFilter + ")");
        }
        return new SyncJobConfig(b);
    }

    private static String str(Map<String, Object> m, String key, String def) {
        Object v = m.get(key);
        if (v == null) {
            return def;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? def : s;
    }

    public String appName() {
        return appName;
    }

    public boolean dryRun() {
        return dryRun;
    }

    public List<TableSyncConfig> tables() {
        return tables;
    }

    public Map<String, String> globalSparkConf() {
        return globalSparkConf;
    }

    public static final class Builder {
        String appName = "spark-mysql2hive";
        boolean dryRun = false;
        final List<TableSyncConfig> tables = new ArrayList<TableSyncConfig>();
        final Map<String, String> globalSparkConf = new LinkedHashMap<String, String>();
    }
}
