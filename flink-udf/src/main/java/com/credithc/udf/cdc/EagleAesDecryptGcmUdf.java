package com.credithc.udf.cdc;

import com.credithc.udf.crypto.AesGcmDecryptor;
import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

/**
 * Decrypts the Eagle envelope {@code version$random$context$ciphertext}.
 * The random field is a Base64URL-encoded GCM IV, ciphertext is
 * Base64URL-encoded {@code cipher||tag}, and context is used as UTF-8 GCM AAD.
 */
public class EagleAesDecryptGcmUdf implements UserDefinedFunction {

    @Override
    public DataType getReturnType() {
        return DataTypes.BYTES();
    }

    public byte[] eval(String envelope, byte[] key) {
        if (envelope == null || envelope.trim().isEmpty() || key == null) {
            return null;
        }
        String[] parts = envelope.trim().split("\\$", -1);
        if (parts.length != 4) {
            throw new IllegalArgumentException(
                    "Eagle envelope must be version$random$context$ciphertext, nparts=" + parts.length);
        }
        if (parts[0].isEmpty() || parts[1].isEmpty() || parts[2].isEmpty() || parts[3].isEmpty()) {
            throw new IllegalArgumentException("Eagle envelope fields must not be empty");
        }

        byte[] iv = AesGcmDecryptor.b64url(parts[1]);
        byte[] body = AesGcmDecryptor.b64url(parts[3]);
        byte[] aad = AesGcmDecryptor.utf8(parts[2]);
        return AesGcmDecryptor.decrypt(iv, body, key, aad);
    }
}
