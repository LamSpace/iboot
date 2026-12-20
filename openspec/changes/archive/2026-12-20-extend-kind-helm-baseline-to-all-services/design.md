# Design

## Context

`add-local-kind-helm-baseline` 已建立 `k8s/`（Helmfile、`iboot-common`、`iboot-service`、gateway/system values）、`scripts/kind-cluster.sh`、`scripts/kind-images.sh` 与 `docs/zh|en/33`，并在本地 Kind 验证了滚动升级、自愈、NetworkPolicy 与 Ingress mTLS。当前只有 `iboot-gateway` 与 `iboot-system` 在集群内，其余部署单元仍在宿主机或 Compose。

与本次扩展直接相关的现状：

- `iboot-portal/nginx.conf` 的 HTTPS 443 已把 `/login`、`/oauth2/`、`/iboot/api/**` 等代理到 `https://iboot-gateway:8088`，把 `/druid`、Swagger 代理到 `https://iboot-system:8080`，把 `/sba`、`/instances` 等代理到 `https://iboot-ops:8089`；上游主机名正好与 K8s Service 名一致。它需要 `/etc/nginx/certs/portal.pem`、`portal-key.pem` 与 `/certs/rootCA.pem`，并以门户客户端证书做 mTLS。
- 门户证书 SAN 含 `localhost`、`iboot-system`、`iboot-gateway`、`iboot-ops`，但不含 `iboot-portal`；门户镜像默认以 root 运行 nginx 主进程（监听 443）。
- `iboot-auth` 的 `AuthorizationServerConfig.loadOrGenerateRsaKey` 在 `IBOOT_AUTH_JWK_FILE` 不存在时会各自生成并写回；多副本同时首次启动会产生不同密钥，必须由外部预先提供只读文件。
- 服务调用图（配置与 `docs/zh/30`）：门户→网关/系统/运维控制台；网关→8 个业务服务；所有服务→认证公钥集；认证/文件/调度/工作流/监控→认证令牌交换；`ai`→系统/调度/工作流/监控；`file`→系统；`job`→系统/ai；`workflow`→系统/ai；`monitor`→系统。
- 宿主机中间件在 Compose 中只发布回环端口：MySQL 3306、Redis 6379、Nacos 8848/9848、ES 9200、Silo 9000、RocketMQ TLS 18081、Seata 8091、OPA 8181、Tempo 4318、Sentinel 8858、Neo4j 7687（`graph` profile）。
- 本地 Docker Desktop VM 为 24GB；Kind 控制面 + 中间件已占相当一部分内存。

## Goals / Non-Goals

**Goals:**

- 8 个业务服务、网关、运维控制台与门户全部在 `iboot-dev` 中由同一 `helmfile sync` 发布并达到就绪。
- 门户成为唯一公开入口；网关与内部调用使用集群内 Service 名称与 mTLS。
- 每个服务的最小 NetworkPolicy 与只读共享的认证签名密钥。
- 更新操作指南与 ROADMAP，记录中间件前置、副本策略与验收方式。

**Non-Goals:**

- 不把中间件迁入 Kind（C4）、不接入 CI/CD 或 ACR（C5）、不引入 Argo CD（C7）、不做 HPA 行为调优（C6）。
- 不建立 prod 命名空间、ALB 或 KMS/ACK Secret。
- 不修改业务 Java 代码、默认 `dev-init.sh` 与 Compose 编排。

## Decisions

### D1：复用 `iboot-service` chart，增加少量可配置项

继续使用单一通用服务 chart，按 values 驱动差异：

- `podSecurityContext` 可在 values 中覆盖（门户镜像以 root 运行 nginx 主进程，其余服务维持 UID/GID 999 非 root）。
- `extraHostPathMounts`：门户把节点 `/certs/portal.pem`、`/certs/portal-key.pem` 映射到 `/etc/nginx/certs/`，把 `/certs/ca/rootCA.pem` 映射到 `/certs/rootCA.pem`。
- `secretFileVolumes`：把 Secret 中的文件以只读卷挂载到指定路径（认证签名 JWK 挂到 `/app/keys/iboot-auth-jwk.json`）。
- `readinessProbe` / `startupProbe` / `livenessProbe` 可覆盖，门户就绪探针用镜像内 `curl --cacert /certs/rootCA.pem https://127.0.0.1/`（与 Compose 一致）。
- `ingress` 增加 `backendName` 与 `annotations` 覆盖；`pdb.enabled`、`hpa.enabled` 由 values 控制。
- `service.port` 与 `containerPort` 独立配置（门户 443，运维控制台 8089）。

不新增 per-service chart：所有服务仍共享镜像、探针、资源、安全上下文与 NetworkPolicy 模板。

### D2：副本与资源策略

| 服务 | 副本 | Heap（与 Compose 一致） |
|---|---|---|
| `iboot-portal` | 2 | nginx |
| `iboot-gateway` | 2 | 256–512m |
| `iboot-system` | 2 | 512m–1g |
| `iboot-auth` | 2 | 256–512m |
| `iboot-ai`、`iboot-file`、`iboot-notify`、`iboot-job`、`iboot-workflow`、`iboot-monitor`、`iboot-ops` | 1 | 256–512m（`ai` 512m–1g） |

多副本服务启用 PDB（`minAvailable: 1`）与 HPA；单副本服务保留 PDB/HPA 模板但 `enabled: false`，避免单副本被 PDB 卡住驱逐或被 HPA 意外扩缩。滚动升级零 5xx 验收覆盖门户→网关→系统→认证入口链。

### D3：门户作为唯一入口

- Ingress 由门户 release 创建，宿主机 `127.0.0.1:8443` → `30443` → `iboot-portal:443`。
- Ingress 终止外部 TLS（门户证书）后以 HTTPS 回源门户，`proxy-ssl-secret` 提供本地 CA，`proxy-ssl-name` 设为 `localhost`（门户证书 SAN 含 `localhost` 而不含 `iboot-portal`），`proxy-ssl-verify: on`。
- 网关 release 关闭自身的 Ingress；所有公网路径由门户 nginx 按现有配置代理到 `iboot-gateway`、`iboot-system`、`iboot-ops`。
- 门户启动顺序在网关、系统与运维控制台 Service 之后（nginx 启动时解析上游主机名）。

### D4：网关路由与令牌公钥集

- 网关继续使用 `local` profile，所有 `IBOOT_*_URI` 改为 `https://iboot-<service>:<port>`；`iboot-auth` 同样使用服务名。
- 所有服务 `JWT_JWK_SET_URI` 改为 `https://iboot-auth:8083/oauth2/jwks`（系统、网关及业务服务统一）。
- 不对 `ops` 增加网关路由（门户直连）；其余路径谓词保持不变。

### D5：凭据与配置生成

`scripts/kind-cluster.sh secrets` 继续从 `.env` 生成 `k8s/values/secrets.local.yaml`，按服务输出独立 map（`authSecrets`、`aiSecrets`…），各 values 通过 `secretsKey` 引用：

- 每服务 MySQL/Redis/Nacos 口令与用户名；
- `ES_AI_PASSWORD`、`ES_NOTIFY_PASSWORD`、`ES_MONITOR_PASSWORD`；`SILO_AI/FILE/JOB_ACCESS_KEY/SECRET_KEY`；`ROCKETMQ_NOTIFY/WORKFLOW_ACCESS_KEY/SECRET_KEY`；
- 令牌交换客户端密钥（`IBOOT_AI/FILE/JOB/MONITOR_TOKEN_EXCHANGE_SECRET`，`.env` 未定义时沿用 Compose 本地默认值）与 `IBOOT_SYSTEM_INTERNAL_TOKEN`；
- AI 配置（`DASHSCOPE_*`、`IBOOT_AI_*`、`IBOOT_AI_GRAPH_*`/`NEO4J_PASSWORD`）、通知渠道配置（`MAIL_*`、`IBOOT_DINGTALK_*`、`IBOOT_SMS_*`、`IBOOT_NOTIFY_*`）、备份配置（`IBOOT_BACKUP_*`）按需透传；
- 认证签名 JWK：首次运行时用 `python3` + `cryptography` 生成 RSA JWK 并写入 `k8s/kind/.auth-jwk.json`（gitignore），后续复用该文件；内容作为 base64 写入 `authJwk`，chart 以只读 Secret 卷挂载到 `/app/keys/iboot-auth-jwk.json`。轮换只需删除该文件后再执行 `secrets`。

非敏感公共配置（各服务共用）继续放在各自 values 的 `env` 中，由 ConfigMap 注入。

### D6：NetworkPolicy 边表

默认拒绝继续由网关 release 的 `iboot-default-deny` 承担；每个服务策略按以下边表生成：

- `ingress-nginx` → 门户 `443`；门户 → 网关 `8088`、系统 `8080`、运维控制台 `8089`。
- 网关 → `auth 8083`、`system 8080`、`ai 8081`、`file 8082`、`notify 8084`、`job 8085`、`workflow 8086`、`monitor 8087`。
- 各业务服务（含系统、网关）→ `iboot-auth 8083`（公钥集与令牌交换）。
- `ai` → `system 8080`、`job 8085`、`workflow 8086`、`monitor 8087`；`file` → `system 8080`；`job` → `system 8080`、`ai 8081`；`workflow` → `system 8080`、`ai 8081`；`monitor` → `system 8080`、`notify` → 无内部调用。
- 所有 Pod → `kube-system` DNS；节点网段 → 各 Pod 探针端口。
- 所有 Pod → 宿主机网关：`8848/9848`（Nacos）、`8181`（OPA）、`4318`（Tempo）；使用数据库/缓存的服务加 `3306/6379`；`ai`/`notify`/`monitor` 加 `9200`；`ai`/`file`/`job` 加 `9000`；`notify`/`workflow` 加 `18081`；`system`/`workflow` 加 `8091`；`gateway` 加 `8858`；启用图谱的 `ai` 加 `7687`。

新增服务默认无入站/出站，仅上述规则放行；验收时用非边服务互相探测验证拒绝。

### D7：宿主机中间件前置

中间件继续由 Compose 提供，本次在文档中明确最小前置：已启动的 mysql/redis/nacos/opa/opa-lb/seata-server/tempo/sentinel-dashboard 之外，补齐 `silo`、`elasticsearch`、RocketMQ（namesrv/store-init/broker/proxy/tls/init）以及对应的一次性初始化（`es-users-init`、`silo-init`、`rocketmq-acl-init`）；若 `.env` 启用 `IBOOT_AI_GRAPH_ENABLED=true`，再启动 `graph` profile 的 Neo4j。集中日志 Kafka 继续关闭（`IBOOT_LOGGING_KAFKA_ENABLED=false`）。

### D8：镜像构建与装载

`scripts/kind-images.sh` 默认构建全部 10 个后端模块（`Dockerfile.backend` + 共享 builder）与门户（`iboot-portal/Dockerfile`，构建参数 `VITE_OIDC_ISSUER=https://localhost`），使用同一个 tag（默认 `kind-<git 短 SHA>`），逐个经 `docker save` + `ctr images import` 装载，并写入 `generated-images.yaml` 的全部映射。

### D9：Helmfile 发布顺序

`iboot-system` 最先；其余 7 个业务服务与 `iboot-ops` `needs: iboot-system`；`iboot-gateway` 在业务服务之后；`iboot-portal` 最后并 `needs` 网关、系统与运维控制台。单次 `helmfile sync --wait` 完成全栈发布。

## Risks / Trade-offs

- **本地内存压力**：入口链双副本 + 其余单副本约 14 个 JVM，加上宿主机中间件，24GB VM 偏紧 → 按服务设置 requests/limits，文档要求停用 observability profile 与不必要中间件（Kafka 日志保持关闭），必要时调大 Docker Desktop 内存。
- **门户证书 SAN 不含 `iboot-portal`** → Ingress 回源校验使用 `proxy-ssl-name: localhost`；不改 `tls-init.sh` 的 SAN，避免影响既有 Compose 证书。
- **认证多副本首次启动竞争** → 签名密钥由 `secrets` 步骤预生成只读文件，副本不再各自生成；轮换需重新生成并滚动发布。
- **NetworkPolicy 边表遗漏** → 以配置与 `docs/zh/30` 为来源，在任务中逐条核对；验收包含“非调用边被拒绝”与关键边正向调用。
- **单副本服务滚动升级有短暂不可用** → 明确不属于零 5xx 验收范围；入口与登录链保持双副本。
- **门户镜像默认 root** → 仅门户覆盖 `podSecurityContext`，其余服务保持非 root；在文档已知边界中记录。
- **中间件初始化与 ACL** → 文档给出完整最小启动与初始化命令，任务中执行验证。

## Migration Plan

1. 更新脚本与 chart；运行本地前置中间件（含 Silo/ES/RocketMQ）。
2. 执行 `scripts/kind-cluster.sh up`、`secrets`、`kind-images.sh` 与 `helmfile sync`，确认全部 Pod 就绪。
3. 按验收步骤检查门户入口、登录链路、网关到各服务、认证密钥一致性、滚动升级、NetworkPolicy 与暴露面。
4. 更新文档与 ROADMAP；回滚时回退本变更并重新同步，或直接 `scripts/kind-cluster.sh down`。

## Open Questions

（无。Neo4j 是否启动由 `.env` 的 `IBOOT_AI_GRAPH_ENABLED` 决定，文档给出对应步骤。）
