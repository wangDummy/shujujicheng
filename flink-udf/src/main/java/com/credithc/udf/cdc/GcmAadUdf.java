package com.credithc.udf.cdc;

import com.credithc.udf.crypto.AesGcmDecryptor;
import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

/**
 * Build GCM AAD.
 *
 * <pre>
 * gcm_aad('credithc')                         -- simple AAD (other projects)
 * gcm_aad('encv1', 'key-id', 'credithc')      -- business: version + NUL + keyId + NUL + context
 * </pre>
 *
 * <p>Register the same class twice if you need both names:
 *
 * <pre>
 * pipeline:
 *   user-defined-function:
 *     - name: gcm_aad
 *       classpath: com.credithc.udf.cdc.GcmAadUdf
 *     - name: gcm_aad_simple
 *       classpath: com.credithc.udf.cdc.GcmAadUdf
 * </pre>
 */
public class GcmAadUdf implements UserDefinedFunction {

    @Override
    public DataType getReturnType() {
        return DataTypes.STRING();
    }

    /** Simple AAD: whole UTF-8 string. */
    public String eval(String aad) {
        return aad == null ? "" : aad;
    }

    /** Composite AAD string with embedded NUL bytes (for aes_decrypt_gcm 3-arg). */
    public String eval(String version, String keyId, String context) {
        return AesGcmDecryptor.compositeAadString(version, keyId, context);
    }
}
