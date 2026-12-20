# Proposal

## Why

Cloud Native 线的下一步是 C2（Helm 组织）与 C3（K8s 清单），但当前本地只有 Docker Compose 一套编排，滚动升级零 5xx、删 Pod 自愈、NetworkPolicy 生效这些判据没有验证手段。C1 的镜像模板与证书体系已经就绪；C8 已判定 native 不转正，因此不再需要等待 native 兼容的基础镜像。现在用本地 Kind 集群建立声明式部署基线，是继续 Cloud Native 的最低成本入口。

## What Changes

- 新增 `k8s/`：Helmfile、一个通用 library chart、一个通用服务 chart，以及 `iboot-gateway` 与 `iboot-system` 两套 values；命名空间固定 `iboot-dev`。
- 新增 `scripts/kind-cluster.sh`：创建/销毁/检查 Kind 集群；`extraMounts` 把 `docker/certs/runtime` 挂到节点 `/certs`，`extraPortMappings` 把宿主机 `8443` 映射到 ingress NodePort；安装 Calico、ingress-nginx、metrics-server、local-path-provisioner；Pod 经 `host.docker.internal` 访问宿主机中间件，Docker Desktop 直接使用其转发，原生 Docker 才回退 `scripts/host-loopback-relay.py`。
- 新增 `scripts/kind-images.sh`：复用 `docker/Dockerfile.backend` 构建网关与系统服务镜像，用 `kind load docker-image` 装载，不引入镜像仓库。
- 增加镜像拉取前置：宿主机必须能拉取 `kindest/node`，集群节点必须能拉取 Calico 与 local-path-provisioner 镜像；无法直连 Docker Hub 时通过 registry mirror 或 `kind load docker-image` 预载，脚本在创建集群前显式检查。
- 清单覆盖 Deployment、Service、ConfigMap、Secret、Ingress、NetworkPolicy、PDB、HPA、探针与资源限制；滚动升级至少两个副本。
- Pod 通过 `hostAliases` 把 `host.docker.internal` 解析到节点解析出的宿主机地址（Docker Desktop 直接使用其转发，原生 Docker 经受限 relay），访问宿主机上的 MySQL、Redis、Nacos、Elasticsearch、OPA、Tempo 与认证服务；继续使用现有 mTLS 证书，不新增关闭 TLS 的开关。
- 新增中英双语《本地 Kind 与 Helm 部署》操作指南，更新部署指南索引与 ROADMAP C2/C3 状态。
- 不修改默认部署路径：`dev-init.sh` 与 Compose 仍是默认，K8s 是显式启用的实验/上云前置路径。

## Capabilities

### New Capabilities

- `kubernetes-deployment`: 本地 Kind 集群上的声明式部署行为，覆盖幂等发布、镜像装载、滚动升级零不可用、Pod 自愈、默认拒绝的网络策略、宿主机中间件的 TLS 连通与密钥不入仓。

### Modified Capabilities

（无。Compose 编排的行为不变，因此不修改 `container-deployment`。）

## Impact

- 代码/脚本：新增 `k8s/`、`scripts/kind-cluster.sh`、`scripts/kind-images.sh`；复用 `scripts/host-loopback-relay.py`、`docker/Dockerfile.backend` 与 `docker/certs/runtime/`；不修改业务代码。
- 文档：新增 `docs/zh|en/33-本地 Kind 与 Helm 部署.md`，更新 `docs/zh|en/08`、文档索引与 `docs/en/i18n-lock.json`，更新 `ROADMAP.md` §5.3 的 C2/C3。
- 依赖：本机需安装 `kind`、`kubectl`、`helm`、`helmfile`；镜像与基础组件版本在 design 中固定。
- 数据 / API / 前端：无变化。
- 回滚：删除 `k8s/` 与两个脚本，执行 `kind delete cluster`；默认部署与宿主环境不受影响。
