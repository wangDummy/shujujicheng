package com.credithc.sync.extract;

import com.credithc.sync.config.TableSyncConfig;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 水位谓词：多列 OR、单列兼容。 */
public class WatermarkPredicateTest {

    private static MysqlExtractor extractor(Map<String, Object> source) {
        Map<String, Object> raw = new HashMap<String, Object>();
        raw.put("name", "t");
        raw.put("source", source);
        return new MysqlExtractor(null, new TableSyncConfig(raw));
    }

    @Test
    public void singleColumnDateTime() {
        MysqlExtractor e = extractor(new HashMap<String, Object>());
        String sql = e.buildBizDatePredicate(
                Collections.singletonList("update_time"), "2026-10-25", "2026-10-27");
        assertEquals("(`update_time` >= TIMESTAMP '2026-10-25 00:00:00'"
                + " AND `update_time` < TIMESTAMP '2026-10-27 00:00:00')", sql);
    }

    @Test
    public void multiColumnOr() {
        MysqlExtractor e = extractor(new HashMap<String, Object>());
        String sql = e.buildBizDatePredicate(
                Arrays.asList("update_time", "create_time"), "2026-10-25", "2026-10-27");
        assertTrue(sql.startsWith("((`update_time`"));
        assertTrue(sql.contains(" OR ("));
        assertTrue(sql.endsWith(")"));
        assertTrue(sql.contains("`create_time` >= TIMESTAMP '2026-10-25 00:00:00'"));
    }

    @Test
    public void multiColumnLongOr() {
        Map<String, Object> src = new HashMap<String, Object>();
        src.put("watermark_type", "timestamp_ms");
        MysqlExtractor e = extractor(src);
        String sql = e.buildBizDatePredicate(
                Arrays.asList("ts1", "ts2"), "2026-10-25", "2026-10-27");
        assertTrue(sql.contains(" OR "));
        assertTrue(sql.contains("`ts1` >="));
        assertTrue(sql.contains("`ts2` <"));
    }

    @Test
    public void configFallbackAndWindow() {
        Map<String, Object> src = new HashMap<String, Object>();
        TableSyncConfig cfg = new TableSyncConfig(Collections.singletonMap("source", src));
        assertEquals(Collections.singletonList("update_time"), cfg.watermarkColumns());
        assertEquals(1, cfg.watermarkWindowDays());

        src.put("watermark_columns", Arrays.asList("update_time", "create_time"));
        src.put("watermark_window_days", 2);
        List<String> cols = cfg.watermarkColumns();
        assertEquals(2, cols.size());
        assertEquals("create_time", cols.get(1));
        assertEquals(2, cfg.watermarkWindowDays());
    }

    @Test(expected = IllegalArgumentException.class)
    public void badWatermarkTypeRejected() {
        Map<String, Object> src = new HashMap<String, Object>();
        src.put("jdbc_url", "jdbc:mysql://x/y");
        src.put("primary_keys", Arrays.asList("id"));
        src.put("watermark_type", "datatime");
        src.put("columns", Arrays.asList("id"));
        Map<String, Object> raw = new HashMap<String, Object>();
        raw.put("name", "t");
        raw.put("source", src);
        raw.put("target", Collections.singletonMap("table", "hive.t"));
        new TableSyncConfig(raw).validate();
    }
}
