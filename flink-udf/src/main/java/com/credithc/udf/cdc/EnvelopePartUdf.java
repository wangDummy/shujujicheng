package com.credithc.udf.cdc;

import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

/**
 * Split ciphertext envelope {@code encvid$iv$cipher} by a fixed separator.
 *
 * <p><b>Contract: exactly 3 segments</b> ({@code encvid$iv$cipher}). Indices are
 * counted from the left. {@link com.credithc.udf.crypto.AesGcmDecryptor} takes the
 * last two segments from the right — same result only for 3-part envelopes.
 * Do not use on 4-part layouts (e.g. {@code algo$encvid$iv$cipher}).
 *
 * <p>Replaces the non-existent {@code SPLIT_INDEX} builtin in Flink CDC transform
 * expressions. Signature mirrors Spark {@code split(col, '$')[idx]}.
 *
 * <pre>
 * envelope_part(phone_cipher, 0)  -- encvid
 * envelope_part(phone_cipher, 1)  -- iv (Base64URL)
 * envelope_part(phone_cipher, 2)  -- cipher||tag (Base64URL)
 * </pre>
 *
 * <p>Registration (pipeline YAML only — SQL Client needs {@code com.credithc.udf.EnvelopePartUDF}):
 *
 * <pre>
 * pipeline:
 *   user-defined-function:
 *     - name: envelope_part
 *       classpath: com.credithc.udf.cdc.EnvelopePartUdf
 * </pre>
 */
public class EnvelopePartUdf implements UserDefinedFunction {

    @Override
    public DataType getReturnType() {
        return DataTypes.STRING();
    }

    /**
     * @param envelope full ciphertext, typically {@code encvid$iv$cipher}
     * @param idx 0-based part index; out of range returns null
     */
    public String eval(String envelope, Integer idx) {
        if (envelope == null || envelope.isEmpty() || idx == null || idx < 0) {
            return null;
        }
        String[] p = envelope.split("\\$", -1);
        if (idx >= p.length) {
            return null;
        }
        return p[idx];
    }
}
