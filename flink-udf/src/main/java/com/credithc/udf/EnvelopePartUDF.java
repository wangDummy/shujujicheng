package com.credithc.udf;

import org.apache.flink.table.annotation.DataTypeHint;
import org.apache.flink.table.annotation.FunctionHint;
import org.apache.flink.table.functions.ScalarFunction;

/**
 * Split ciphertext envelope {@code encvid$iv$cipher} by {@code $}.
 *
 * <p>Flink SQL Client ScalarFunction twin of {@code com.credithc.udf.cdc.EnvelopePartUdf}.
 * Pipeline YAML should register the cdc class; SQL Client can only load ScalarFunction.
 *
 * <pre>
 *   envelope_part(phone_cipher, 0)  -- encvid
 *   envelope_part(phone_cipher, 1)  -- iv
 *   envelope_part(phone_cipher, 2)  -- cipher||tag
 * </pre>
 */
@FunctionHint(
        input = {@DataTypeHint("STRING"), @DataTypeHint("INT")},
        output = @DataTypeHint("STRING")
)
public class EnvelopePartUDF extends ScalarFunction {

    private static final long serialVersionUID = 1L;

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
