# flink-kms-decrypt-udf

Flink CDC 3.4.0 pipeline UDF，实现方式对齐 `spark-mysql2hive` 的 UDF 集合。

## 函数对照

| SQL 名 | CDC UDF 类 | 签名 | Spark 对应 |
|---|---|---|---|
| `envelope_part` | `com.credithc.udf.cdc.EnvelopePartUdf` | `(String, Integer) -> STRING` 信封分段 | `split(col,'$')[i]` |
| `kms_get_key` | `com.credithc.udf.cdc.KmsGetKeyUdf` | `(String) -> BYTES` DEK | `KmsGetKeyUdf` |
| `kms_get_key_id` | `com.credithc.udf.cdc.KmsGetKeyIdUdf` | `(String) -> STRING` | `KmsGetKeyIdUdf` |
| `kms_gcm_aad` | `com.credithc.udf.cdc.KmsGcmAadUdf` | `(String, String) -> STRING` | `KmsGcmAadUdf` |
| `aes_decrypt_gcm` | `com.credithc.udf.cdc.AesDecryptGcmUdf` | `(String, BYTES[, String]) -> BYTES` | `AesDecryptGcmUdf.NoAad/WithAad` |
| `gcm_aad` | `com.credithc.udf.cdc.GcmAadUdf` | 3 参复合 AAD | `GcmAadUdf.Composite` |
| `gcm_aad_simple` | `com.credithc.udf.cdc.GcmAadSimpleUdf` | 1 参简单 AAD（**独立类**，勿与 gcm_aad 同 class） | `GcmAadUdf.Simple` |
| `md5` | `com.credithc.udf.cdc.Md5Udf` | `(String) -> STRING` 32 位 hex | Spark `md5()` |
| `bytes_to_utf8` | `com.credithc.udf.cdc.BytesToUtf8Udf` | `(BYTES) -> STRING` | `CAST(x AS STRING)` 的安全替代 |
| `aes_decrypt_gcm_str` | `com.credithc.udf.cdc.AesDecryptGcmStrUdf` | 解密 → UTF-8 STRING | — |
| `concat_str` | `com.credithc.udf.cdc.ConcatStrUdf` | 字符串拼接 | `concat` |
| `regexp_replace_str` | `com.credithc.udf.cdc.RegexpReplaceStrUdf` | 正则替换 | `REGEXP_REPLACE` |
| `phone_md5` | `com.credithc.udf.cdc.PhoneMd5Udf` | `(cipher[, ctx[, salt_id]])` 整条业务公式 | 解密+去噪+加盐 MD5 |
| `aes_decrypt_gcm_context` | `com.credithc.udf.cdc.AesDecryptGcmContextUdf` | `(String, BYTES) -> BYTES` 解密四段信封；从信封读取 IV 和 GCM AAD |
| `aes_decrypt_gcm_envelope` | `com.credithc.udf.cdc.AesDecryptGcmEnvelopeUdf` | 可配置分隔符、IV/密文/context 位置；context 可来自信封或单独字段 |

**本 fork 重要限制**（已实测）：内置 `concat` / `REGEXP_REPLACE` / `CAST(... AS STRING)` 在 Janino 编译期会失败；`CAST(BYTES AS STRING)` 会变成 `Object.toString()`（`[B@...`）。**生产 projection 一律用纯 UDF 表达式**。

所有 CDC UDF 继承 `org.apache.flink.cdc.common.udf.UserDefinedFunction`，public 无参构造 + `eval` 方法，可覆盖 `getReturnType` / `open` / `close`。

## 构建

```bash
cd flink/flink-udf
mvn clean package
# 产物: target/flink-kms-decrypt-udf-1.0.0.jar
```

## 注册（Flink CDC 3.4 pipeline）

```yaml
pipeline:
  name: mysql-to-paimon-kms-udf
  jars:
    - ./usrlib/flink-kms-decrypt-udf-1.0.0.jar
  user-defined-function:
    - name: envelope_part
      classpath: com.credithc.udf.cdc.EnvelopePartUdf
    - name: kms_get_key
      classpath: com.credithc.udf.cdc.KmsGetKeyUdf
    - name: kms_get_key_id
      classpath: com.credithc.udf.cdc.KmsGetKeyIdUdf
    - name: kms_gcm_aad
      classpath: com.credithc.udf.cdc.KmsGcmAadUdf
    - name: aes_decrypt_gcm
      classpath: com.credithc.udf.cdc.AesDecryptGcmUdf
    - name: aes_decrypt_gcm_context
      classpath: com.credithc.udf.cdc.AesDecryptGcmContextUdf
    - name: aes_decrypt_gcm_envelope
      classpath: com.credithc.udf.cdc.AesDecryptGcmEnvelopeUdf
    - name: gcm_aad
      classpath: com.credithc.udf.cdc.GcmAadUdf
    - name: gcm_aad_simple
      classpath: com.credithc.udf.cdc.GcmAadSimpleUdf
    - name: md5
      classpath: com.credithc.udf.cdc.Md5Udf
    - name: bytes_to_utf8
      classpath: com.credithc.udf.cdc.BytesToUtf8Udf
    - name: aes_decrypt_gcm_str
      classpath: com.credithc.udf.cdc.AesDecryptGcmStrUdf
    - name: concat_str
      classpath: com.credithc.udf.cdc.ConcatStrUdf
    - name: regexp_replace_str
      classpath: com.credithc.udf.cdc.RegexpReplaceStrUdf
    - name: phone_md5
      classpath: com.credithc.udf.cdc.PhoneMd5Udf
```

## 用法示例

```text
-- 信封: encvid$Base64URL(iv)$Base64URL(cipher||tag)
aes_decrypt_gcm(phone_cipher, kms_get_key(envelope_part(phone_cipher, 0)))

-- 简单 AAD
aes_decrypt_gcm(cipher, kms_get_key(envelope_part(cipher, 0)), gcm_aad('credithc'))

-- Eagle envelope: version$Base64URL(iv)$context$Base64URL(cipher||tag)
-- AAD is read from the envelope's context field
aes_decrypt_gcm_context(context_cipher, kms_get_key(envelope_part(context_cipher, 0)))

-- 通用入口参数：信封、DEK、分隔符、IV位置、密文位置、context位置、外部context
-- 位置从 0 开始；外部 context 非 NULL 时优先使用它
aes_decrypt_gcm_envelope(
  context_cipher,
  kms_get_key(envelope_part(context_cipher, 0)),
  '$', 1, 3, 2, NULL
)

-- context 来自独立业务字段时：context位置传 -1，最后一个参数传字段
aes_decrypt_gcm_envelope(
  context_cipher,
  kms_get_key(envelope_part(context_cipher, 0)),
  '$', 1, 3, -1, context_column
)

-- 业务复合 AAD = version + NUL + keyId + NUL + context
aes_decrypt_gcm(
  id_card_cipher,
  kms_get_key(envelope_part(id_card_cipher, 0)),
  kms_gcm_aad(envelope_part(id_card_cipher, 0), region_code)
)

-- 已知 keyId 时
gcm_aad('encv1', kms_get_key_id(envelope_part(cipher, 0)), 'credithc')

-- 加盐 MD5（推荐：单 UDF，无内置函数依赖）
phone_md5(user_phone_kms_crypt, 'credithc', 'salt1') AS user_phone_crypt

-- 纯 UDF 展开式（同样无内置函数）
md5(concat_str(
  regexp_replace_str(
    aes_decrypt_gcm_str(
      user_phone_kms_crypt,
      kms_get_key(envelope_part(user_phone_kms_crypt, 0)),
      gcm_aad(
        envelope_part(user_phone_kms_crypt, 0),
        kms_get_key_id(envelope_part(user_phone_kms_crypt, 0)),
        'credithc'
      )
    ),
    '-| |\\+86',
    ''
  ),
  bytes_to_utf8(kms_get_key('salt1'))
)) AS user_phone_crypt

md5('abc')   -- 900150983cd24fb0d6963f7d28e17f72
```

若 fork 将来补上 Janino static imports，才可改用内置 `CONCAT` / `REGEXP_REPLACE`，且文本转换必须写 `CAST(... AS VARCHAR)`（不是 `STRING`）。

## 环境变量

| 变量 | 说明 | 默认 |
|---|---|---|
| `KMS_GATEWAY_URL` | KMS 网关地址 | 必填 |
| `KMS_GATEWAY_TOKEN` | Bearer Token | 空 |
| `KMS_CACHE_TTL_SECONDS` | DEK+keyId 缓存 TTL | 1800 |

`kms_get_key` / `kms_get_key_id` / `kms_gcm_aad` 共用同一份缓存（含 env 配置路径，`KmsClients` 对 `fromEnv()` 也做进程内单例）。

## 缓存与状态

### 有缓存，但是「无状态 UDF」

| 层级 | 位置 | 生命周期 | 是否进 checkpoint |
|---|---|---|---|
| DEK + keyId 缓存 | `GatewayKeyClient`（JVM 堆，`ConcurrentHashMap` + TTL） | TaskManager 进程存活期间 | **否** |
| 共享客户端 | `KmsClients.SHARED`（static） | 同上 | **否** |
| 解密 KeyCache（`DecryptUDF`） | 单机缓存：TTL / 负缓存 / single-flight | 同上 | **否** |
| 业务结果（解密后的列） | Paimon / 下游 | 持久化在 sink | 在 sink，不在 UDF |

对 Flink 而言 UDF **是无状态算子**：不实现 `CheckpointedFunction`，不注册 `ListState`/`ValueState`，checkpoint 里没有 UDF 字段。

### 重启 / checkpoint 时会发生什么

```mermaid
sequenceDiagram
  participant JM as JobManager
  participant TM as TaskManager / UDF
  participant KMS as KMS Gateway

  Note over JM,TM: 正常运行
  TM->>KMS: miss → POST /v1/dek
  KMS-->>TM: dek + key_id
  Note over TM: 缓存 TTL 1800s

  Note over JM: checkpoint
  JM->>TM: trigger checkpoint
  Note over TM: 只快照 source/sink 状态<br/>UDF 缓存不参与

  Note over JM,TM: 任务失败 / 重启 / 扩容
  TM->>TM: close() → open()（或新 JVM）
  Note over TM: 缓存清空（冷启动）
  TM->>KMS: 首条记录 miss，重新拉 DEK
  Note over TM: 之后恢复热缓存
```

- **checkpoint 成功**：与 UDF 无关，source 位点 + sink 提交点进快照。
- **failover / 重启 / 重新部署**：`close()` 清实例引用；新 `open()` 拿到的仍是空缓存（或新 JVM 上的新缓存）。下一波 miss 会打 KMS，属预期。
- **同 TM 内多 subtask / 多 UDF**：`KmsClients.SHARED` 共用一份缓存，避免每个并行度各打一遍网关。
- **一致性**：解密结果正确性只依赖「当前有效 DEK + 密文」，不依赖缓存是否还在。缓存丢了只是多几次 API，不会写错数。

### 为什么设计成无状态（推荐）

1. **运维简单**：不用管理 UDF state 的 schema 演进、savepoint 兼容、扩缩容重分布。
2. **重启干净**：没有「从 checkpoint 恢复半份缓存」的不一致窗口；最坏是冷启动多打几次 KMS。
3. **与 checkpoint 解耦**：state backend 升级 / 迁移不牵连 UDF。
4. **缓存可丢**：DEK 可随时从 KMS 重取（幂等只读），放进 managed state 纯属负担。
5. **水平扩展**：并行度变了就各 JVM 各缓存，无需 redistribute。

代价：重启后短暂 QPS 上升（缓存击穿）。用 TTL + 并发合并（`DecryptUDF` 的 single-flight）+ KMS 限流即可扛住。

### 运维建议

- TTL 取 `min(业务可容忍的密钥停留时间, 轮换周期的 1/4)`，默认 30min 远小于 7 天轮换。
- 重启窗口给 KMS 留余量（预热：可先跑一小段历史或接受前几秒 miss）。
- 不要把 DEK 缓存做成持久化 / checkpoint 状态——密钥落盘得不偿失。

## 兼容 Flink SQL

原有 `ScalarFunction` 版本仍在 `com.credithc.udf` 根包（`EnvelopePartUDF`、`KmsGetKeyUDF`、`AesDecryptUDF`、`Unbase64UrlUDF`、`DecryptUDF`），**只**给 SQL Client 用：

```sql
CREATE TEMPORARY SYSTEM FUNCTION envelope_part AS 'com.credithc.udf.EnvelopePartUDF';
CREATE TEMPORARY SYSTEM FUNCTION kms_get_key AS 'com.credithc.udf.KmsGetKeyUDF';
```

注意：
- CDC pipeline 的 `user-defined-function` 只能加载 `cdc` 包的 `UserDefinedFunction`；SQL Client 的 `CREATE TEMPORARY SYSTEM FUNCTION` 只能加载根包 `ScalarFunction`。两套体系不可混用（见 `examples/register-udf.sql`）。
- CDC pipeline 里 ScalarFunction 的 `open/close` 不会调用，pipeline 场景优先用 `cdc` 包。

## 架构边界（两套栈）

```text
pipeline YAML + cdc.*          SQL Client / DecryptUDF 老栈
─────────────────────          ────────────────────────────
cdc.EnvelopePartUdf            EnvelopePartUDF
cdc.KmsGetKeyUdf ──┐           KmsGetKeyUDF ──┐
cdc.KmsGetKeyIdUdf ┤           AesDecryptUDF ──┼── UdfOptions / LocalDecryptor
cdc.KmsGcmAadUdf ──┤           DecryptUDF ─────┘   KeyCache / api.* / RateLimiter
cdc.AesDecryptGcmUdf           Unbase64UrlUDF
cdc.GcmAadUdf
        │                              │
        └──────── 共享（冻结）──────────┘
                   kms.KmsClients          ← 两栈共用（env 单例缓存）
                   kms.GatewayKeyClient    ← 两栈共用

cdc.AesGcmDecryptor            LocalDecryptor
  （仅 cdc，但建议冻结）          （仅老栈，可自由改）
  与 Spark 版逐字节对齐          自带 decryptGcm，与 AesGcmDecryptor 是两份实现
```

| 包 / 类 | 谁用 | 可否改动 |
|---|---|---|
| `cdc.*` | 仅 pipeline | 可自由改（主路径） |
| `cache.*` / `api.*` / `config.*` / `DecryptUDF` / `AesDecryptUDF` / `Unbase64UrlUDF` / `EnvelopePartUDF` | 仅老栈 | 可改，不影响 pipeline |
| **`crypto.LocalDecryptor`** | 仅老栈 | 可改；注意与 `AesGcmDecryptor` 是**两份并行 GCM 实现**，改一处时留意另一份 |
| **`kms.GatewayKeyClient`** | 两栈共用 | **冻结公开方法签名与语义**；性能/解析可改，改后必须对 cdc 冒烟 |
| **`kms.KmsClients`** | 两栈共用（cdc 三 UDF + 老栈 `KmsGetKeyUDF`） | 同上 |
| **`crypto.AesGcmDecryptor`** | 仅 cdc（`AesDecryptGcmUdf` / `KmsGcmAadUdf` / `GcmAadUdf`） | **建议冻结**（与 Spark 版逐字节对齐，改动需同步 Spark 侧 + 冒烟） |

**纪律**：后续优化老栈（KeyCache 退避、UdfOptions 注入、RateLimiter 等）不得进入冻结类 API 面：`GatewayKeyClient`、`KmsClients`、`AesGcmDecryptor`。若必须动，先跑「上线前冒烟清单」1–5。

**已知漂移面**：GCM 有两份实现——`AesGcmDecryptor`（cdc，key 放行 16/24/32）与 `LocalDecryptor.decryptGcm`（老栈，key 严格按 `decrypt.cipher.aes.key.bits`）。行为不对齐是有意的文档记录项，不是共用关系。

## 示例配置

- `examples/flink-cdc-pipeline.yaml` — 完整 MySQL → Paimon + UDF
- `examples/flink-cdc-mysql-to-paimon.yaml` — 同上，函数集与 Spark 对齐

## 上线前冒烟清单

1. 小表跑通纯 UDF 嵌套 / `phone_md5`（禁止依赖内置 concat/REGEXP_REPLACE，除非 fork 已修 Janino）
2. 禁止 `CAST(BYTES AS STRING)`；文本用 `aes_decrypt_gcm_str` / `bytes_to_utf8`
3. `gcm_aad` 与 `gcm_aad_simple` 必须是不同 class（`GcmAadUdf` / `GcmAadSimpleUdf`）
4. 复合 AAD 含 NUL 字节 — **禁止**作为 sink 列或过任何文本序列化
5. projection 必须以 `*` 开头保留 schema evolution
6. 若改动冻结层（`GatewayKeyClient` / `KmsClients` / `AesGcmDecryptor`）— 1–5 全部重跑
7. 与 MySQL 侧对齐三类手机号（+86/带空格/带横线）的 `phone_md5` 值
