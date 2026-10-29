/**
 * 本地联调用的迷你解密服务（可直接 python 也可用 Java 内嵌）。
 *
 * 预览接口约定（HttpDecryptApiClient 默认字段名）：
 *
 * POST /api/v1/decrypt/resolve
 *   body: {"key":"k_20250101_xxx"}
 *   resp: {"code":0,"data":{"keyMaterial":"<base64 AES key>","algorithm":"AES","expiresInSeconds":21600}}
 *
 * POST /api/v1/decrypt/decrypt
 *   body: {"key":"...","ciphertext":"..."}
 *   resp: {"code":0,"data":{"plaintext":"明文"}}
 */
