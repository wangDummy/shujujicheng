package com.credithc.kmsgw.kms;

/**
 * Create salt1 mapping entry (EncryptDatakey chosen plaintext).
 *
 * <pre>
 * export HW_ACCESS_KEY=...
 * export HW_SECRET_KEY=...
 * echo 'YOUR_SALT_STRING' | java -cp kms-gateway-1.0.0.jar \
 *   com.credithc.kmsgw.kms.SaltTool cn-north-4 PROJECT_ID CMK_KEY_ID salt1
 * </pre>
 *
 * Prints properties lines for encv-mapping.properties. Never logs the salt.
 */
public final class SaltTool {

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("usage: SaltTool <region> <project_id> <key_id> [encvid]");
            System.err.println("       salt text is read from stdin or env SALT_PLAIN (never argv)");
            System.exit(2);
        }
        String region = args[0];
        String projectId = args[1];
        String keyId = args[2];
        String encvid = args.length > 3 && !args[3].trim().isEmpty() ? args[3].trim() : "salt1";

        String salt = System.getenv("SALT_PLAIN");
        if (salt == null || salt.isEmpty()) {
            System.err.println("reading salt from stdin...");
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(System.in, java.nio.charset.StandardCharsets.UTF_8));
            salt = br.readLine();
        }
        if (salt == null || salt.isEmpty()) {
            System.err.println("empty salt");
            System.exit(2);
        }
        byte[] saltUtf8 = salt.getBytes(java.nio.charset.StandardCharsets.UTF_8);

        HuaweiKmsClient client = HuaweiKmsClient.fromEnv();
        String cipher = client.encryptDataKey(keyId, projectId, region, saltUtf8);

        System.out.println("# paste into encv-mapping.properties");
        System.out.println(encvid + ".region=" + region);
        System.out.println(encvid + ".project_id=" + projectId);
        System.out.println(encvid + ".key_id=" + keyId);
        System.out.println(encvid + ".cipher_transformation=AES/GCM/NoPadding");
        System.out.println(encvid + ".data_key_ciphertext=" + cipher);
        System.out.println(encvid + ".datakey_cipher_length=" + (saltUtf8.length * 8));
    }
}
