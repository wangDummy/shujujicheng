package com.credithc.udf.cdc;

import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

/**
 * Backward-compatible alias for {@link AesDecryptGcmEnvelopeUdf} using
 * {@code version$iv$context$ciphertext}.
 */
public class AesDecryptGcmContextUdf implements UserDefinedFunction {

    private final AesDecryptGcmEnvelopeUdf delegate = new AesDecryptGcmEnvelopeUdf();

    @Override
    public DataType getReturnType() {
        return DataTypes.BYTES();
    }

    public byte[] eval(String envelope, byte[] key) {
        return delegate.eval(envelope, key);
    }
}
