package com.credithc.kmstools;

import com.huaweicloud.sdk.core.auth.BasicCredentials;
import com.huaweicloud.sdk.core.http.HttpConfig;
import com.huaweicloud.sdk.kms.v2.KmsClient;
import com.huaweicloud.sdk.kms.v2.model.DecryptDatakeyRequest;
import com.huaweicloud.sdk.kms.v2.model.DecryptDatakeyRequestBody;
import com.huaweicloud.sdk.kms.v2.region.KmsRegion;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

/** 本地直接运行 main：解开信封，使用 version + NUL + kmsKeyId + NUL + context 解密。 */
public final class PhoneDecryptSample {

    // 以下为空的配置仅在本地填写，不要提交真实配置、凭据、密钥或业务样本。
    // 示例版本名；测试其他版本时，与数据串第一段及加密端配置保持一致。
    private static final String VERSION = "encv1";
    // KMS 所在区域；下方仅为区域格式示例，按实际环境修改。
    private static final String REGION = "cn-north-4";
    // KMS 区域项目 ID；离线模式不需要填写。
    private static final String PROJECT_ID = "";
    // KMS 主密钥 UUID，用于解信封和业务 AAD 第二段；离线模式也必须填写。
    private static final String KMS_KEY_ID = "";
    // 加密此条业务数据时配套的 DEK 信封（HEX）；不是业务密文或明文 DEK。
    private static final String DATA_KEY_CIPHERTEXT = "";
    // KMS 解信封用的 AAD，与下面业务 AES-GCM 的三段 AAD 是两回事。
    // 创建信封时没有设置 additional_authenticated_data 则留空，否则必须填相同值。
    private static final String KMS_WRAP_AAD = "";
    // 业务 AAD 第三段，逐字匹配加密端使用的 context。
    private static final String CONTEXT = "";
    // 待解密数据：version$iv_base64url$body_base64url，body 包含末尾 16 字节 tag。
    // 可用于手机号、身份证号等 UTF-8 文本；变量名沿用原示例。
    private static final String PHONE_CIPHER = "";

    // 可选：填入 32 字节明文 DEK 的 Base64 后跳过 KMS，完全离线解密。
    // KMS 返回的 data_key 是 HEX，不能直接填在这里；测试完请清空。
    private static final String DEK_BASE64 = "";

    private PhoneDecryptSample() {
    }

    public static void main(String[] args) throws Exception {
        requireConfigured("KMS_KEY_ID", KMS_KEY_ID);
        requireConfigured("CONTEXT", CONTEXT);
        requireConfigured("PHONE_CIPHER", PHONE_CIPHER);
        if (DEK_BASE64.isEmpty()) {
            requireConfigured("REGION", REGION);
            requireConfigured("PROJECT_ID", PROJECT_ID);
            requireConfigured("DATA_KEY_CIPHERTEXT", DATA_KEY_CIPHERTEXT);
        }
        byte[] dek = DEK_BASE64.isEmpty()
                ? decryptDataKey() : Base64.getDecoder().decode(DEK_BASE64);
        try {
            System.out.println("DEK ready: " + dek.length + " bytes ("
                    + (DEK_BASE64.isEmpty() ? "KMS 解信封成功" : "本地 Base64") + ")");
            System.out.println("业务 AAD: version=" + VERSION
                    + ", kmsKeyId=" + KMS_KEY_ID + ", context=" + CONTEXT);
            String plaintext = decrypt(dek, PHONE_CIPHER, KMS_KEY_ID, CONTEXT);
            System.out.println("==== DECRYPT SUCCESS ====");
            System.out.println("plaintext = " + plaintext);
        } catch (AEADBadTagException e) {
            throw new IllegalStateException(
                    "AES-GCM 验签失败：请核对配套信封/DEK、密文、version、KMS key ID 和 context。"
                            + "AAD 第二段使用 KMS key ID，不使用明文 DEK 字符串。", e);
        } finally {
            Arrays.fill(dek, (byte) 0);
        }
    }

    private static byte[] decryptDataKey() {
        BasicCredentials auth = new BasicCredentials()
                .withProjectId(PROJECT_ID)
                .withAk(requiredEnv("HUAWEICLOUD_SDK_AK"))
                .withSk(requiredEnv("HUAWEICLOUD_SDK_SK"));
        KmsClient client = KmsClient.newBuilder()
                .withCredential(auth)
                .withRegion(KmsRegion.valueOf(REGION))
                .withHttpConfig(new HttpConfig().withConnectionTimeout(5000)
                        .withReadTimeout(10000).withTimeout(15000))
                .build();
        DecryptDatakeyRequestBody body = new DecryptDatakeyRequestBody()
                .withKeyId(KMS_KEY_ID)
                .withCipherText(DATA_KEY_CIPHERTEXT)
                .withDatakeyCipherLength("256");
        if (!KMS_WRAP_AAD.isEmpty()) {
            body.withAdditionalAuthenticatedData(KMS_WRAP_AAD);
        }
        String keyText = client.decryptDatakey(new DecryptDatakeyRequest().withBody(body)).getDataKey();
        if (keyText == null || keyText.trim().isEmpty()) {
            throw new IllegalStateException("KMS returned empty data_key");
        }
        return hexDecode(keyText);
    }

    static String decrypt(byte[] dek, String phoneCipher, String kmsKeyId, String context) throws Exception {
        if (dek == null || dek.length != 32) {
            throw new IllegalArgumentException("DEK must be 32 bytes (AES-256)");
        }
        if (kmsKeyId == null || kmsKeyId.isEmpty() || context == null || context.isEmpty()) {
            throw new IllegalArgumentException("kmsKeyId and context are required for AAD");
        }
        String[] p = phoneCipher == null ? new String[0] : phoneCipher.split("\\$", -1);
        if (p.length != 3 || !VERSION.equals(p[0]) || p[1].isEmpty() || p[2].isEmpty()) {
            throw new IllegalArgumentException("Cipher format must be " + VERSION + "$iv_base64url$body_base64url");
        }
        byte[] iv = Base64.getUrlDecoder().decode(p[1]); // 支持省略 padding
        byte[] body = Base64.getUrlDecoder().decode(p[2]);
        if (iv.length != 12) {
            throw new IllegalArgumentException("IV length must be 12");
        }
        if (body.length < 16) {
            throw new IllegalArgumentException("Cipher body must include the 16-byte GCM tag");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(dek, "AES"), new GCMParameterSpec(128, iv));
        cipher.updateAAD(aad(p[0], kmsKeyId, context));
        return new String(cipher.doFinal(body), StandardCharsets.UTF_8);
    }

    static byte[] aad(String version, String kmsKeyId, String context) {
        return (version + "\0" + kmsKeyId + "\0" + context).getBytes(StandardCharsets.UTF_8);
    }

    private static void requireConfigured(String name, String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("请先在本地填写 " + name + "，勿提交真实测试配置");
        }
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("请设置环境变量 " + name
                    + "，或填写 DEK_BASE64 以离线运行");
        }
        return value.trim();
    }

    private static byte[] hexDecode(String hex) {
        if (hex == null || hex.trim().length() != 64) {
            throw new IllegalStateException("KMS data_key must be 64 HEX characters (32 bytes)");
        }
        String value = hex.trim();
        byte[] out = new byte[32];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(value.charAt(i * 2), 16);
            int lo = Character.digit(value.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new IllegalStateException("KMS data_key contains invalid HEX");
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
