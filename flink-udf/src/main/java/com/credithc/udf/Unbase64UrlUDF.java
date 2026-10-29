package com.credithc.udf;

import com.credithc.udf.util.Base64s;
import org.apache.flink.table.annotation.DataTypeHint;
import org.apache.flink.table.annotation.FunctionHint;
import org.apache.flink.table.functions.ScalarFunction;

/**
 * Base64URL 解码（兼容无 padding）。Flink FROM_BASE64 对 URL-safe 不友好时用本 UDF。
 *
 * <pre>
 *   SELECT unbase64url(SPLIT_INDEX(phone_cipher, '$', 2));
 * </pre>
 */
@FunctionHint(
        input = {@DataTypeHint("STRING")},
        output = @DataTypeHint("BYTES")
)
public class Unbase64UrlUDF extends ScalarFunction {

    private static final long serialVersionUID = 1L;

    public byte[] eval(String s) {
        if (s == null || s.isEmpty()) {
            return null;
        }
        return Base64s.decode(s.trim());
    }
}
