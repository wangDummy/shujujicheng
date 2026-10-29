package com.credithc.udf;

import com.credithc.udf.kms.GatewayKeyClient;
import com.credithc.udf.kms.KmsClients;
import com.credithc.udf.util.Base64s;
import org.apache.flink.table.annotation.DataTypeHint;
import org.apache.flink.table.annotation.FunctionHint;
import org.apache.flink.table.functions.ScalarFunction;

/**
 * kms_get_key(encv_id) -> base64(DEK) via KMS gateway.
 *
 * <p>SQL Client ScalarFunction twin of {@code com.credithc.udf.cdc.KmsGetKeyUdf}.
 * Uses {@link KmsClients} so this path shares the same DEK cache as the cdc UDFs.
 *
 * <pre>
 * export KMS_GATEWAY_URL=http://kms-gw.internal:8080
 * </pre>
 */
@FunctionHint(
        input = {@DataTypeHint("STRING")},
        output = @DataTypeHint("STRING")
)
public class KmsGetKeyUDF extends ScalarFunction {

    private static final long serialVersionUID = 1L;

    private transient GatewayKeyClient client;

    public String eval(String encvId) {
        if (encvId == null || encvId.trim().isEmpty()) {
            return null;
        }
        if (client == null) {
            synchronized (this) {
                if (client == null) {
                    client = KmsClients.get(null, null, 0L);
                }
            }
        }
        byte[] dek = client.getDek(encvId.trim());
        return Base64s.encode(dek);
    }
}
