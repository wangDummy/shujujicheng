package com.credithc.udf.api;

/**
 * 解密 API 抽象。
 *
 * <ul>
 *   <li>{@link #resolveKey(String)}：按字段中的 key 拉取密钥材料（KMS 风格），本地解密。</li>
 *   <li>{@link #decryptRemote(String, String)}：整段密文交给解密接口。</li>
 * </ul>
 */
public interface DecryptApiClient extends AutoCloseable {

    /**
     * 用字段中的 key 解析密钥材料。UDF 缓存的就是这个结果。
     */
    KeyMaterial resolveKey(String key) throws DecryptApiException;

    /**
     * 远程整段解密（remote_decrypt 模式）。
     */
    String decryptRemote(String ciphertext, String key) throws DecryptApiException;

    @Override
    void close();
}
