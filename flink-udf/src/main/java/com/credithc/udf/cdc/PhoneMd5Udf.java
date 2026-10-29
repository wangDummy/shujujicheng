package com.credithc.udf.cdc;

import com.credithc.udf.crypto.AesGcmDecryptor;
import com.credithc.udf.kms.GatewayKeyClient;
import com.credithc.udf.kms.KmsClients;
import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;
import org.apache.flink.cdc.common.udf.UserDefinedFunctionContext;

import java.nio.charset.StandardCharsets;

/**
 * phone_md5(cipher [, context [, salt_encvid]]) -> md5(normalized_phone + salt)
 *
 * <p>Business formula (Spark snapshot job parity):
 * {@code md5(concat(regexp_replace(decrypt(cipher), '-| |\\+86', ''), salt))}
 *
 * <ul>
 *   <li>cipher envelope: {@code encvid$iv$cipher}</li>
 *   <li>DEK: {@code kms_get_key(encvid)}</li>
 *   <li>AAD: {@code gcm_aad(encvid, kms_get_key_id(encvid), context)} — context default {@code credithc}</li>
 *   <li>salt: UTF-8 of {@code kms_get_key(salt_encvid)} — default {@code salt1}</li>
 * </ul>
 *
 * <p>Single-UDF path: no builtin concat/REGEXP_REPLACE/CAST needed on the fork
 * whose Janino cannot compile builtin static calls.
 */
public class PhoneMd5Udf implements UserDefinedFunction {

    private static final String DEFAULT_CONTEXT = "credithc";
    private static final String DEFAULT_SALT_ID = "salt1";

    private transient GatewayKeyClient client;

    @Override
    public void open() throws Exception {
        this.client = KmsClients.get(null, null, 0L, null);
    }

    @Override
    public void open(UserDefinedFunctionContext context) throws Exception {
        this.client = KmsClients.get(null, null, 0L, KmsGetKeyUdf.configMap(context));
    }

    @Override
    public void close() throws Exception {
        this.client = null;
    }

    @Override
    public DataType getReturnType() {
        return DataTypes.STRING();
    }

    public String eval(String cipher) {
        return eval(cipher, DEFAULT_CONTEXT, DEFAULT_SALT_ID);
    }

    public String eval(String cipher, String context) {
        return eval(cipher, context, DEFAULT_SALT_ID);
    }

    public String eval(String cipher, String context, String saltEncvid) {
        if (cipher == null || cipher.trim().isEmpty()) {
            return null;
        }
        if (client == null) {
            try {
                open();
            } catch (Exception e) {
                throw new RuntimeException("phone_md5 open failed: " + e.getMessage(), e);
            }
        }
        String env = cipher.trim();
        String encvid = env.split("\\$", -1)[0];
        String ctx = context == null || context.isEmpty() ? DEFAULT_CONTEXT : context;
        String saltId = saltEncvid == null || saltEncvid.isEmpty() ? DEFAULT_SALT_ID : saltEncvid;

        byte[] dek = client.getDek(encvid);
        String keyId = client.getKeyInfo(encvid).keyId;
        if (keyId == null || keyId.isEmpty()) {
            throw new IllegalStateException("gateway response missing key_id for " + encvid);
        }
        String aad = AesGcmDecryptor.compositeAadString(encvid, keyId, ctx);
        byte[] plain = AesGcmDecryptor.decryptEnvelope(env, dek, AesGcmDecryptor.utf8(aad));
        String phone = new String(plain, StandardCharsets.UTF_8);

        String cleaned = phone.replaceAll("-| |\\+86", "");
        byte[] saltBytes = client.getDek(saltId);
        String salt = new String(saltBytes, StandardCharsets.UTF_8);

        return Md5Udf.hexMd5((cleaned + salt).getBytes(StandardCharsets.UTF_8));
    }
}
