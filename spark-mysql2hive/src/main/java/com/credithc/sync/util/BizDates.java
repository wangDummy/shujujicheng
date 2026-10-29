package com.credithc.sync.util;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 小海豚日期参数工具。约定 biz_date 为 {@code yyyy-MM-dd}，
 * 例如调度参数 {@code $[yyyy-MM-dd-1]} 传入时已被替换为 {@code 2026-10-11}。
 */
public final class BizDates implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private BizDates() {
    }

    /** 解析 yyyy-MM-dd。 */
    public static LocalDate parse(String bizDate) {
        if (bizDate == null || bizDate.trim().isEmpty()) {
            throw new IllegalArgumentException("biz_date is required (e.g. 2026-10-11 from DS $[yyyy-MM-dd-1])");
        }
        String s = bizDate.trim();
        // 兼容误传时间戳字符串
        if (s.length() > 10) {
            s = s.substring(0, 10);
        }
        try {
            return LocalDate.parse(s, DAY);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("invalid biz_date (expect yyyy-MM-dd): " + bizDate, e);
        }
    }

    public static String format(LocalDate d) {
        return d.format(DAY);
    }

    public static LocalDate next(LocalDate d) {
        return d.plusDays(1);
    }

    public static LocalDate prev(LocalDate d) {
        return d.minusDays(1);
    }

    /**
     * 增量窗口起点：biz_date 往前 (windowDays-1) 天。
     * windowDays=1 → 当天；=2 → biz_date 前一天 + 当天。
     */
    public static LocalDate windowStart(LocalDate bizDate, int windowDays) {
        int back = Math.max(1, windowDays) - 1;
        return bizDate.minusDays(back);
    }

    /** 当日 0 点 epoch 毫秒（Asia/Shanghai） */
    public static long dayStartEpochMs(String bizDate) {
        return parse(bizDate).atStartOfDay(ZONE).toInstant().toEpochMilli();
    }

    public static long dayEndExclusiveEpochMs(String bizDate) {
        return next(parse(bizDate)).atStartOfDay(ZONE).toInstant().toEpochMilli();
    }

    /**
     * 生成补数日期序列 [from, to] 闭区间、升序。
     */
    public static java.util.List<String> range(String from, String to) {
        LocalDate a = parse(from);
        LocalDate b = parse(to);
        if (b.isBefore(a)) {
            throw new IllegalArgumentException("backfill from > to: " + from + " > " + to);
        }
        java.util.List<String> out = new java.util.ArrayList<String>();
        LocalDate c = a;
        while (!c.isAfter(b)) {
            out.add(format(c));
            c = c.plusDays(1);
        }
        return out;
    }
}
