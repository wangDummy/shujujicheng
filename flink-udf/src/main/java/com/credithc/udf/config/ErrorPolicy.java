package com.credithc.udf.config;

/**
 * 解密失败时的处理策略。
 *
 * <p>机房迁移场景建议默认 FAIL，保证密文不会以“已解密”形态落到 Paimon。
 */
public enum ErrorPolicy {
    /** 直接抛出异常，让作业失败，便于发现密钥/API/数据问题。 */
    FAIL,
    /** 返回 NULL，并打点计数，适合允许脏数据旁路的接入。 */
    NULL,
    /** 返回原始密文，便于对照排查。 */
    RETURN_CIPHER;

    public static ErrorPolicy from(String raw, ErrorPolicy def) {
        if (raw == null || raw.trim().isEmpty()) {
            return def;
        }
        String s = raw.trim().toUpperCase().replace('-', '_');
        if ("FAIL".equals(s)) {
            return FAIL;
        }
        if ("NULL".equals(s)) {
            return NULL;
        }
        if ("RETURN_CIPHER".equals(s) || "CIPHER".equals(s) || "KEEP_CIPHER".equals(s)) {
            return RETURN_CIPHER;
        }
        throw new IllegalArgumentException("Unknown error policy: " + raw);
    }
}
