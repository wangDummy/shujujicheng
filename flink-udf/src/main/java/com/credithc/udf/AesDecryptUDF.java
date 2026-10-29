package com.credithc.udf;

import com.credithc.udf.config.ErrorPolicy;
import com.credithc.udf.config.UdfOptions;
import com.credithc.udf.crypto.LocalDecryptor;
import com.credithc.udf.util.Base64s;
import org.apache.flink.table.annotation.DataTypeHint;
import org.apache.flink.table.annotation.FunctionHint;
import org.apache.flink.table.functions.ScalarFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 本地 AES 解密 UDF（补齐 Flink 无内置 AES 的缺口），与 KMS 无关。
 *
 * <pre>
 *   aes_decrypt_local(cipher, key, iv)                 -- 默认 AES/CBC/PKCS5Padding
 *   aes_decrypt_local(cipher, key, iv, algorithm)      -- 如 AES/GCM/NoPadding
 *   aes_decrypt_local(cipher, key)                     -- IV 内嵌前缀：base64(iv||cipher)
 * </pre>
 *
 * <p>参数约定（均为 base64 / base64url 字符串，自动兼容）：
 * <ul>
 *   <li>{@code cipher}：密文（不含 keyId，可不含 IV）</li>
 *   <li>{@code key}：AES 密钥（16/24/32 字节），可来自 {@link KmsGetKeyUDF}</li>
 *   <li>{@code iv}：IV，可为 null；CBC 12 字节 IV 按配置补齐到 16</li>
 * </ul>
 *
 * <p>信封拆分请用 SQL：{@code SPLIT_INDEX(col, '$', 0/1/2)} 等。
 */
@FunctionHint(
        input = {@DataTypeHint("STRING"), @DataTypeHint("STRING")},
        output = @DataTypeHint("STRING")
)
@FunctionHint(
        input = {@DataTypeHint("STRING"), @DataTypeHint("STRING"), @DataTypeHint("STRING")},
        output = @DataTypeHint("STRING")
)
@FunctionHint(
        input = {@DataTypeHint("STRING"), @DataTypeHint("STRING"),
                @DataTypeHint("STRING"), @DataTypeHint("STRING")},
        output = @DataTypeHint("STRING")
)
public class AesDecryptUDF extends ScalarFunction {

    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(AesDecryptUDF.class);

    private transient LocalDecryptor defaultDecryptor;
    private transient ErrorPolicy errorPolicy;

    /** aes_decrypt_local(cipher, key) */
    public String eval(String cipher, String key) {
        return eval(cipher, key, null, null);
    }

    /** aes_decrypt_local(cipher, key, iv) */
    public String eval(String cipher, String key, String iv) {
        return eval(cipher, key, iv, null);
    }

    /** aes_decrypt_local(cipher, key, iv, algorithm) */
    public String eval(String cipher, String key, String iv, String algorithm) {
        try {
            if (cipher == null || cipher.isEmpty()) {
                return null;
            }
            if (key == null || key.trim().isEmpty()) {
                throw new IllegalArgumentException("aes key is empty");
            }
            if (errorPolicy == null) {
                open();
            }
            byte[] keyBytes = Base64s.decode(key.trim());
            byte[] ivBytes = (iv == null || iv.trim().isEmpty()) ? null : Base64s.decode(iv.trim());
            String ivMode = (ivBytes == null)
                    ? LocalDecryptor.IV_MODE_PREFIX
                    : LocalDecryptor.IV_MODE_EXPLICIT;
            LocalDecryptor d = build(algorithm, ivMode);
            return d.decrypt(cipher.trim(), keyBytes, ivBytes);
        } catch (Exception e) {
            return handleFailure(cipher, e);
        }
    }

    private void open() {
        UdfOptions options = UdfOptions.load();
        this.errorPolicy = options.errorPolicy();
        this.defaultDecryptor = build(null, options.cipherIvMode());
        if (LOG.isInfoEnabled()) {
            LOG.info("AesDecryptUDF ready. {}", defaultDecryptor);
        }
    }

    private LocalDecryptor build(String algorithm, String ivMode) {
        UdfOptions options = UdfOptions.load();
        return new LocalDecryptor(
                algorithm == null ? options.get("decrypt.cipher.algorithm", "AES/CBC/PKCS5Padding") : algorithm,
                options.getInt("decrypt.cipher.iv.bytes", 12),
                options.getInt("decrypt.cipher.aes.key.bits", 256),
                "base64url",
                options.get("decrypt.cipher.output.charset", "UTF-8"),
                ivMode,
                options.cipherIvPad()
        );
    }

    private String handleFailure(String cipher, Exception e) {
        ErrorPolicy policy = errorPolicy != null ? errorPolicy : ErrorPolicy.FAIL;
        LOG.warn("aes_decrypt_local failed, policy={}, err={}", policy, e.toString());
        switch (policy) {
            case NULL:
                return null;
            case RETURN_CIPHER:
                return cipher;
            case FAIL:
            default:
                if (e instanceof RuntimeException) {
                    throw (RuntimeException) e;
                }
                throw new RuntimeException("aes decrypt failed: " + e.getMessage(), e);
        }
    }
}
