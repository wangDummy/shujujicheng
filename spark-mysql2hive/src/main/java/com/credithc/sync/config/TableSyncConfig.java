package com.credithc.sync.config;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 表配置（最小内核）。
 * 取数/解密写在 source.columns 的 SQL 里；框架只负责日期窗口 + 快照 MERGE。
 */
public final class TableSyncConfig implements Serializable {

    private static final long serialVersionUID = 1L;

    /** watermark_type 白名单：拼错应报错，而不是静默按 datetime */
    private static final java.util.Set<String> WATERMARK_TYPES =
            new java.util.HashSet<String>(java.util.Arrays.asList(
                    "datetime", "timestamp", "date", "long", "bigint", "timestamp_ms"));

    private final Map<String, Object> raw;

    public TableSyncConfig(Map<String, Object> raw) {
        this.raw = raw == null ? Collections.<String, Object>emptyMap() : new LinkedHashMap<String, Object>(raw);
    }

    public String name() {
        return str("name", "");
    }

    // ---- source ----
    public String sourceJdbcUrl() {
        return str("source.jdbc_url", "");
    }

    public String sourceUser() {
        return str("source.user", "");
    }

    public String sourcePassword() {
        return str("source.password", "");
    }

    public String sourceTable() {
        return str("source.table", "");
    }

    public String sourceQuery() {
        return str("source.query", "");
    }

    public List<String> primaryKeys() {
        return strList("source.primary_keys");
    }

    /** 增量字段，如 update_time */
    public String watermarkColumn() {
        return str("source.watermark_column", "update_time");
    }

    /**
     * 增量水位列（多列 OR）。优先 source.watermark_columns；
     * 未配置时回退 source.watermark_column 单列。
     */
    public List<String> watermarkColumns() {
        List<String> cols = strList("source.watermark_columns");
        if (cols.isEmpty()) {
            return Collections.singletonList(watermarkColumn());
        }
        return cols;
    }

    /**
     * 增量窗口天数（含 biz_date 当天）：1 = 仅当天（默认，兼容旧行为）；
     * 2 = biz_date 前一天 + 当天，以此类推。窗口右端恒为 biz_date+1。
     */
    public int watermarkWindowDays() {
        int n = getInt("source.watermark_window_days", 1);
        if (n < 1) {
            throw new IllegalArgumentException("source.watermark_window_days must be >= 1: " + n);
        }
        return n;
    }

    /**
     * 增量字段类型：
     * datetime / timestamp — SQL TIMESTAMP 半开区间
     * date — DATE 半开区间
     * long / bigint / timestamp_ms — epoch 毫秒（Asia/Shanghai 日界）
     */
    public String watermarkType() {
        return str("source.watermark_type", "datetime").toLowerCase(Locale.ROOT);
    }

    /** SELECT 项：列名 或 SQL 表达式 AS 别名 */
    public List<?> rawColumns() {
        Object v = getByPath("source.columns");
        List<Object> out = new ArrayList<Object>();
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                if (o != null) {
                    out.add(o);
                }
            }
        }
        return out;
    }

    /** SELECT items for Spark (display / validate). */
    public List<String> columns() {
        List<String> out = new ArrayList<String>();
        for (Object o : rawColumns()) {
            if (o instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) o;
                Object expr = m.get("expr");
                Object col = m.get("column");
                Object as = m.get("as");
                if (expr != null && as != null) {
                    out.add(String.valueOf(expr).trim() + " AS " + String.valueOf(as).trim());
                } else if (col != null && as != null) {
                    out.add(String.valueOf(col).trim() + " AS " + String.valueOf(as).trim());
                } else if (col != null) {
                    out.add(String.valueOf(col).trim());
                }
            } else {
                out.add(String.valueOf(o).trim());
            }
        }
        return out;
    }

    public List<ColumnSpec> columnSpecs() {
        return ColumnSpec.parseAll(rawColumns());
    }

    public int jdbcFetchSize() {
        return getInt("source.jdbc_fetch_size", 5000);
    }

    /** Incremental JDBC parallelism (default 1 — enough for small daily delta). */
    public int jdbcIncPartitions() {
        return getInt("source.jdbc_partitions", 1);
    }

    /**
     * full_init 并行度。大表初始化用；默认与增量相同（1），
     * 大表建议 4～16 并配 jdbc_partition_column。
     */
    public int jdbcFullPartitions() {
        return getInt("source.full_jdbc_partitions", jdbcIncPartitions());
    }

    /** JDBC 分片键（数值列，如 user_id）。空则不分片。 */
    public String jdbcPartitionColumn() {
        return str("source.jdbc_partition_column", "");
    }

    public long jdbcPartitionLower() {
        return getLong("source.jdbc_partition_lower", Long.MIN_VALUE);
    }

    public long jdbcPartitionUpper() {
        return getLong("source.jdbc_partition_upper", Long.MAX_VALUE);
    }

    public int jdbcQueryTimeoutSec() {
        return getInt("source.jdbc_query_timeout_sec", 600);
    }

    public String jdbcDriver() {
        return str("source.jdbc_driver", "com.mysql.cj.jdbc.Driver");
    }

    // ---- sync / 快照 ----
    /**
     * full_init：上一快照分区不存在时，用源表全量初始化当日。
     * 默认 false —— 缺 dt-1 直接失败。
     */
    public boolean fullInit() {
        return getBoolean("sync.full_init", false);
    }

    /** 目标分区列，默认 dt */
    public String partitionColumn() {
        return str("sync.partition_column", "dt");
    }

    /**
     * 目标分区列类型：
     * string | date | timestamp|datetime | int|bigint|long（yyyymmdd 整型）
     */
    public String partitionColumnType() {
        return str("sync.partition_column_type", "string").toLowerCase(Locale.ROOT);
    }

    /** 可选：软删列，非空时生成 __op = D/U */
    public String deleteColumn() {
        return str("sync.delete_column", "");
    }

    // ---- target ----
    public String targetTable() {
        return str("target.table", "");
    }

    public String stagingTable() {
        String t = str("target.staging_table", "");
        return t.isEmpty() ? targetTable() + "_stg" : t;
    }

    public String stagingPartitionColumn() {
        return str("target.staging_partition_column", "dt");
    }

    /** staging 历史分区保留个数（含当日），默认 3；0 表示只留当日 */
    public int stagingKeepPartitions() {
        return Math.max(0, getInt("sync.staging_keep_partitions", 3));
    }

    // ---- kms：encv 映射配置 + 华为 AK/SK（凭证建议走环境变量）----
    public Map<String, String> kmsOptions() {
        Map<String, String> out = new LinkedHashMap<String, String>();
        Object o = raw.get("kms");
        if (o instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) o;
            putOpt(out, "kms.encv.config.uri", m, "encv_config_uri");
            putOpt(out, "kms.gateway.url", m, "gateway_url");
            putOpt(out, "kms.gateway.token", m, "gateway_token");
            putOpt(out, "decrypt.api.url", m, "url");
            putOpt(out, "decrypt.api.url.map", m, "url_map");
            putOpt(out, "decrypt.api.rate.per.second", m, "rate_per_second");
            putOpt(out, "decrypt.cache.key.ttl.seconds", m, "cache_ttl_seconds");
            putOpt(out, "decrypt.error.policy", m, "error_policy");
        }
        return out;
    }

    /** encv 映射文件 URI（HDFS/本地），也可用环境变量 KMS_ENCV_CONFIG_URI。 */
    private static void putOpt(Map<String, String> out, String key, Map<?, ?> m, String field) {
        Object v = m.get(field);
        if (v != null && String.valueOf(v).trim().length() > 0) {
            out.put(key, String.valueOf(v).trim());
        }
    }

    public void validate() {
        if (name().isEmpty()) {
            throw new IllegalArgumentException("table.name is required");
        }
        if (sourceJdbcUrl().isEmpty()) {
            throw new IllegalArgumentException("table.source.jdbc_url is required");
        }
        if (primaryKeys().isEmpty()) {
            throw new IllegalArgumentException("table.source.primary_keys is required");
        }
        if (targetTable().isEmpty()) {
            throw new IllegalArgumentException("table.target.table is required");
        }
        if (rawColumns().isEmpty() && sourceQuery().isEmpty()) {
            throw new IllegalArgumentException("table.source.columns is required");
        }
        if (!sourceQuery().isEmpty() && rawColumns().isEmpty()) {
            throw new IllegalArgumentException(
                    "source.query requires source.columns (to avoid dropping columns)");
        }
        String wmType = watermarkType();
        if (!WATERMARK_TYPES.contains(wmType)) {
            throw new IllegalArgumentException(
                    "source.watermark_type must be one of " + WATERMARK_TYPES + ", got: " + wmType);
        }
        if (watermarkColumns().isEmpty()) {
            throw new IllegalArgumentException("table.source.watermark_column(s) is required");
        }
        // window_days < 1 时在此提前失败，避免跑到抽取才抛
        watermarkWindowDays();
    }

    /** 支持嵌套路径：source.jdbc_url → raw[source][jdbc_url]；兼容扁平键 source.jdbc_url */
    private Object getByPath(String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        if (!key.contains(".")) {
            return raw.get(key);
        }
        Object flat = raw.get(key);
        if (flat != null) {
            return flat;
        }
        Object cur = raw;
        for (String p : key.split("\\.")) {
            if (!(cur instanceof Map)) {
                return null;
            }
            cur = ((Map<?, ?>) cur).get(p);
            if (cur == null) {
                return null;
            }
        }
        return cur;
    }

    private String str(String key, String def) {
        Object v = getByPath(key);
        if (v == null) {
            return def;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? def : s;
    }

    private int getInt(String key, int def) {
        String s = str(key, null);
        if (s == null) {
            return def;
        }
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("invalid integer for " + key + ": " + s);
        }
    }

    private long getLong(String key, long def) {
        String s = str(key, null);
        if (s == null) {
            return def;
        }
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("invalid long for " + key + ": " + s);
        }
    }

    private boolean getBoolean(String key, boolean def) {
        String v = str(key, def ? "true" : "false");
        return "true".equalsIgnoreCase(v) || "1".equals(v) || "yes".equalsIgnoreCase(v);
    }

    private List<String> strList(String key) {
        Object v = getByPath(key);
        List<String> out = new ArrayList<String>();
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                if (o != null) {
                    String s = String.valueOf(o).trim();
                    if (!s.isEmpty()) {
                        out.add(s);
                    }
                }
            }
        } else if (v != null) {
            for (String s : String.valueOf(v).split(",")) {
                String t = s.trim();
                if (!t.isEmpty()) {
                    out.add(t);
                }
            }
        }
        return out;
    }
}
