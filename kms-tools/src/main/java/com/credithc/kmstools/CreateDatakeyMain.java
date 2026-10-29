package com.credithc.kmstools;

import com.huaweicloud.sdk.core.auth.BasicCredentials;
import com.huaweicloud.sdk.core.auth.ICredential;
import com.huaweicloud.sdk.core.exception.ServiceResponseException;
import com.huaweicloud.sdk.kms.v2.KmsClient;
import com.huaweicloud.sdk.kms.v2.model.CreateDatakeyRequest;
import com.huaweicloud.sdk.kms.v2.model.CreateDatakeyRequestBody;
import com.huaweicloud.sdk.kms.v2.model.CreateDatakeyResponse;
import com.huaweicloud.sdk.kms.v2.region.KmsRegion;

/**
 * CreateDatakey (AK/SK supplied through environment variables).
 */
public final class CreateDatakeyMain {

    // Configure credentials through HUAWEICLOUD_SDK_AK and HUAWEICLOUD_SDK_SK.
    private static final String PROJECT_ID = "f3f7e454057d422cae7c80b321b66cd5";
    private static final String KEY_ID = "5c9c1f46-86d5-4fcd-aede-7174987095ac";
    private static final String REGION = "cn-north-4";
    private static final String DATAKEY_LENGTH = "256"; // bit -> 32-byte DEK for AES-256
    /** KMS AAD for DEK wrap (DecryptDatakey must match). Empty = no AAD. */
    private static final String AAD = "credithc";
    public static void main(String[] args) {
        String ak = requiredEnv("HUAWEICLOUD_SDK_AK");
        String sk = requiredEnv("HUAWEICLOUD_SDK_SK");
        if (ak == null || sk == null) {
            System.err.println("请通过 HUAWEICLOUD_SDK_AK 和 HUAWEICLOUD_SDK_SK 环境变量配置凭据");
            System.exit(2);
        }

        System.out.println("region     = " + REGION);
        System.out.println("project_id = " + PROJECT_ID);
        System.out.println("key_id     = " + KEY_ID);
        System.out.println("datakey_length = " + DATAKEY_LENGTH);

        ICredential auth = new BasicCredentials()
                .withProjectId(PROJECT_ID)
                .withAk(ak)
                .withSk(sk);

        KmsClient client = KmsClient.newBuilder()
                .withCredential(auth)
                .withRegion(KmsRegion.valueOf(REGION))
                .build();

        CreateDatakeyRequestBody body = new CreateDatakeyRequestBody()
                .withKeyId(KEY_ID)
                .withDatakeyLength(DATAKEY_LENGTH)
                .withAdditionalAuthenticatedData(AAD);

        try {
            CreateDatakeyResponse resp = client.createDatakey(new CreateDatakeyRequest().withBody(body));
            System.out.println();
            System.out.println("==== SUCCESS ====");
            System.out.println("key_id      = " + resp.getKeyId());
            System.out.println("plain_text  = " + resp.getPlainText());
            System.out.println("cipher_text = " + resp.getCipherText());
            System.out.println();
            System.out.println("保存 cipher_text -> encv-mapping salt1.data_key_ciphertext");
            System.out.println("datakey_cipher_length = " + DATAKEY_LENGTH);
            System.out.println("plain_text 仅用于加密盐，用完勿落盘");
        } catch (ServiceResponseException e) {
            System.out.println("HTTP " + e.getHttpStatusCode());
            System.out.println("requestId=" + e.getRequestId());
            System.out.println("errorCode=" + e.getErrorCode());
            System.out.println("errorMsg=" + e.getErrorMsg());
            System.exit(1);
        } catch (Exception e) {
            System.out.println("FAILED: " + e);
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }
}
