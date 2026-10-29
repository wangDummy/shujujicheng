package com.credithc.udf;

import com.credithc.udf.api.DecryptApiClient;
import com.credithc.udf.api.DecryptApiException;
import com.credithc.udf.api.HttpDecryptApiClient;
import com.credithc.udf.api.KeyMaterial;
import com.credithc.udf.cache.KeyCache;
import com.credithc.udf.cache.KeyCache.KeyLoadingException;
import com.credithc.udf.config.ErrorPolicy;
import com.credithc.udf.config.UdfOptions;
import com.credithc.udf.crypto.CiphertextEnvelope;
import com.credithc.udf.crypto.LocalDecryptor;
import com.credithc.udf.util.Base64s;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.table.annotation.DataTypeHint;
import org.apache.flink.table.annotation.FunctionHint;
import org.apache.flink.table.functions.FunctionContext;
import org.apache.flink.table.functions.ScalarFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Decrypt scalar UDF（可配置密文信封 + 多 KMS）。
 *
 * <p>密文格式（业务 encv1，默认可配）：
 * <pre>
 *   keyId $ Base64URL(iv) $ Base64URL(cipher)
 *   例：encv1$AAAAAAAAAAAAAAAA$c29tZS1jaXBoZXI=
 * </pre>
 *
 * <p>用法：
 * <pre>
 *   SELECT DECRYPT_UDF(cipher_col)                         -- 信封内嵌 keyId
 *   SELECT DECRYPT_UDF(cipher_col, key_col)                -- 显式 key 覆盖/回退
 *   SELECT DECRYPT_UDF(cipher_col, key_col, 'AES/CBC/PKCS5Padding')
 * </pre>
 *
 * <p>可配置项：分隔符、段数、各段下标、IV 编码/补齐、算法、KMS URL map。
 */
@FunctionHint(
        input = {@DataTypeHint("STRING")},
        output = @DataTypeHint("STRING")
)
@FunctionHint(
        input = {@DataTypeHint("STRING"), @DataTypeHint("STRING")},
        output = @DataTypeHint("STRING")
)
@FunctionHint(
        input = {@DataTypeHint("STRING"), @DataTypeHint("STRING"), @DataTypeHint("STRING")},
        output = @DataTypeHint("STRING")
)
public class DecryptUDF extends ScalarFunction {

    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(DecryptUDF.class);

    /** Share cache + HTTP clients across subtasks in the same TaskManager. */
    private static final ConcurrentHashMap<String, SharedRuntime> SHARED =
            new ConcurrentHashMap<String, SharedRuntime>();

    private transient SharedRuntime runtime;
    private transient Object okCounter;
    private transient Object errCounter;
    private transient Object nullCounter;
    private transient ErrorPolicy errorPolicy;

    private static void inc(Object counter) {
        if (counter instanceof AtomicLong) {
            ((AtomicLong) counter).incrementAndGet();
        } else if (counter instanceof org.apache.flink.metrics.Counter) {
            ((org.apache.flink.metrics.Counter) counter).inc();
        }
    }

    /** decrypt(cipher) — 信封内嵌 keyId */
    public String eval(String ciphertext) {
        return evalInternal(ciphertext, null, null);
    }

    /** decrypt(cipher, key) */
    public String eval(String ciphertext, String key) {
        return evalInternal(ciphertext, key, null);
    }

    /** decrypt(cipher, key, algorithm) */
    public String eval(String ciphertext, String key, String algorithm) {
        return evalInternal(ciphertext, key, algorithm);
    }

    private String evalInternal(String ciphertext, String key, String algorithm) {
        if (runtime == null) {
            openInternal(UdfOptions.load(), null);
        }
        if (ciphertext == null || ciphertext.isEmpty()) {
            if (nullCounter != null) {
                inc(nullCounter);
            }
            return null;
        }

        try {
            CiphertextEnvelope envelope = CiphertextEnvelope.parse(ciphertext, runtime.envelopeSpec);
            // key 优先级：入参 key 列 > 信封 keyId
            String keyId = (key != null && !key.trim().isEmpty()) ? key.trim() : envelope.keyId();
            if (keyId == null || keyId.trim().isEmpty()) {
                return handleFailure(ciphertext, new IllegalArgumentException("decrypt key is empty"), true);
            }

            String plain;
            if (runtime.options.isRemoteDecryptMode()) {
                plain = remoteDecrypt(envelope, keyId);
            } else {
                plain = localDecryptWithCachedKey(envelope, keyId, algorithm);
            }
            if (okCounter != null) {
                inc(okCounter);
            }
            return plain;
        } catch (Exception e) {
            return handleFailure(ciphertext, e, false);
        }
    }

    private String localDecryptWithCachedKey(CiphertextEnvelope envelope, String keyId, String algorithm)
            throws Exception {
        final LocalDecryptor decryptor = pickDecryptor(algorithm, envelope.algorithm());
        KeyMaterial material = runtime.cache.getOrResolve(keyId, keyLoader(keyId));
        if (material.hasSecretKey()) {
            // cipher 段可能仍是 base64(iv||ct) 旧布局，也可能仅 cipher；由 iv.mode 决定
            String cipherPart = envelope.cipherText();
            return decryptor.decrypt(cipherPart, material.secretKey(), envelope.iv());
        }
        if (material.plaintext() != null) {
            return material.plaintext();
        }
        throw new IllegalStateException("resolved key material has neither secretKey nor plaintext");
    }

    private String remoteDecrypt(CiphertextEnvelope envelope, String keyId) throws Exception {
        // remote_decrypt: API returns plaintext. Do NOT cache plaintext results —
        // unbounded result cache keeps secrets on heap and grows without limit.
        // Only the DEK/key material is cached (KeyCache with TTL + maxKeys).
        String raw = envelope.raw();
        return clientFor(keyId).decryptRemote(raw, keyId);
    }

    private java.util.function.Function<String, KeyMaterial> keyLoader(final String keyId) {
        return new java.util.function.Function<String, KeyMaterial>() {
            @Override
            public KeyMaterial apply(String key) {
                try {
                    return clientFor(key).resolveKey(key);
                } catch (DecryptApiException e) {
                    throw new KeyLoadingException(
                            "resolveKey failed: " + e.getMessage(), e.isRetryable(), e);
                }
            }
        };
    }

    private DecryptApiClient clientFor(String keyId) {
        try {
            String url = runtime.options.apiUrlForKey(keyId);
            if (url == null || url.isEmpty()) {
                url = runtime.options.apiUrl();
            }
            if (url == null || url.isEmpty()) {
                throw new DecryptApiException("decrypt.api.url is not configured", false);
            }
            return runtime.client(url);
        } catch (DecryptApiException e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    private LocalDecryptor pickDecryptor(String algorithm, String envelopeAlgo) {
        String alg = algorithm;
        if (alg == null || alg.trim().isEmpty()) {
            alg = envelopeAlgo;
        }
        if (alg == null || alg.trim().isEmpty()) {
            return runtime.defaultDecryptor;
        }
        return runtime.decryptorCache.computeIfAbsent(alg.trim(), a -> new LocalDecryptor(
                a,
                runtime.options.getInt("decrypt.cipher.iv.bytes", 12),
                runtime.options.getInt("decrypt.cipher.aes.key.bits", 256),
                runtime.options.get("decrypt.cipher.input.encoding", "base64url"),
                runtime.options.get("decrypt.cipher.output.charset", "UTF-8"),
                runtime.options.cipherIvMode(),
                runtime.options.cipherIvPad()
        ));
    }

    private String handleFailure(String ciphertext, Exception e, boolean emptyInput) {
        if (errCounter != null) {
            inc(errCounter);
        }
        ErrorPolicy policy = errorPolicy != null ? errorPolicy : ErrorPolicy.FAIL;
        if (emptyInput && policy != ErrorPolicy.FAIL) {
            return policy == ErrorPolicy.NULL ? null : ciphertext;
        }
        if (LOG.isWarnEnabled()) {
            LOG.warn("decrypt failed, policy={}, err={}", policy, e.toString());
        }
        switch (policy) {
            case NULL:
                return null;
            case RETURN_CIPHER:
                return ciphertext;
            case FAIL:
            default:
                if (e instanceof RuntimeException) {
                    throw (RuntimeException) e;
                }
                throw new RuntimeException("decrypt failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void open(FunctionContext context) throws Exception {
        super.open(context);
        openInternal(UdfOptions.load(), context);
    }

    private synchronized void openInternal(UdfOptions options, FunctionContext context) {
        if (runtime != null) {
            this.errorPolicy = runtime.options.errorPolicy();
            return;
        }
        String cacheKey = options.apiUrl() + "|" + options.mode()
                + "|" + options.envelopeSeparator()
                + "|" + options.envelopePartCount()
                + "|" + options.cipherIvMode();
        SharedRuntime shared = SHARED.get(cacheKey);
        if (shared == null) {
            shared = new SharedRuntime(options);
            SharedRuntime prev = SHARED.putIfAbsent(cacheKey, shared);
            if (prev != null) {
                shared = prev;
            }
        }
        this.runtime = shared;
        this.errorPolicy = options.errorPolicy();

        if (LOG.isInfoEnabled()) {
            LOG.info("DecryptUDF opened. mode={}, apiUrl={}, envelope={}, sep={}, parts={}, "
                            + "algo={}, ivMode={}, ivPad={}, errorPolicy={}",
                    options.mode(),
                    options.apiUrl(),
                    options.envelopeEnabled(),
                    options.envelopeSeparator(),
                    options.envelopePartCount(),
                    options.get("decrypt.cipher.algorithm", "AES/CBC/PKCS5Padding"),
                    options.cipherIvMode(),
                    options.cipherIvPad(),
                    errorPolicy);
        }
    }

    @Override
    public void close() throws Exception {
        super.close();
        this.runtime = null;
    }

    /** For tests / graceful shutdown. */
    public static void shutdownAll() {
        for (SharedRuntime rt : SHARED.values()) {
            rt.closeAll();
        }
        SHARED.clear();
    }

    public Map<String, Object> cacheMetrics() {
        return runtime == null ? java.util.Collections.<String, Object>emptyMap()
                : runtime.cache.metricsSnapshot();
    }

    private static final class SharedRuntime {
        final UdfOptions options;
        final CiphertextEnvelope.Spec envelopeSpec;
        final KeyCache cache;
        final LocalDecryptor defaultDecryptor;
        final ConcurrentHashMap<String, LocalDecryptor> decryptorCache =
                new ConcurrentHashMap<String, LocalDecryptor>();
        /** url -> client，支持多 KMS */
        final ConcurrentHashMap<String, DecryptApiClient> clients =
                new ConcurrentHashMap<String, DecryptApiClient>();

        SharedRuntime(UdfOptions options) {
            this.options = options;
            this.envelopeSpec = new CiphertextEnvelope.Spec(
                    options.envelopeEnabled(),
                    options.envelopeSeparator(),
                    options.envelopePartCount(),
                    options.envelopeKeyIndex(),
                    options.envelopeIvIndex(),
                    options.envelopeCipherIndex(),
                    options.envelopeAlgorithmIndex(),
                    options.envelopeIvEncoding(),
                    options.envelopeCipherEncoding(),
                    options.envelopeStrict()
            );
            this.cache = new KeyCache(
                    options.keyTtlMillis(),
                    options.idleEvictMillis(),
                    options.negativeTtlMillis(),
                    options.maxCacheKeys(),
                    options.refreshRatio(),
                    options.readTimeoutMs() + options.connectTimeoutMs() + 1000L
            );
            this.defaultDecryptor = new LocalDecryptor(
                    options.get("decrypt.cipher.algorithm", "AES/CBC/PKCS5Padding"),
                    options.getInt("decrypt.cipher.iv.bytes", 12),
                    options.getInt("decrypt.cipher.aes.key.bits", 256),
                    options.get("decrypt.cipher.input.encoding", "base64url"),
                    options.get("decrypt.cipher.output.charset", "UTF-8"),
                    options.cipherIvMode(),
                    options.cipherIvPad()
            );
        }

        DecryptApiClient client(String url) {
            DecryptApiClient c = clients.get(url);
            if (c != null) {
                return c;
            }
            c = new HttpDecryptApiClient(options, url);
            DecryptApiClient prev = clients.putIfAbsent(url, c);
            return prev != null ? prev : c;
        }

        void closeAll() {
            for (DecryptApiClient c : clients.values()) {
                try {
                    c.close();
                } catch (Exception ignore) {
                    // ignore
                }
            }
            clients.clear();
        }
    }

    public static byte[] decodeBase64(String s) {
        return Base64s.decode(s);
    }

    public static String utf8(byte[] b) {
        return b == null ? null : new String(b, StandardCharsets.UTF_8);
    }

    /** Compatible open path used by some runtimes. */
    public void open(Configuration parameters) throws Exception {
        openInternal(UdfOptions.load(), null);
    }
}
