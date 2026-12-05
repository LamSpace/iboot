# Spec Delta

## ADDED Requirements

### Requirement: 宿主机 JVM 信任库兼容公网端点

`scripts/tls-init.sh` 生成的 Java 信任库 MUST 同时包含本地 CA 与 JDK 公共根证书，供宿主机与容器 JVM 共同使用。信任库 MUST NOT 使用 trust-all 或关闭主机名校验；本地 mTLS 仍 MUST 由本地 CA 校验，公网 TLS 端点 MUST 由公共根证书校验。无法定位 JDK `cacerts` 时 MUST 失败并给出可操作的显式路径覆盖方式，不得静默生成只含本地 CA 的信任库。

#### Scenario: 生成合并信任库

- **WHEN** 执行 `scripts/tls-init.sh`
- **THEN** `docker/certs/truststore.p12` 同时包含 `iboot-local-ca-*` 与公共根证书
- **AND** 重复执行不会重复导入或改变已有别名

#### Scenario: 内部 mTLS 继续通过

- **WHEN** 使用合并信任库访问本地服务端证书
- **THEN** 证书链由本地 CA 校验通过
- **AND** 主机名校验保持开启

#### Scenario: 公网模型端点可用

- **WHEN** `iboot-ai` 以合并信任库调用公网模型端点
- **THEN** TLS 握手成功，不再出现 PKIX path building failed
- **AND** 普通对话与智能体运行可正常调用模型

#### Scenario: JDK cacerts 缺失

- **WHEN** 脚本无法在默认位置找到 JDK `cacerts`
- **THEN** 脚本失败并提示通过 `IBOOT_TRUSTSTORE_CACERTS` 指定路径
- **AND** 不生成缺少公共根证书的信任库

#### Scenario: 不信任任意证书

- **WHEN** 公网端点使用无法由公共根证书验证的自签名证书
- **THEN** TLS 握手仍然失败
- **AND** 系统不回退到信任所有证书
