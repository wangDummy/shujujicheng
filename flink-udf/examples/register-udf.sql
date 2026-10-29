-- ============================================================
-- TWO separate registration systems — do not mix them.
--
-- 1) Flink CDC 3.4 Pipeline YAML (preferred)
--    pipeline.user-defined-function
--    loads org.apache.flink.cdc.common.udf.UserDefinedFunction
--    classes under com.credithc.udf.cdc.*
--    See: flink-cdc-pipeline.yaml
--
-- 2) Flink SQL Client (this file)
--    CREATE TEMPORARY SYSTEM FUNCTION only accepts
--    org.apache.flink.table.functions.ScalarFunction
--    classes under com.credithc.udf.* (root package).
--    cdc.* classes will be rejected here.
-- ============================================================

-- ---- SQL Client: ScalarFunction stack only ----
CREATE TEMPORARY SYSTEM FUNCTION envelope_part AS 'com.credithc.udf.EnvelopePartUDF';
CREATE TEMPORARY SYSTEM FUNCTION kms_get_key AS 'com.credithc.udf.KmsGetKeyUDF';
CREATE TEMPORARY SYSTEM FUNCTION aes_decrypt_local AS 'com.credithc.udf.AesDecryptUDF';
CREATE TEMPORARY SYSTEM FUNCTION unbase64url AS 'com.credithc.udf.Unbase64UrlUDF';
CREATE TEMPORARY SYSTEM FUNCTION decrypt AS 'com.credithc.udf.DecryptUDF';

-- Example (SQL Client): envelope encvid$Base64URL(iv)$Base64URL(cipher||tag)
-- SELECT
--   aes_decrypt_local(
--     envelope_part(phone_cipher, 2),
--     kms_get_key(envelope_part(phone_cipher, 0)),
--     envelope_part(phone_cipher, 1)
--   ) AS phone;
--
-- NOTE: Flink CDC transform has no SPLIT_INDEX builtin; use envelope_part.
-- NOTE: composite GCM AAD UDFs (kms_gcm_aad / gcm_aad) are pipeline-only (cdc.*).

-- KMS config (env): KMS_GATEWAY_URL / KMS_GATEWAY_TOKEN / KMS_CACHE_TTL_SECONDS
-- Legacy SQL-stack config: DECRYPT_API_URL / DECRYPT_API_URL_MAP / DECRYPT_ERROR_POLICY
