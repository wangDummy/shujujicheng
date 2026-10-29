package com.credithc.kmsgw.kms;

import com.huaweicloud.sdk.core.auth.BasicCredentials;
import com.huaweicloud.sdk.core.auth.ICredential;
import com.huaweicloud.sdk.core.exception.ConnectionException;
import com.huaweicloud.sdk.core.exception.RequestTimeoutException;
import com.huaweicloud.sdk.core.exception.ServiceResponseException;
import com.huaweicloud.sdk.kms.v2.KmsClient;
import com.huaweicloud.sdk.kms.v2.model.DecryptDatakeyRequest;
import com.huaweicloud.sdk.kms.v2.model.DecryptDatakeyRequestBody;
import com.huaweicloud.sdk.kms.v2.model.DecryptDatakeyResponse;
import com.huaweicloud.sdk.kms.v2.region.KmsRegion;

import java.io.Serializable;

/**
 * Huawei KMS DecryptDatakey (official SDK).
 */
public final class HuaweiKmsClient implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String ak;
    private final String sk;

    public HuaweiKmsClient(String ak, String sk) {
        if (ak == null || ak.isEmpty() || sk == null || sk.isEmpty()) {
            throw new IllegalArgumentException("Huawei AK/SK required (HW_ACCESS_KEY/HW_SECRET_KEY)");
        }
        this.ak = ak.trim();
        this.sk = sk.trim();
    }

    public static HuaweiKmsClient fromEnv() {
        String ak = firstNonEmpty(System.getenv("HW_ACCESS_KEY"), System.getenv("HUAWEICLOUD_ACCESS_KEY"),
                System.getenv("CLOUD_SDK_AK"), System.getenv("HW_AK"));
        String sk = firstNonEmpty(System.getenv("HW_SECRET_KEY"), System.getenv("HUAWEICLOUD_SECRET_KEY"),
                System.getenv("CLOUD_SDK_SK"), System.getenv("HW_SK"));
        return new HuaweiKmsClient(ak, sk);
    }

    private static String firstNonEmpty(String... vs) {
        for (String v : vs) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return null;
    }

    public byte[] decryptDataKey(EncvConfig cfg) {
        try {
            ICredential auth = new BasicCredentials()
                    .withProjectId(cfg.projectId)
                    .withAk(ak)
                    .withSk(sk);
            KmsClient client = KmsClient.newBuilder()
                    .withCredential(auth)
                    .withRegion(KmsRegion.valueOf(cfg.region))
                    .withHttpConfig(defaultHttpConfig())
                    .build();
            DecryptDatakeyRequestBody body = new DecryptDatakeyRequestBody()
                    .withKeyId(cfg.keyId)
                    .withCipherText(cfg.dataKeyCiphertext)
                    .withDatakeyCipherLength(cfg.datakeyCipherLength);
            if (cfg.additionalAuthenticatedData != null && !cfg.additionalAuthenticatedData.isEmpty()) {
                body.withAdditionalAuthenticatedData(cfg.additionalAuthenticatedData);
            }
            DecryptDatakeyResponse response = client.decryptDatakey(new DecryptDatakeyRequest().withBody(body));
            String dataKeyHex = response.getDataKey();
            if (dataKeyHex == null || dataKeyHex.isEmpty()) {
                throw new IllegalStateException("decrypt-datakey returned empty data_key");
            }
            return hexDecode(dataKeyHex.trim());
        } catch (ServiceResponseException e) {
            throw new RuntimeException("decrypt-datakey service error encv=" + cfg.id
                    + ", http=" + e.getHttpStatusCode()
                    + ", requestId=" + e.getRequestId()
                    + ", errorCode=" + e.getErrorCode()
                    + ", msg=" + e.getErrorMsg(), e);
        } catch (ConnectionException e) {
            throw new RuntimeException("decrypt-datakey connection failed: " + e.getMessage(), e);
        } catch (RequestTimeoutException e) {
            throw new RuntimeException("decrypt-datakey timeout: " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("decrypt-datakey failed for " + cfg.id + ": " + e.getMessage(), e);
        }
    }

    /**
     * Encrypt chosen plaintext (e.g. salt UTF-8 bytes) as a datakey capsule.
     * Use the result as data_key_ciphertext for DecryptDatakey later.
     */
    public String encryptDataKey(String keyId, String projectId, String region, byte[] plain) {
        return encryptDataKey(keyId, projectId, region, plain, null);
    }

    public String encryptDataKey(String keyId, String projectId, String region, byte[] plain, String aad) {
        try {
            ICredential auth = new BasicCredentials()
                    .withProjectId(projectId)
                    .withAk(ak)
                    .withSk(sk);
            KmsClient client = KmsClient.newBuilder()
                    .withCredential(auth)
                    .withRegion(KmsRegion.valueOf(region))
                    .withHttpConfig(defaultHttpConfig())
                    .build();
            String plainHex = hexEncode(plain);
            com.huaweicloud.sdk.kms.v2.model.EncryptDatakeyRequestBody body =
                    new com.huaweicloud.sdk.kms.v2.model.EncryptDatakeyRequestBody()
                            .withKeyId(keyId)
                            .withPlainText(plainHex)
                            // same unit as decrypt datakey_cipher_length (256 for 32-byte DEK)
                            .withDatakeyPlainLength(String.valueOf(plain.length * 8));
            if (aad != null && !aad.isEmpty()) {
                body.withAdditionalAuthenticatedData(aad);
            }
            com.huaweicloud.sdk.kms.v2.model.EncryptDatakeyResponse resp =
                    client.encryptDatakey(new com.huaweicloud.sdk.kms.v2.model.EncryptDatakeyRequest()
                            .withBody(body));
            String ct = resp.getCipherText();
            if (ct == null || ct.isEmpty()) {
                throw new IllegalStateException("encryptDatakey returned empty cipher_text");
            }
            return ct.trim();
        } catch (ServiceResponseException e) {
            throw new RuntimeException("encryptDatakey error http=" + e.getHttpStatusCode()
                    + ", requestId=" + e.getRequestId()
                    + ", code=" + e.getErrorCode() + ", msg=" + e.getErrorMsg(), e);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("encryptDatakey failed: " + e.getMessage(), e);
        }
    }

    private static com.huaweicloud.sdk.core.http.HttpConfig defaultHttpConfig() {
        return new com.huaweicloud.sdk.core.http.HttpConfig()
                .withConnectionTimeout(5000)
                .withReadTimeout(10000)
                .withTimeout(15000);
    }

    public static byte[] hexDecode(String s) {
        String cleaned = s.trim();
        if (cleaned.startsWith("0x") || cleaned.startsWith("0X")) {
            cleaned = cleaned.substring(2);
        }
        int len = cleaned.length();
        if (len % 2 != 0) {
            throw new IllegalArgumentException("hex length must be even");
        }
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            int hi = Character.digit(cleaned.charAt(i), 16);
            int lo = Character.digit(cleaned.charAt(i + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new IllegalArgumentException("invalid hex char at " + i);
            }
            out[i / 2] = (byte) ((hi << 4) + lo);
        }
        return out;
    }

    public static String hexEncode(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return "";
        }
        char[] hex = "0123456789abcdef".toCharArray();
        char[] out = new char[raw.length * 2];
        for (int i = 0; i < raw.length; i++) {
            int v = raw[i] & 0xFF;
            out[i * 2] = hex[v >>> 4];
            out[i * 2 + 1] = hex[v & 0x0F];
        }
        return new String(out);
    }
}
