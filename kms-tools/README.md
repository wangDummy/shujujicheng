# kms-tools 本地解密测试

在 IDEA 导入本目录的 `pom.xml`，运行 `com.credithc.kmstools.PhoneDecryptSample.main`。仓库中的配置和业务样本留空，运行前按注释在本地填写；缺少必填配置时，程序会在调用 KMS 前提示配置项名称。

## 本地配置

| 常量 | 填写内容 |
| --- | --- |
| `VERSION` | 与密文第一段一致的完整版本串，默认示例为 `encv1` |
| `KMS_KEY_ID` | KMS 主密钥 UUID；作为业务 AAD 第二段，两种运行模式都需要 |
| `CONTEXT` | 加密端使用的业务 context；作为 AAD 第三段 |
| `PHONE_CIPHER` | 完整数据串：`version$iv_base64url$body_base64url`，支持手机号、身份证号等 UTF-8 文本 |
| `REGION` | KMS 区域；默认区域仅为格式示例 |
| `PROJECT_ID` | 对应区域的项目 ID；KMS 模式需要 |
| `DATA_KEY_CIPHERTEXT` | 生成这条业务密文时使用的 DEK 信封，HEX 格式；KMS 模式需要 |
| `KMS_WRAP_AAD` | 创建信封时使用的附加认证数据，未使用则留空；与业务 AAD 独立 |
| `DEK_BASE64` | 可选，原始 32 字节明文 DEK 的 Base64；填写后跳过 KMS |

同一 KMS 主密钥可以保护不同的 DEK，必须使用与待解密数据配套的信封或明文 DEK。不要提交本地填入的真实配置、信封、业务样本、凭据或明文密钥。

## KMS 模式

保持 `DEK_BASE64` 为空，填写 KMS 配置和待解密数据。在 **Run → Edit Configurations → PhoneDecryptSample → Environment variables** 中添加环境变量（必要时先在 Modify options 中启用）：

```text
HUAWEICLOUD_SDK_AK=<Access Key ID>
HUAWEICLOUD_SDK_SK=<Secret Access Key>
```

凭据需要具备对应密钥的解密权限，本机需能访问 KMS。程序调用 DecryptDatakey，并将返回的 HEX 解码为 32 字节 AES 密钥。

## 离线模式

填写 `DEK_BASE64`、`KMS_KEY_ID`、`CONTEXT`、`VERSION` 和 `PHONE_CIPHER`，直接运行 main；无需 AK/SK、项目 ID 或 KMS 信封。明文 DEK 仅用于 AES 密钥，不参与 AAD 拼接。

## 解密约定

业务 AAD 为 UTF-8 编码的 `version + "\0" + kmsKeyId + "\0" + context`。`\0` 表示单字节 NUL（0x00），第二段为 KMS 主密钥 UUID。

程序使用 AES/GCM/NoPadding、32 字节 DEK、Base64URL 解码后的 12 字节 IV 和 128 位 tag。数据串最后一段是 Base64URL 编码的 `ciphertext || tag`，成功后输出 `plaintext = <明文>`；验签失败会报错，不输出未经验证的结果。