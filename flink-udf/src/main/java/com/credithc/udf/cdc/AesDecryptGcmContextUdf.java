package com.credithc.udf.cdc;

import com.credithc.udf.crypto.AesGcmDecryptor;
import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

/**
 * Decrypts a four-part envelope {@code version$random$context$ciphertext}.
 * The random field is a Base64URL GCM IV, ciphertext is Base64URL
 * {@code cipher||tag}, and context is used as UTF-8 GCM AAD.
 */
public class AesDecryptGcmContextUdf implements UserDefinedFunction {

    @Override
    public DataType getReturnType() {
        return DataTypes.BYTES();
    }

    public byte[] eval(String envelope, byte[] key) {
        if (envelope == null || envelope.trim().isEmpty() || key == null) {
            return new byte[0];
        }
        String[] parts = envelope.trim().split("\\$", -1);
        if (parts.length != 4) {
            throw new IllegalArgumentException(
                    "Envelope must be version$random$context$ciphertext, nparts=" + parts.length);
        }
        for (String part : parts) {
            if (part.isEmpty()) {
                return new byte[0];
            }
        }

        byte[] iv = AesGcmDecryptor.b64url(parts[1]);
        byte[] body = AesGcmDecryptor.b64url(parts[3]);
        byte[] aad = AesGcmDecryptor.utf8(parts[2]);
        return AesGcmDecryptor.decrypt(iv, body, key, aad);
    }
}
