# Design

## Context

`scripts/tls-init.sh` 的 `build_truststore()` 当前只把本地 `rootCA.pem` 导入 `docker/certs/truststore.p12`。`dev-init.sh` 与容器都用该文件作为 JVM `javax.net.ssl.trustStore`，因此宿主机 JVM 天然不信任公网 CA：`iboot-ai` 调用 DashScope 时抛出 `PKIX path building failed`，普通对话与智能体都不可用。本地 mTLS 又必须继续信任本地 CA，不能通过关闭校验或 trust-all 绕过。

## Goals / Non-Goals

**Goals:**

- 同一份信任库同时支持本地 mTLS 与公网 TLS。
- 生成过程可重复、幂等，不改变现有证书签发与主机名校验。
- 缺少 JDK `cacerts` 时失败关闭并给出显式覆盖方式。
- 文档与回归能验证“本地 CA + 公共根证书”同时存在，且不信任任意证书。

**Non-Goals:**

- 不改变本地 CA、叶子证书、SPIFFE/SVID 或公开入口。
- 不代理或改写公网流量，不引入 trust-all、`-k` 或关闭主机名校验。
- 不把应用私有 CA 合并进公共信任链；只把公共根证书并入本地信任库。
- 不处理本机 HTTP(S) 代理配置；代理是运行环境变量，另行处理。

## Decisions

### 1. 信任库由 JDK cacerts + 本地 CA 组成

`build_truststore()` 改为两段式：

1. 定位 JDK 公共信任库：优先 `IBOOT_TRUSTSTORE_CACERTS`，否则 `$JAVA_HOME/lib/security/cacerts`，再回退到 `readlink -f $(command -v java)` 推导的 `lib/security/cacerts`。
2. 若目标信任库已存在则删除，先用 `keytool -importkeystore` 把 JDK cacerts 复制为 PKCS12 目标，再逐张导入本地 `rootCA.pem` 中的 CA，别名继续使用 `iboot-local-ca-<n>`。

这样目标库包含公共根证书（约 100+ 张）与本地 CA；重复执行先删除再重建，天然幂等。文件口令仍为 `changeit`，权限 `644`。

**备选**：为 AI 单独配置一个只含公共 CA 的信任库。它会让同一 JVM 的 MySQL/Redis/ES/Neo4j 等内部客户端失去本地 CA，需要按客户端拆分 SSLContext，改动面更大，且与当前“统一信任链”的设计冲突。

### 2. 失败关闭与显式覆盖

找不到 JDK cacerts 时脚本必须失败：

```
无法定位 JDK cacerts，请设置 IBOOT_TRUSTSTORE_CACERTS=/path/to/cacerts
```

不静默生成只含本地 CA 的库，避免把模型不可用伪装成网络故障。`IBOOT_TRUSTSTORE_CACERTS` 同时用于非标准 JDK 发行版（如容器内 JRE）。

### 3. 使用边界不变

- 宿主机：`dev-init.sh` 仍传 `-Djavax.net.ssl.trustStore=<repo>/docker/certs/truststore.p12`，无需改启动参数。
- 容器：compose 仍挂载 `/certs`，信任库内容变为合并版；内部服务端证书仍只由本地 CA 签发，公共根证书不会让内部服务接受公网证书（服务端 `client-auth: need` 与本地 CA 校验仍生效）。
- 客户端：不关闭主机名校验、不使用 trust-all；未知自签名证书仍失败。

### 4. 回归与验证

新增 `scripts/regress/truststore.sh`：

1. 备份现有信任库，执行 `scripts/tls-init.sh --sync-only` 重建。
2. `keytool -list` 断言存在 `iboot-local-ca-*`，且证书条目数明显大于本地 CA 数量（公共根已导入）。
3. 用临时 Java 程序或 `jshell` 以该信任库连接 `dashscope.aliyuncs.com:443`，断言 TLS 握手成功；无网络或代理不可达时以明确 SKIP 结束，不伪装通过。
4. 用 `keytool -importcert` 生成一个自签名测试证书，断言以该信任库校验失败，证明没有 trust-all。
5. 恢复原信任库（或保留重建结果，按脚本参数选择）。

另外在本地全栈执行一次 `iboot-ai` 真实模型对话，确认 PKIX 错误消失。

### 5. 文档

- `docs/zh|en/27`：信任库表格与“客户端信任链”章节说明同时包含本地 CA 与公共根证书；补 `IBOOT_TRUSTSTORE_CACERTS`。
- `docs/zh|en/22`：在“模型暂时不可用”排障中加入 PKIX/信任库检查与验证命令。
- 不修改 `transport-security` 既有“客户端信任链统一分发”的本地入口语义；新增要求只覆盖公网端点。

## Risks / Trade-offs

- **公共根证书随 JDK 更新**：信任库在每次 `tls-init` 时从当前 JDK 复制；JDK 升级后需重跑 `tls-init.sh --sync-only` 并重启服务。文档注明。
- **信任面扩大**：JVM 现在信任公共 CA；这是调用公网模型所必需，且不改变内部 mTLS 的本地 CA 校验。没有 trust-all。
- **脚本依赖 keytool 与 JDK cacerts**：非标准 JRE 需显式 `IBOOT_TRUSTSTORE_CACERTS`；失败关闭优于静默降级。
- **容器重启**：已启动 JVM 在启动时加载信任库；更新信任库后需重启服务/容器才能生效。
- **公网回归依赖网络**：CI 无外网时跳过公网握手用例，但本地/部署验收必须执行一次。

## Migration Plan

1. 执行 `scripts/tls-init.sh --sync-only` 重建合并信任库。
2. 重启宿主机服务（`dev-init.sh --stop` 后重新启动）与需要该信任库的容器。
3. 验证本地 mTLS、AI 普通对话、智能体运行。
4. 回滚：恢复备份的 `truststore.p12` 并重启服务；证书与 CA 本身未变化，无需回滚数据库或证书。
