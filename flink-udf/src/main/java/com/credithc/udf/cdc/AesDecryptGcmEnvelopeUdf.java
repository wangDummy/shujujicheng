package com.credithc.udf.cdc;

import com.credithc.udf.crypto.AesGcmDecryptor;
import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;

import java.util.regex.Pattern;

/** Generic AES-GCM envelope decryptor with configurable delimiter and field indexes. */
public class AesDecryptGcmEnvelopeUdf implements UserDefinedFunction {

    @Override
    public DataType getReturnType() {
        return DataTypes.BYTES();
    }

    /** Defaults to {@code version$iv$context$ciphertext}. */
    public byte[] eval(String envelope, byte[] key) {
        return eval(envelope, key, "$", 1, 3, 2, null);
    }

    /**
     * @param delimiter literal separator between envelope fields
     * @param ivIndex zero-based IV field index
     * @param ciphertextIndex zero-based {@code cipher||tag} field index
     * @param contextIndex zero-based AAD field index; use a negative value when contextValue supplies AAD
     * @param contextValue external AAD value; when non-null, overrides the context field
     */
    public byte[] eval(String envelope, byte[] key, String delimiter,
                       Integer ivIndex, Integer ciphertextIndex,
                       Integer contextIndex, String contextValue) {
        if (envelope == null || envelope.trim().isEmpty() || key == null) {
            return new byte[0];
        }
        if (delimiter == null || delimiter.isEmpty() || ivIndex == null
                || ciphertextIndex == null || contextIndex == null) {
            return new byte[0];
        }

        String[] parts = envelope.trim().split(Pattern.quote(delimiter), -1);
        if (ivIndex < 0 || ciphertextIndex < 0 || ivIndex >= parts.length
                || ciphertextIndex >= parts.length) {
            return new byte[0];
        }

        String ivPart = parts[ivIndex];
        String ciphertextPart = parts[ciphertextIndex];
        if (ivPart.isEmpty() || ciphertextPart.isEmpty()) {
            return new byte[0];
        }

        String context = contextValue;
        if (context == null && contextIndex >= 0) {
            if (contextIndex >= parts.length) {
                return new byte[0];
            }
            context = parts[contextIndex];
            if (context.isEmpty()) {
                return new byte[0];
            }
        }

        byte[] aad = context == null ? null : AesGcmDecryptor.utf8(context);
        return AesGcmDecryptor.decrypt(
                AesGcmDecryptor.b64url(ivPart), AesGcmDecryptor.b64url(ciphertextPart), key, aad);
    }
}
