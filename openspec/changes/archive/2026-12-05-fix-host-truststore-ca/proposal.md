# Proposal

## Why

宿主机 JVM 由 `dev-init.sh` 以 `-Djavax.net.ssl.trustStore=docker/certs/truststore.p12` 启动，而该信任库目前只导入本地 CA。结果是 `iboot-ai` 调用公网模型端点时 PKIX 校验失败，普通对话、智能体运行与 OCR 均不可用；本地 mTLS 又必须继续信任本地 CA。信任库需要同时包含两类根证书，而不是在公网调用时关闭校验。

## What Changes

- `scripts/tls-init.sh` 生成信任库时，在本机 CA 之外合并 JDK 自带 `cacerts` 中的公共根证书；重复执行保持幂等。
- 保留现有本地 CA 别名与口令；不引入 trust-all、不关闭主机名校验。
- 容器与宿主机继续使用同一份 `truststore.p12`；内部 mTLS 仍由本地 CA 校验，公网端点由公共根证书校验。
- 当无法定位 JDK `cacerts` 时给出明确警告，不静默生成只含本地 CA 的信任库；文档说明如何显式指定。
- 新增信任库回归：本地 CA 与公共根证书同时存在、内部 TLS 仍通过、公网 TLS 握手可选验证。
- 更新 TLS 文档与 AI 工作台排障说明，明确信任库边界与验证命令。

## Capabilities

### New Capabilities

<!-- 无新增能力；修改既有传输安全能力。 -->

### Modified Capabilities

- `transport-security`: 宿主机 JVM 信任库同时包含本地 CA 与公共根证书；本地 mTLS 与公网 TLS 各自使用正确信任链，且不回退到跳过校验。

## Impact

- 脚本：`scripts/tls-init.sh`（信任库构建）、新增信任库回归脚本。
- 文档：`docs/zh|en/27`（TLS 与零信任）、`docs/zh|en/22`（AI 模型调用排障）。
- 环境：`docker/certs/truststore.p12` 内容变化；`dev-init.sh`、容器 compose 与所有使用该信任库的 JVM 进程自动受益，无需改启动参数。
- 无新增依赖、无新增中间件；不改变公开入口与内部 mTLS 的证书签发方式。
