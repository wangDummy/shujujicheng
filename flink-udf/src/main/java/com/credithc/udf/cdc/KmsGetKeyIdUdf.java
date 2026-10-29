package com.credithc.udf.cdc;

import com.credithc.udf.kms.GatewayKeyClient;
import com.credithc.udf.kms.KmsClients;
import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;
import org.apache.flink.cdc.common.udf.UserDefinedFunctionContext;

/**
 * kms_get_key_id(encvid) -> KMS key_id (same cache as DEK).
 */
public class KmsGetKeyIdUdf implements UserDefinedFunction {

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

    public String eval(String encvid) {
        if (encvid == null || encvid.trim().isEmpty()) {
            return null;
        }
        if (client == null) {
            try {
                open();
            } catch (Exception e) {
                throw new RuntimeException("kms_get_key_id open failed: " + e.getMessage(), e);
            }
        }
        String kid = client.getKeyInfo(encvid.trim()).keyId;
        if (kid == null || kid.isEmpty()) {
            throw new IllegalStateException("gateway response missing key_id for " + encvid);
        }
        return kid;
    }
}
