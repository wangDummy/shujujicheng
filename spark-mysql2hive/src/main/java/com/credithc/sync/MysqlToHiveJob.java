package com.credithc.sync;

import com.credithc.sync.config.SyncJobConfig;
import com.credithc.sync.config.TableSyncConfig;
import com.credithc.sync.extract.MysqlExtractor;
import com.credithc.sync.merge.HiveTableMerger;
import com.credithc.sync.transform.KmsGetKeyUdf;
import com.credithc.sync.util.BizDates;
import org.apache.spark.sql.Dataset;
import org.apache.spark.sql.Row;
import org.apache.spark.sql.SparkSession;
import org.apache.spark.sql.types.DataTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.Collections;
import java.util.List;

/**
 * 最小内核：MySQL → Hive 日快照。
 *
 * <pre>
 * spark-submit ... MysqlToHiveJob --config job.yaml --biz-date 2026-10-11
 * spark-submit ... MysqlToHiveJob --config job.yaml --backfill-from A --backfill-to B
 * </pre>
 *
 * <p>语义：快照(dt) = 快照(dt-1) MERGE 当日增量；缺 dt-1 时除非 sync.full_init=true 否则失败。
 * 解密用 kms_get_key + SQL；取数在 source.columns。
 */
public final class MysqlToHiveJob {

    private static final Logger LOG = LoggerFactory.getLogger(MysqlToHiveJob.class);

    public static void main(String[] args) throws Exception {
        Args a = Args.parse(args);
        SyncJobConfig job = SyncJobConfig.load(new File(a.configPath), a.tablesFilter, a.dryRun);

        SparkSession spark = SparkSession.builder()
                .appName(job.appName())
                .enableHiveSupport()
                .getOrCreate();

        applySparkConf(spark, job);
        List<String> dates = resolveBizDates(a);

        int ok = 0;
        int fail = 0;
        try {
            for (String bizDate : dates) {
                for (TableSyncConfig table : job.tables()) {
                    try {
                        syncSnapshot(spark, job, table, bizDate);
                        ok++;
                    } catch (Exception e) {
                        fail++;
                        LOG.error("sync failed table={}, bizDate={}", table.name(), bizDate, e);
                        if (!a.continueOnError) {
                            throw e;
                        }
                    }
                }
            }
        } finally {
            LOG.info("job finished ok={}, fail={}, dates={}", ok, fail, dates);
            spark.stop();
        }
        if (fail > 0) {
            System.exit(2);
        }
    }

    private static void applySparkConf(SparkSession spark, SyncJobConfig job) {
        for (java.util.Map.Entry<String, String> e : job.globalSparkConf().entrySet()) {
            spark.conf().set(e.getKey(), e.getValue());
        }
        if (!spark.conf().contains("spark.sql.sources.partitionOverwriteMode")) {
            spark.conf().set("spark.sql.sources.partitionOverwriteMode", "dynamic");
        }
        if (!spark.conf().contains("spark.sql.hive.convertMetastoreOrc")) {
            // P0: allow INSERT OVERWRITE target while reading target (prev partition)
            spark.conf().set("spark.sql.hive.convertMetastoreOrc", "false");
        }
        if (!spark.conf().contains("spark.sql.adaptive.enabled")) {
            spark.conf().set("spark.sql.adaptive.enabled", "true");
        }
    }

    private static List<String> resolveBizDates(Args a) {
        if (a.backfillFrom != null && a.backfillTo != null) {
            return BizDates.range(a.backfillFrom, a.backfillTo);
        }
        if (a.bizDate != null && !a.bizDate.trim().isEmpty()) {
            return Collections.singletonList(BizDates.format(BizDates.parse(a.bizDate)));
        }
        throw new IllegalArgumentException(
                "require --biz-date yyyy-MM-dd (DS: --biz-date $[yyyy-MM-dd-1]) "
                        + "or --backfill-from --backfill-to");
    }

    private static void syncSnapshot(SparkSession spark, SyncJobConfig job,
                                     TableSyncConfig cfg, String bizDate) throws Exception {
        String prevDate = BizDates.format(BizDates.prev(BizDates.parse(bizDate)));
        LOG.info("==== snapshot table={} bizDate={} prevDate={} full_init={} ====",
                cfg.name(), bizDate, prevDate, cfg.fullInit());
        long t0 = System.currentTimeMillis();

        if (job.dryRun()) {
            LOG.info("dry-run table={} bizDate={} would write partition {}",
                    cfg.name(), bizDate, bizDate);
            return;
        }

        registerKms(spark, cfg);
        MysqlExtractor extractor = new MysqlExtractor(spark, cfg);
        HiveTableMerger merger = new HiveTableMerger(spark, cfg);

        boolean hasPrev = merger.partitionHasData(prevDate);
        Dataset<Row> inc;
        if (hasPrev) {
            inc = extractor.extractByBizDate(bizDate);
        } else if (cfg.fullInit()) {
            LOG.warn("prev partition {} missing, full_init=true → load full source as {}", prevDate, bizDate);
            inc = extractor.extractFull();
        } else {
            throw new IllegalStateException(
                    "previous snapshot partition missing: table=" + cfg.targetTable()
                            + ", dt=" + prevDate
                            + ", required for biz_date=" + bizDate
                            + ". Set sync.full_init=true for first full load.");
        }

        inc = inc.persist(org.apache.spark.storage.StorageLevel.MEMORY_AND_DISK());
        try {
            long incCount = inc.count();
            LOG.info("increment ready table={}, dt={}, rows={}", cfg.name(), bizDate, incCount);
            long rows = merger.mergeSnapshot(inc, bizDate, hasPrev ? prevDate : null, hasPrev, cfg.fullInit() && !hasPrev);
            LOG.info("==== done table={}, dt={}, snapshot_rows={}, cost={}ms ====",
                    cfg.name(), bizDate, rows, System.currentTimeMillis() - t0);
        } finally {
            inc.unpersist();
        }
    }

    private static void registerKms(SparkSession spark, TableSyncConfig cfg) {
        java.util.Map<String, String> kms = cfg.kmsOptions();
        String url = firstNonEmpty(System.getenv("KMS_GATEWAY_URL"),
                System.getProperty("kms.gateway.url"), kms.get("kms.gateway.url"));
        String token = firstNonEmpty(System.getenv("KMS_GATEWAY_TOKEN"),
                System.getProperty("kms.gateway.token"), kms.get("kms.gateway.token"));
        long ttlMs = 30L * 60L * 1000L;
        String ttlSec = firstNonEmpty(System.getenv("KMS_CACHE_TTL_SECONDS"),
                System.getProperty("kms.cache.ttl.seconds"), kms.get("kms.cache_ttl_seconds"));
        if (ttlSec != null) {
            try {
                ttlMs = Math.max(30L, Long.parseLong(ttlSec.trim())) * 1000L;
            } catch (Exception ignore) {
                // keep default
            }
        }
        if (url == null || url.trim().isEmpty()) {
            throw new IllegalStateException("KMS_GATEWAY_URL or kms.gateway_url is required");
        }
        // 传入 UDF 构造参数，序列化到 executor（不依赖 executorEnv）
        spark.udf().register("kms_get_key",
                new com.credithc.sync.transform.KmsGetKeyUdf(url, token, ttlMs),
                DataTypes.BinaryType);
        spark.udf().register("kms_get_key_id",
                new com.credithc.sync.transform.KmsGetKeyIdUdf(url, token, ttlMs),
                DataTypes.StringType);
        spark.udf().register("kms_gcm_aad",
                new com.credithc.sync.transform.KmsGcmAadUdf(url, token, ttlMs),
                DataTypes.StringType);
        // AES-GCM + configurable AAD
        spark.udf().register("aes_decrypt_gcm", new com.credithc.sync.transform.AesDecryptGcmUdf.NoAad(), DataTypes.BinaryType);
        spark.udf().register("aes_decrypt_gcm_aad", new com.credithc.sync.transform.AesDecryptGcmUdf.WithAad(), DataTypes.BinaryType);
        spark.udf().register("gcm_aad", new com.credithc.sync.transform.GcmAadUdf.Composite(), DataTypes.StringType);
        spark.udf().register("gcm_aad_simple", new com.credithc.sync.transform.GcmAadUdf.Simple(), DataTypes.StringType);
    }

    private static String firstNonEmpty(String... vs) {
        for (String v : vs) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return null;
    }

    static final class Args {
        String configPath;
        String tablesFilter;
        String bizDate;
        String backfillFrom;
        String backfillTo;
        boolean dryRun;
        boolean continueOnError;

        static Args parse(String[] args) {
            Args a = new Args();
            for (int i = 0; i < args.length; i++) {
                String s = args[i];
                if ("--config".equals(s) && i + 1 < args.length) {
                    a.configPath = args[++i];
                } else if ("--tables".equals(s) && i + 1 < args.length) {
                    a.tablesFilter = args[++i];
                } else if ("--biz-date".equals(s) && i + 1 < args.length) {
                    a.bizDate = args[++i];
                } else if ("--backfill-from".equals(s) && i + 1 < args.length) {
                    a.backfillFrom = args[++i];
                } else if ("--backfill-to".equals(s) && i + 1 < args.length) {
                    a.backfillTo = args[++i];
                } else if ("--dry-run".equals(s)) {
                    a.dryRun = true;
                } else if ("--continue-on-error".equals(s)) {
                    a.continueOnError = true;
                } else if (s.endsWith(".yaml") || s.endsWith(".yml")) {
                    a.configPath = s;
                } else {
                    throw new IllegalArgumentException("unknown arg: " + s);
                }
            }
            if (a.configPath == null || a.configPath.trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "usage: --config job.yaml --biz-date yyyy-MM-dd | --backfill-from A --backfill-to B");
            }
            return a;
        }
    }
}
