package com.credithc.sync.transform;

import com.credithc.sync.crypto.AesGcmDecryptor;
import org.apache.spark.sql.api.java.UDF1;
import org.apache.spark.sql.api.java.UDF3;

import java.io.Serializable;

/**
 * Build GCM AAD (configurable).
 *
 * <pre>
 * gcm_aad('credithc')                         -- simple AAD (other projects)
 * gcm_aad('encv1', 'key-id', 'credithc')      -- business: version + NUL + keyId + NUL + context
 * </pre>
 */
public final class GcmAadUdf implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Simple AAD: whole UTF-8 string. */
    public static final class Simple implements UDF1<String, String>, Serializable {
        private static final long serialVersionUID = 1L;

        @Override
        public String call(String aad) {
            return aad == null ? "" : aad;
        }
    }

    /** Composite AAD string with embedded NUL bytes (for aes_decrypt_gcm 3-arg). */
    public static final class Composite implements UDF3<String, String, String, String>, Serializable {
        private static final long serialVersionUID = 1L;

        @Override
        public String call(String version, String keyId, String context) {
            return AesGcmDecryptor.compositeAadString(version, keyId, context);
        }
    }
}
