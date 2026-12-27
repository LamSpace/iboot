# Proposal

## Why

C6 本地弹性验证目前只覆盖 CPU HPA；集群内没有 Prometheus 与自定义指标 API，入口链扩容依赖 CPU 利用率，无法按请求速率（QPS）提前、按业务流量扩缩容。`kubernetes-deployment` 规格与 `docs/zh|en/33` 已明确把“自定义 QPS 指标”列为待立项的本地缺口；本次用 Kind 本地集群补齐 Prometheus + Prometheus Adapter 与 QPS HPA，形成可重复验收的 C6 本地闭环。

## What Changes

- `scripts/kind-cluster.sh up` 在 Kind 集群安装集群内 Prometheus 与 Prometheus Adapter（`monitoring` 命名空间），预载固定版本镜像、非 root 运行、不暴露公开入口；Prometheus 通过本地 CA 与 `prometheus` 客户端证书以 mTLS 抓取入口链的 `/actuator/prometheus`，Adapter 暴露 `custom.metrics.k8s.io` 的按 Pod QPS 指标 `http_requests_per_second`。
- `k8s/charts/iboot-service` 的 HPA 模板支持在 CPU 资源指标之外声明可选的 Pods 自定义指标；`iboot-gateway` 与 `iboot-system` 启用 QPS 指标（保留 CPU 指标兜底），`iboot-portal` 与 `iboot-auth` 保持 CPU HPA，单副本服务保持不启用 HPA。
- Service NetworkPolicy 增加来自 `monitoring` 命名空间的指标抓取入站放行；`monitoring` 命名空间内限制 Prometheus/Adapter 的进出流量；复用 `scripts/tls-init.sh` 已生成的 `prometheus` 客户端证书与 `/certs` 挂载。
- 扩展 `.github/workflows/images-helm.yml` 的清单门禁：断言网关/系统 HPA 同时包含 CPU 与 QPS 自定义指标，并校验监控组件清单可解析、非 root 与关键资源存在。
- 更新 `docs/zh|en/33-本地 Kind 与 Helm 部署`（前置条件、集群内监控与 QPS HPA 验收步骤、实测数据、本地边界）、`scripts/README.md|.en.md`、`docs/zh|en/01-项目概述.md` 与 `ROADMAP.md` 的 C6/Cloud Native 状态。

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

- `kubernetes-deployment`: 增加集群内 Prometheus/Prometheus Adapter mTLS 指标管道与入口链按 QPS 自定义指标弹性伸缩的要求。
- `ci-delivery-gates`: PR 清单门禁增加对 QPS 自定义指标 HPA 与监控组件清单的断言。

## Impact

- 基础设施脚本与清单：`scripts/kind-cluster.sh`、`k8s/kind/addons/monitoring/`（新增 Prometheus、Prometheus Adapter 清单与规则）、`k8s/charts/iboot-service/templates/hpa.yaml`、`k8s/charts/iboot-service/templates/networkpolicy.yaml`、`k8s/charts/iboot-service/values.yaml`、`k8s/values/{gateway,system,auth,portal}.yaml`。
- 压测/CI：`scripts/kind-load-test.sh` 保持主要压测入口（必要时仅补充文档化验证命令，不改业务代码）；`.github/workflows/images-helm.yml`；`scripts/README.md|en.md`。
- 文档：`docs/zh|en/33`、`docs/zh|en/01`、`docs/en/i18n-lock.json`、`ROADMAP.md`。
- 运行时依赖：本地镜像 `prom/prometheus:v3.16.0`（已有）与 Prometheus Adapter 固定版本镜像（实施时校验与 Kubernetes 1.37 兼容，本地没有时需网络代理拉取）；集群节点通过 `kind-cluster.sh` 预载，不依赖节点访问外网。
- 兼容与回滚：仅影响本地 Kind 可选路径，不修改 Compose/dev-init 默认路径、业务 Java 代码与 Helm 默认发布入口；回滚移除监控 addon、恢复 HPA 与 NetworkPolicy 配置后重新 `kind-cluster.sh up` / `helmfile sync`；已有 CPU HPA 行为保持可用。
