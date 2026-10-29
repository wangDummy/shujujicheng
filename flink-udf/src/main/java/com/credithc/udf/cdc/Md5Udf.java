package com.credithc.udf.cdc;

import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * md5(text) -> 32-char lowercase hex digest (same as Spark {@code md5()}).
 *
 * <p>Flink CDC transform has no builtin MD5. Register:
 *
 * <pre>
 * pipeline:
 *   user-defined-function:
 *     - name: md5
 *       classpath: com.credithc.udf.cdc.Md5Udf
 * </pre>
 */
public class Md5Udf implements UserDefinedFunction {

    @Override
    public DataType getReturnType() {
        return DataTypes.STRING();
    }

    public String eval(String text) {
        if (text == null) {
            return null;
        }
        return hexMd5(text.getBytes(StandardCharsets.UTF_8));
    }

    public String eval(byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        return hexMd5(bytes);
    }

    static String hexMd5(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(data);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("md5 failed: " + e.getMessage(), e);
        }
    }
}
