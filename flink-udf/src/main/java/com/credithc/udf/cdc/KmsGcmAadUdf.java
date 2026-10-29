package com.credithc.udf.cdc;

import com.credithc.udf.crypto.AesGcmDecryptor;
import com.credithc.udf.kms.GatewayKeyClient;
import com.credithc.udf.kms.KmsClients;
import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;
import org.apache.flink.cdc.common.udf.UserDefinedFunctionContext;

/**
 * kms_gcm_aad(encvid, context) -> version + NUL + keyId + NUL + context.
 */
public class KmsGcmAadUdf implements UserDefinedFunction {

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

    public String eval(String encvid, String context) {
        if (encvid == null || encvid.trim().isEmpty() || context == null) {
            return null;
        }
        if (client == null) {
            try {
                open();
            } catch (Exception e) {
                throw new RuntimeException("kms_gcm_aad open failed: " + e.getMessage(), e);
            }
        }
        String version = encvid.trim();
        String keyId = client.getKeyInfo(version).keyId;
        if (keyId == null || keyId.isEmpty()) {
            throw new IllegalStateException("gateway response missing key_id for " + version);
        }
        return AesGcmDecryptor.compositeAadString(version, keyId, context);
    }
}
