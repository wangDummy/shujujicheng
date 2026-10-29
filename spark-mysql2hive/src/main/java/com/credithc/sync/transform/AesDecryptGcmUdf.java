package com.credithc.sync.transform;

import com.credithc.sync.crypto.AesGcmDecryptor;
import org.apache.spark.sql.api.java.UDF2;
import org.apache.spark.sql.api.java.UDF3;

import java.io.Serializable;

/**
 * AES-GCM decrypt for envelope encvid$iv$cipher.
 *
 * <pre>
 * aes_decrypt_gcm(cipher, kms_get_key('encv1'))                          -- no AAD
 * aes_decrypt_gcm(cipher, kms_get_key('encv1'), 'credithc')              -- simple AAD
 * aes_decrypt_gcm(cipher, kms_get_key('encv1'), gcm_aad('encv1', id, 'credithc'))
 * </pre>
 */
public final class AesDecryptGcmUdf implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 2-arg: no AAD. */
    public static final class NoAad implements UDF2<String, byte[], byte[]>, Serializable {
        private static final long serialVersionUID = 1L;

        @Override
        public byte[] call(String envelope, byte[] key) {
            if (envelope == null || envelope.trim().isEmpty() || key == null) {
                return null;
            }
            return AesGcmDecryptor.decryptEnvelope(envelope, key, null);
        }
    }

    /**
     * 3-arg: AAD is UTF-8 of the string (simple, or composite built by gcm_aad).
     * Empty / null AAD means no AAD.
     */
    public static final class WithAad implements UDF3<String, byte[], String, byte[]>, Serializable {
        private static final long serialVersionUID = 1L;

        @Override
        public byte[] call(String envelope, byte[] key, String aad) {
            if (envelope == null || envelope.trim().isEmpty() || key == null) {
                return null;
            }
            byte[] a = (aad == null || aad.isEmpty()) ? null : AesGcmDecryptor.utf8(aad);
            return AesGcmDecryptor.decryptEnvelope(envelope, key, a);
        }
    }
}
