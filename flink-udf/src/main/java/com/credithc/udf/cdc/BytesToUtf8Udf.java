package com.credithc.udf.cdc;

import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

import java.nio.charset.StandardCharsets;

/**
 * bytes_to_utf8(bytes) -> UTF-8 STRING.
 *
 * <p>CAST(BYTES AS STRING) on this stack is Object.toString() ({@code [B@...}).
 * Use this UDF instead when a BYTES UDF result must become text
 * (e.g. salt from {@code kms_get_key('salt1')}, or decrypted UTF-8).
 */
public class BytesToUtf8Udf implements UserDefinedFunction {

    @Override
    public DataType getReturnType() {
        return DataTypes.STRING();
    }

    public String eval(byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
