package com.credithc.udf.cdc;

import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

/**
 * aes_decrypt_gcm_str(envelope, dek [, aad]) -> UTF-8 STRING plaintext.
 *
 * <p>Same as {@link AesDecryptGcmUdf} but returns text directly —
 * avoids broken CAST(BYTES AS STRING) on this Flink CDC fork.
 */
public class AesDecryptGcmStrUdf implements UserDefinedFunction {

    @Override
    public DataType getReturnType() {
        return DataTypes.STRING();
    }

    public String eval(String envelope, byte[] key) {
        return eval(envelope, key, null);
    }

    public String eval(String envelope, byte[] key, String aad) {
        byte[] plain = new AesDecryptGcmUdf().eval(envelope, key, aad);
        if (plain == null) {
            return null;
        }
        return new String(plain, java.nio.charset.StandardCharsets.UTF_8);
    }
}
