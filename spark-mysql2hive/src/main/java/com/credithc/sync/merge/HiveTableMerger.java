package com.credithc.sync.merge;

import com.credithc.sync.config.TableSyncConfig;
import com.credithc.sync.extract.MysqlExtractor;
import org.apache.spark.sql.Dataset;
import org.apache.spark.sql.Row;
import org.apache.spark.sql.SparkSession;
import org.apache.spark.sql.functions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 日快照 MERGE（固定语义）：
 * <pre>
 *   快照(dt) = (快照(dt-1) 未被今日触达) ∪ (今日 upsert) − (今日删除)
 *   INSERT OVERWRITE PARTITION (dt = bizDate)
 * </pre>
 *
 * <p>上一快照不存在时：仅 {@code sync.full_init=true} 允许全量初始化，否则报错。
 */
public final class HiveTableMerger implements Serializable {

    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(HiveTableMerger.class);

    private final SparkSession spark;
    private final TableSyncConfig cfg;

    public HiveTableMerger(SparkSession spark, TableSyncConfig cfg) {
        this.spark = spark;
        this.cfg = cfg;
    }

    public boolean partitionHasData(String bizDate) {
        String partCol = cfg.partitionColumn();
        try {
            return spark.table(cfg.targetTable())
                    .where(functions.col(partCol).equalTo(typedPartitionValue(bizDate)))
                    .limit(1).count() > 0;
        } catch (Exception e) {
            throw new RuntimeException("partitionHasData failed table=" + cfg.targetTable()
                    + ", dt=" + bizDate + ": " + e.getMessage(), e);
        }
    }

    /** Spark Column 形式分区值，按类型转换。 */
    org.apache.spark.sql.Column typedPartitionValue(String bizDate) {
        String type = cfg.partitionColumnType();
        if ("date".equals(type)) {
            return functions.to_date(functions.lit(bizDate));
        }
        if ("timestamp".equals(type) || "datetime".equals(type)) {
            return functions.to_timestamp(functions.lit(bizDate + " 00:00:00"));
        }
        if ("int".equals(type)) {
            return functions.lit(bizDate.replace("-", "")).cast("int");
        }
        if ("bigint".equals(type) || "long".equals(type)) {
            return functions.lit(bizDate.replace("-", "")).cast("bigint");
        }
        return functions.lit(bizDate);
    }

    public long mergeSnapshot(Dataset<Row> inc, String bizDate, String prevDate,
                              boolean hasPrev, boolean fullInit) {
        String target = cfg.targetTable();
        String staging = cfg.stagingTable();
        String partCol = cfg.partitionColumn();
        writeStaging(inc, staging, bizDate);

        if (!hasPrev && !fullInit) {
            throw new IllegalStateException(
                    "previous snapshot partition missing: table=" + target
                            + ", dt=" + prevDate
                            + ", required for biz_date=" + bizDate
                            + ". Set sync.full_init=true for first full load, or create base partition first.");
        }

        List<String> pks = cfg.primaryKeys();
        String litBiz = partitionLiteral(bizDate);
        String bizCols = selectCols("x", businessColumns());
        String colsT = selectCols("t", businessColumns());
        String colsS = selectCols("s", businessColumns());

        String upserts =
                "SELECT " + colsS + " FROM (" +
                "  SELECT s.*, ROW_NUMBER() OVER (PARTITION BY " + partitionByList(pks, "s") +
                "       ORDER BY " + tieBreakOrderBy() + ") AS rn" +
                "  FROM " + staging + " s" +
                "  WHERE s." + quote(partCol) + " = " + litBiz +
                "    AND s." + quote(MysqlExtractor.COL_OP) + " <> 'D'" +
                ") s WHERE s.rn = 1";

        String touched =
                "SELECT DISTINCT " + joinQuoted(pks) + " FROM " + staging +
                " WHERE " + quote(partCol) + " = " + litBiz;

        String sql;
        if (!hasPrev) {
            sql = "INSERT OVERWRITE TABLE " + target + " PARTITION (" + quote(partCol) + " = " + litBiz + ") " +
                    "SELECT " + stripPartCol(bizCols, partCol) + " FROM (" + upserts + ") x";
        } else {
            String litPrev = partitionLiteral(prevDate);
            sql = "INSERT OVERWRITE TABLE " + target + " PARTITION (" + quote(partCol) + " = " + litBiz + ") " +
                    "SELECT " + stripPartCol(bizCols, partCol) + " FROM (" +
                    "  SELECT " + colsT + " FROM " + target + " t" +
                    "  WHERE t." + quote(partCol) + " = " + litPrev +
                    "    AND NOT EXISTS (SELECT 1 FROM (" + touched + ") z WHERE " + joinOn(pks, "t", "z") + ")" +
                    "  UNION ALL" +
                    "  SELECT * FROM (" + upserts + ") u" +
                    ") x";
        }
        LOG.info("mergeSnapshot target={}, dt={}, prev={}, hasPrev={}, partType={}, sql={}",
                target, bizDate, prevDate, hasPrev, cfg.partitionColumnType(), sql);
        spark.sql(sql);
        cleanupStaging(staging, partCol, bizDate);
        return spark.table(cfg.targetTable())
                .where(functions.col(partCol).equalTo(typedPartitionValue(bizDate)))
                .count();
    }

    /** 只保留最近 N 个 staging 分区（默认 3），避免无限累积。 */
    void cleanupStaging(String staging, String partCol, String bizDate) {
        int keep = cfg.stagingKeepPartitions();
        try {
            java.util.List<Row> rows = spark.sql("SHOW PARTITIONS " + staging).collectAsList();
            java.util.List<String> parts = new java.util.ArrayList<String>();
            for (Row r : rows) {
                String p = r.getString(0); // e.g. dt=2026-10-17
                int i = p.indexOf('=');
                if (i > 0) {
                    parts.add(p.substring(i + 1));
                } else {
                    parts.add(p);
                }
            }
            java.util.Collections.sort(parts);
            // 按日期升序，删除除最近 keep 个以外的旧分区
            int remove = parts.size() - keep;
            for (int i = 0; i < remove; i++) {
                String d = parts.get(i);
                spark.sql("ALTER TABLE " + staging + " DROP IF EXISTS PARTITION ("
                        + quote(partCol) + " = " + partitionLiteral(d) + ")");
                LOG.info("staging drop old partition {} dt={}", staging, d);
            }
        } catch (Exception e) {
            LOG.warn("staging cleanup skipped: {}", e.getMessage());
        }
    }

    /** 按分区字段类型生成 SQL 字面量。 */
    String partitionLiteral(String bizDate) {
        String type = cfg.partitionColumnType();
        if (type == null || type.isEmpty() || "string".equals(type)) {
            return sqlLiteral(bizDate);
        }
        if ("date".equals(type)) {
            return "DATE '" + bizDate + "'";
        }
        if ("timestamp".equals(type) || "datetime".equals(type)) {
            return "TIMESTAMP '" + bizDate + " 00:00:00'";
        }
        if ("int".equals(type) || "bigint".equals(type) || "long".equals(type)) {
            return bizDate.replace("-", "");
        }
        return sqlLiteral(bizDate);
    }

    private void writeStaging(Dataset<Row> inc, String staging, String bizDate) {
        String partCol = cfg.partitionColumn();
        Dataset<Row> out = inc.withColumn(partCol, typedPartitionValue(bizDate));
        out.write().mode("overwrite").format("orc").partitionBy(partCol).saveAsTable(staging);
        LOG.info("staging written {}, rows={}", staging, spark.table(staging).count());
    }

    private List<String> businessColumns() {
        List<String> cols = new ArrayList<String>();
        for (String f : spark.table(cfg.targetTable()).schema().fieldNames()) {
            if (f.equalsIgnoreCase(MysqlExtractor.COL_OP) || f.equalsIgnoreCase(MysqlExtractor.COL_TS)) {
                continue;
            }
            cols.add(f);
        }
        return cols;
    }

    /**
     * 去重排序：__ts DESC 为主，再用业务时间列做次级键，避免同 __ts 并列时胜者不确定。
     * 仅当目标表存在 create_time / update_time 时附加。
     */
    private String tieBreakOrderBy() {
        StringBuilder sb = new StringBuilder(quote(MysqlExtractor.COL_TS)).append(" DESC");
        List<String> biz = businessColumns();
        for (String tie : new String[] {"create_time", "update_time"}) {
            for (String f : biz) {
                if (f.equalsIgnoreCase(tie)) {
                    sb.append(", ").append(quote(f)).append(" DESC");
                    break;
                }
            }
        }
        return sb.toString();
    }

    private String stripPartCol(String selectList, String partCol) {
        List<String> parts = new ArrayList<String>();
        for (String p : selectList.split(",")) {
            String t = p.trim();
            if (t.endsWith(quote(partCol)) || t.equals(quote(partCol)) || t.contains("AS " + quote(partCol))) {
                continue;
            }
            parts.add(t);
        }
        return String.join(", ", parts);
    }

    private static String joinOn(List<String> pks, String left, String right) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pks.size(); i++) {
            if (i > 0) {
                sb.append(" AND ");
            }
            sb.append(left).append(".").append(quote(pks.get(i)))
                    .append(" <=> ").append(right).append(".").append(quote(pks.get(i)));
        }
        return sb.toString();
    }

    private static String partitionByList(List<String> pks, String alias) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pks.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(alias).append(".").append(quote(pks.get(i)));
        }
        return sb.toString();
    }

    private static String selectCols(String alias, List<String> cols) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cols.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            String c = cols.get(i);
            sb.append(alias).append(".").append(quote(c)).append(" AS ").append(quote(c));
        }
        return sb.toString();
    }

    private static String joinQuoted(List<String> cols) {
        List<String> out = new ArrayList<String>();
        for (String c : cols) {
            out.add(quote(c));
        }
        return String.join(", ", out);
    }

    private static String quote(String ident) {
        return "`" + ident.replace("`", "") + "`";
    }

    private static String sqlLiteral(String v) {
        return "'" + v.replace("'", "''") + "'";
    }
}
