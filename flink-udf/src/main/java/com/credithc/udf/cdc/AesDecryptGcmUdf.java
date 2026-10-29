package com.credithc.udf.cdc;

import com.credithc.udf.crypto.AesGcmDecryptor;
import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

/**
 * AES-GCM decrypt for envelope encvid$iv$cipher.
 *
 * <pre>
 * aes_decrypt_gcm(cipher, kms_get_key('encv1'))                          -- no AAD
 * aes_decrypt_gcm(cipher, kms_get_key('encv1'), 'credithc')              -- simple AAD
 * aes_decrypt_gcm(cipher, kms_get_key('encv1'), gcm_aad('encv1', id, 'credithc'))
 * </pre>
 *
 * <p>Flink CDC 3.4 pipeline registration:
 *
 * <pre>
 * pipeline:
 *   user-defined-function:
 *     - name: aes_decrypt_gcm
 *       classpath: com.credithc.udf.cdc.AesDecryptGcmUdf
 * </pre>
 */
public class AesDecryptGcmUdf implements UserDefinedFunction {

    @Override
    public DataType getReturnType() {
        return DataTypes.BYTES();
    }

    /** 2-arg: no AAD. */
    public byte[] eval(String envelope, byte[] key) {
        return eval(envelope, key, null);
    }

    /**
     * 3-arg: AAD is UTF-8 of the string (simple, or composite built by gcm_aad).
     * Empty / null AAD means no AAD.
     */
    public byte[] eval(String envelope, byte[] key, String aad) {
        if (envelope == null || envelope.trim().isEmpty() || key == null) {
            return null;
        }
        byte[] a = (aad == null || aad.isEmpty()) ? null : AesGcmDecryptor.utf8(aad);
        return AesGcmDecryptor.decryptEnvelope(envelope, key, a);
    }
}
