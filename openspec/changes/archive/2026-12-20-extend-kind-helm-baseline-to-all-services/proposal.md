# Proposal

## Why

`add-local-kind-helm-baseline` 只把 `iboot-gateway` 与 `iboot-system` 放进了本地 Kind，其余 8 个业务服务、运维控制台与门户仍只能在宿主机或 Compose 运行，因此 `helmfile sync` 还不能发布全栈，网关到多数服务仍指向 `host.docker.internal`，门户也不是集群入口。把这批部署单元纳入同一套 Helm 基线，才能验证全栈声明式部署、服务间 mTLS 与 NetworkPolicy，并为 C4（中间件迁入集群）与 C5（CI/CD）铺路。

## What Changes

- 在 `k8s/values/` 增加 `iboot-auth`、`iboot-ai`、`iboot-file`、`iboot-notify`、`iboot-job`、`iboot-workflow`、`iboot-monitor`、`iboot-ops` 与 `iboot-portal` 的 values；`iboot-service` chart 增加门户需要的探针、额外卷/文件挂载、安全上下文与 Ingress 目标配置。
- `scripts/kind-cluster.sh secrets` 扩展为按服务生成凭据：每服务的 MySQL/Redis/Nacos 口令、ES/Silo/RocketMQ 凭据、令牌交换与内部令牌、AI/通知等 `.env` 配置，以及预生成的认证签名 JWK（只读文件，多副本共用）。
- `scripts/kind-images.sh` 构建并装载其余 8 个业务服务、运维控制台与门户镜像，写入 `k8s/kind/generated-images.yaml`。
- 网关保持 `local` profile，静态路由全部指向集群内 Service（`https://iboot-<service>:<port>`，认证与系统使用集群 Service 名称）；`JWT_JWK_SET_URI` 指向集群内 `iboot-auth`。
- Ingress 改为由门户发布提供：`https://localhost:8443` 指向 `iboot-portal`，门户成为唯一公开入口，再以 mTLS 代理到网关/系统/运维控制台；网关不再暴露自己的 Ingress。
- 每个服务配置最小放行的 NetworkPolicy（默认拒绝 + 按实际调用图放行），宿主机中间件放行端口补齐 ES、Silo、RocketMQ TLS、Seata、OPA、Tempo 与可选 Neo4j。
- 副本策略：门户、网关、系统、认证 2 副本；其余服务 1 副本；多副本服务保留 PDB 与滚动更新策略。
- 更新 `docs/zh|en/33`、`ROADMAP.md` 与 `scripts/README`，说明全栈部署、门户入口、中间件前置（Silo/ES/RocketMQ 等）与验收方式。
- 中间件继续留在宿主机 Compose（C4 另立项）；默认 `dev-init.sh` / Compose 路径不变。

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

- `kubernetes-deployment`: 扩展本地 Kind 声明式部署的覆盖范围——全部业务服务、运维控制台与门户纳入同一 Helmfile 发布；门户成为唯一公开入口；网关路由使用集群 Service；服务间调用按最小边放行；认证签名密钥多副本一致。

## Impact

- 代码/配置：`k8s/`（新增 values、chart 模板能力、helmfile releases）、`scripts/kind-cluster.sh`、`scripts/kind-images.sh`；不修改业务代码与默认 Compose。
- 文档：`docs/zh|en/33`、`docs/zh|en/08`（如有引用）、`docs/zh|en/README`、`scripts/README`、`ROADMAP.md`、`docs/en/i18n-lock.json`。
- 依赖：宿主机需额外启动 Silo、Elasticsearch、RocketMQ（以及启用图谱时的 Neo4j）；本地内存按入口链双副本 + 其余单副本估算。
- 回滚：回退本变更的 values/chart/脚本改动并重新同步；Kind 集群清理仍走 `scripts/kind-cluster.sh down`，不影响 Compose 数据卷。
