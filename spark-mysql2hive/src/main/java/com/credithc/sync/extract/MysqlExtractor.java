package com.credithc.sync.extract;

import com.credithc.sync.config.ColumnSpec;
import com.credithc.sync.config.TableSyncConfig;
import com.credithc.sync.util.BizDates;
import org.apache.spark.sql.Dataset;
import org.apache.spark.sql.Row;
import org.apache.spark.sql.SparkSession;
import org.apache.spark.sql.functions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * MySQL extract: only physical columns. Decrypt/transform runs in Spark
 * ({@link SparkProjector}) so UDFs never go to the database.
 */
public final class MysqlExtractor implements Serializable {

    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(MysqlExtractor.class);

    public static final String COL_OP = "__op";
    public static final String COL_TS = "__ts";

    private final SparkSession spark;
    private final TableSyncConfig cfg;

    public MysqlExtractor(SparkSession spark, TableSyncConfig cfg) {
        this.spark = spark;
        this.cfg = cfg;
    }

    /** Incremental rows for [bizDate-(windowDays-1), bizDate+1), already projected to target schema. */
    public Dataset<Row> extractByBizDate(String bizDate) {
        int win = cfg.watermarkWindowDays();
        String fromDay = BizDates.format(BizDates.windowStart(BizDates.parse(bizDate), win));
        String toDay = BizDates.format(BizDates.next(BizDates.parse(bizDate)));
        String where = buildBizDatePredicate(cfg.watermarkColumns(), fromDay, toDay);
        Dataset<Row> df = read(buildSql(where), cfg.jdbcIncPartitions());
        LOG.info("extracted table={}, bizDate={}, windowDays={}, rows_window=[{},{})",
                cfg.name(), bizDate, win, fromDay, toDay);
        return finalizeFrame(withControl(df));
    }

    /**
     * Full extract (full_init). Large tables: set source.full_jdbc_partitions
     * and source.jdbc_partition_column (numeric) for parallel JDBC.
     */
    public Dataset<Row> extractFull() {
        Dataset<Row> df = read(buildSql("1=1"), cfg.jdbcFullPartitions());
        LOG.info("extracted FULL table={} (full_init, parts={})", cfg.name(), cfg.jdbcFullPartitions());
        return finalizeFrame(withControl(df));
    }

    /** Apply column expressions (aes_decrypt / kms_get_key) on Spark side. */
    private Dataset<Row> finalizeFrame(Dataset<Row> df) {
        return SparkProjector.project(df, cfg.columnSpecs());
    }

    /** 多水位列 OR；单列时结果与历史一致。 */
    String buildBizDatePredicate(List<String> wms, String fromDay, String toExclusiveDay) {
        if (wms == null || wms.isEmpty()) {
            throw new IllegalArgumentException("watermark columns required");
        }
        StringBuilder sb = new StringBuilder();
        for (String wm : wms) {
            if (sb.length() > 0) {
                sb.append(" OR ");
            }
            sb.append(singleWatermarkPredicate(wm, fromDay, toExclusiveDay));
        }
        return wms.size() > 1 ? "(" + sb + ")" : sb.toString();
    }

    private String singleWatermarkPredicate(String wm, String fromDay, String toExclusiveDay) {
        String type = cfg.watermarkType();
        String col = quote(wm);
        if ("date".equals(type)) {
            return "(" + col + " >= DATE '" + fromDay + "' AND " + col + " < DATE '" + toExclusiveDay + "')";
        }
        if ("long".equals(type) || "bigint".equals(type) || "timestamp_ms".equals(type)) {
            long a = BizDates.dayStartEpochMs(fromDay);
            long b = BizDates.dayStartEpochMs(toExclusiveDay);
            // MySQL: no Java "L" suffix — plain integer literals
            return "(" + col + " >= " + a + " AND " + col + " < " + b + ")";
        }
        return "(" + col + " >= TIMESTAMP '" + fromDay + " 00:00:00'"
                + " AND " + col + " < TIMESTAMP '" + toExclusiveDay + " 00:00:00')";
    }

    private String buildSql(String where) {
        return "SELECT " + buildSelectList() + " FROM " + sourceRelation() + " WHERE " + where;
    }

    /** Physical columns only (no UDF / no aes_decrypt). */
    private String buildSelectList() {
        Set<String> cols = new LinkedHashSet<String>();
        for (ColumnSpec sp : cfg.columnSpecs()) {
            cols.addAll(sp.sourceColumns());
        }
        for (String wm : cfg.watermarkColumns()) {
            cols.add(wm);
        }
        // JDBC partition column must be in SELECT for Spark partitioning
        String pcol = cfg.jdbcPartitionColumn();
        if (pcol != null && !pcol.trim().isEmpty()) {
            cols.add(pcol.trim());
        }
        String del = cfg.deleteColumn();
        if (del != null && !del.isEmpty()) {
            cols.add(del);
        }
        StringBuilder sb = new StringBuilder();
        for (String c : cols) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(quote(c));
        }
        return sb.toString();
    }

    private Dataset<Row> withControl(Dataset<Row> df) {
        List<String> wms = cfg.watermarkColumns();
        String type = cfg.watermarkType();
        // long/timestamp_ms = epoch 毫秒；Spark bigint→timestamp 按秒，须先 /1000
        // 多水位时 __ts = GREATEST(各列)，空值由 Spark greatest 跳过
        Dataset<Row> out;
        if ("long".equals(type) || "bigint".equals(type) || "timestamp_ms".equals(type)) {
            out = df.withColumn(COL_TS,
                    functions.expr("timestamp_seconds(" + greatestCast(wms, true) + " / 1000)"));
        } else {
            out = df.withColumn(COL_TS, functions.expr(greatestCast(wms, false)));
        }
        String del = cfg.deleteColumn();
        if (del != null && !del.isEmpty() && hasCol(df, del)) {
            out = out.withColumn(COL_OP,
                    functions.when(functions.col(del).cast("string").isin("1", "true", "Y", "y", "yes"),
                                    functions.lit("D"))
                            .otherwise(functions.lit("U")));
        } else {
            out = out.withColumn(COL_OP, functions.lit("U"));
        }
        return out;
    }

    /** 单列：cast；多列：greatest(cast(...), cast(...))（Spark greatest 跳过 NULL）。 */
    private static String greatestCast(List<String> cols, boolean numeric) {
        String castType = numeric ? "bigint" : "timestamp";
        if (cols.size() == 1) {
            return "cast(" + quote(cols.get(0)) + " as " + castType + ")";
        }
        StringBuilder sb = new StringBuilder("greatest(");
        for (int i = 0; i < cols.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append("cast(").append(quote(cols.get(i))).append(" as ").append(castType).append(")");
        }
        sb.append(")");
        return sb.toString();
    }

    private boolean hasCol(Dataset<Row> df, String col) {
        for (String f : df.columns()) {
            if (f.equalsIgnoreCase(col)) {
                return true;
            }
        }
        return false;
    }

    private Dataset<Row> read(String sql, int numPartitions) {
        LOG.info("extract sql table={}, parts={}, sql={}", cfg.name(), numPartitions, sql);
        org.apache.spark.sql.DataFrameReader r = spark.read()
                .format("jdbc")
                .option("url", jdbcUrlWithCursor())
                .option("user", cfg.sourceUser())
                .option("password", cfg.sourcePassword())
                .option("driver", cfg.jdbcDriver())
                .option("dbtable", "(" + sql + ") t")
                .option("fetchsize", String.valueOf(cfg.jdbcFetchSize()))
                .option("queryTimeout", String.valueOf(cfg.jdbcQueryTimeoutSec()));

        String pcol = cfg.jdbcPartitionColumn();
        if (numPartitions > 1 && pcol != null && !pcol.trim().isEmpty()) {
            long lower = cfg.jdbcPartitionLower();
            long upper = cfg.jdbcPartitionUpper();
            if (lower == Long.MIN_VALUE || upper == Long.MAX_VALUE) {
                long[] bounds = queryBounds(pcol);
                if (lower == Long.MIN_VALUE) {
                    lower = bounds[0];
                }
                if (upper == Long.MAX_VALUE) {
                    upper = bounds[1];
                }
            }
            if (upper > lower) {
                r = r.option("partitionColumn", pcol.trim())
                        .option("lowerBound", String.valueOf(lower))
                        .option("upperBound", String.valueOf(upper))
                        .option("numPartitions", String.valueOf(numPartitions));
                LOG.info("jdbc parallel col={}, range=[{},{}), parts={}", pcol, lower, upper, numPartitions);
            } else {
                LOG.warn("jdbc partition bounds invalid [{},{}), fall back to 1 partition", lower, upper);
            }
        } else if (numPartitions > 1) {
            LOG.warn("jdbc_partitions>1 but jdbc_partition_column empty, use 1 connection");
        }
        return r.load();
    }

    /** min/max of numeric partition column (for default bounds). */
    private long[] queryBounds(String col) {
        String q = "SELECT MIN(" + quote(col) + ") AS mn, MAX(" + quote(col) + ") AS mx FROM "
                + sourceRelation();
        Dataset<Row> df = spark.read()
                .format("jdbc")
                .option("url", jdbcUrlWithCursor())
                .option("user", cfg.sourceUser())
                .option("password", cfg.sourcePassword())
                .option("driver", cfg.jdbcDriver())
                .option("dbtable", "(" + q + ") t")
                .option("fetchsize", "1")
                .load();
        Row r = df.first();
        long lo = 0L;
        long hi = 1L;
        if (r != null && !r.isNullAt(0) && !r.isNullAt(1)) {
            lo = ((Number) r.get(0)).longValue();
            hi = ((Number) r.get(1)).longValue();
        }
        LOG.info("jdbc bounds col={}, min={}, max={}", col, lo, hi);
        return new long[] {lo, hi};
    }

    /** Prefer server-side cursor for large fetchsize (MySQL). */
    private String jdbcUrlWithCursor() {
        String u = cfg.sourceJdbcUrl();
        if (u == null) {
            return u;
        }
        if (u.contains("useCursorFetch")) {
            return u;
        }
        return u + (u.contains("?") ? "&" : "?") + "useCursorFetch=true";
    }

    private String sourceRelation() {
        if (cfg.sourceQuery() != null && !cfg.sourceQuery().trim().isEmpty()) {
            return "(" + cfg.sourceQuery().trim() + ") q";
        }
        return cfg.sourceTable();
    }

    private static String quote(String ident) {
        return "`" + ident.replace("`", "") + "`";
    }
}
