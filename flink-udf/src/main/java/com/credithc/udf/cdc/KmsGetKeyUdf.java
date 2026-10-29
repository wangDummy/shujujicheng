package com.credithc.udf.cdc;

import com.credithc.udf.kms.GatewayKeyClient;
import com.credithc.udf.kms.KmsClients;
import org.apache.flink.cdc.common.configuration.Configuration;
import org.apache.flink.cdc.common.types.DataTypes;
import org.apache.flink.cdc.common.types.DataType;
import org.apache.flink.cdc.common.udf.UserDefinedFunction;
import org.apache.flink.cdc.common.udf.UserDefinedFunctionContext;

import java.util.Map;

/**
 * kms_get_key(encv_id) -> plaintext DEK (BYTES) via KMS gateway.
 *
 * <p>Config (TaskManager process must see one of these):
 * <ul>
 *   <li>env {@code KMS_GATEWAY_URL} / {@code KMS_GATEWAY_TOKEN} / {@code KMS_CACHE_TTL_SECONDS}</li>
 *   <li>JVM {@code -Dkms.gateway.url=...}</li>
 * </ul>
 */
public class KmsGetKeyUdf implements UserDefinedFunction {

    private transient GatewayKeyClient client;

    @Override
    public void open() throws Exception {
        this.client = KmsClients.get(null, null, 0L, null);
    }

    @Override
    public void open(UserDefinedFunctionContext context) throws Exception {
        this.client = KmsClients.get(null, null, 0L, configMap(context));
    }

    @Override
    public void close() throws Exception {
        this.client = null;
    }

    @Override
    public DataType getReturnType() {
        return DataTypes.BYTES();
    }

    static Map<String, String> configMap(UserDefinedFunctionContext context) {
        if (context == null) {
            return null;
        }
        try {
            Configuration c = context.configuration();
            return c == null ? null : c.toMap();
        } catch (Exception e) {
            return null;
        }
    }

    public byte[] eval(String encvId) {
        if (encvId == null || encvId.trim().isEmpty()) {
            return null;
        }
        if (client == null) {
            try {
                open();
            } catch (Exception e) {
                throw new RuntimeException("kms_get_key open failed: " + e.getMessage(), e);
            }
        }
        try {
            return client.getDek(encvId.trim());
        } catch (RuntimeException e) {
            throw new RuntimeException("kms_get_key failed encvid=" + encvId + ": " + e.getMessage(), e);
        }
    }
}
