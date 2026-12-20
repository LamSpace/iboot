# Design

## Context

当前本地只有两套运行方式：`dev-init.sh`（中间件在 Compose、Java 进程在宿主机）与 Compose 全量部署。两者都依赖 `docker/Dockerfile.backend` 的共享构建模板、`scripts/tls-init.sh` 生成的 `docker/certs/runtime/` 证书，以及服务端 `client-auth: need` 与 OPA 路径级授权。宿主机端口除门户 80/443 外一律绑定 `127.0.0.1`；`scripts/host-loopback-relay.py` 已提供「只绑定 Docker 网桥网关、转发到宿主机回环」的受限通道。证书 SAN 已包含 `host.docker.internal`、`localhost` 与各服务名。

约束：

- 本机内存有限（R4/R22）；C3 阶段中间件继续留在 Compose，只把无状态应用放进集群。
- 项目默认安全姿态不因本地集群而降级：mTLS、客户端证书校验与 OPA 授权继续生效。
- C8 native 已判不转正，基础镜像继续使用 JRE 25，不等待 native 兼容。
- `kind`、`kubectl`、`helm`、`helmfile` 尚未安装；不引入镜像仓库。
- 本机实测为 Docker Desktop（Engine 29.10.1，linuxkit VM，8 CPU / 24GB）：宿主机没有 `docker0`，容器经 `host.docker.internal`（解析到 `192.168.65.254`）可访问宿主机回环。Docker Desktop 的 manual proxy 当前指向不可用的 `192.168.0.107:11888`，所有 registry 拉取（包括镜像站）都会被它拦截，属于实施前置。

## Goals / Non-Goals

**Goals:**

- 用 Kind + Helmfile 在本地建立 C2/C3 的可重复基线，首批纳入 `iboot-gateway` 与 `iboot-system`。
- 所有验收判据（幂等同步、滚动升级零 5xx、Pod 自愈、NetworkPolicy、Ingress HTTPS）在本机可执行。
- 部署完全 opt-in，默认开发路径与 Compose 行为不变。

**Non-Goals:**

- 不把中间件迁入集群（C4）、不接入 CI/CD 或 ACR（C5）、不做 HPA 行为调优（C6）、不引入 Argo CD（C7）。
- 不部署门户与其余七个业务服务，不做 prod namespace。
- 不新增关闭 TLS 的配置，不改变宿主机端口绑定，不修改业务代码。

## Decisions

### D1：Kind 作为本地集群

选定 Kind，与 ROADMAP §12.14 一致：容器化节点、版本可 pin、`kind load docker-image` 可直接装载本地镜像、清单与 ACK 保持一致。k3d/k3s 留作内存不足时的降级路径，不作为默认；MicroK8s 因与 Compose 争端口且 RBAC 默认关闭而不选。目标工具版本为 kind v0.33.0 + `kindest/node:v1.37.0`（digest 固定）、kubectl v1.37.4、Helm v4.3.3、helmfile v1.9.0；节点镜像固定到具体 digest，不使用浮动标签。

### D2：Calico 提供 NetworkPolicy

Kind 默认 kindnet 不执行 NetworkPolicy（kind #842），因此 `disableDefaultCNI: true` 后用固定版本的 Calico manifest 安装。Cilium 能提供更多能力，但 eBPF 与额外运维面超出 C3 需要；Calico 的实现与排障成本更低。Calico 镜像来自 Docker Hub，需经镜像站或预载进入节点。

### D3：一个 library chart + 一个通用服务 chart

所有 Kubernetes/Helm 资产集中放在仓库顶层 `k8s/`，与 `docker/` 对称：`k8s/helmfile.yaml`、`k8s/charts/`、`k8s/values/`、`k8s/kind/`（Kind 专属配置与生成物）。运行脚本继续放 `scripts/`，与 `docker-deploy.sh` 的约定一致。

`k8s/charts/iboot-common` 放共享模板（镜像、环境变量、探针、资源、安全上下文），`k8s/charts/iboot-service` 组装 Deployment/Service/ConfigMap/Secret/Ingress/NetworkPolicy/PDB/HPA，两个服务只提供 values。备选「每服务一个 chart」会产生 9 份重复样板，与 C2 的目标相反；备选「只用脚本 apply」无法获得 Helm release 的幂等与回滚语义；统一目录命名为 `k8s/` 而非 `kind/`，因为 chart 与 values 后续要复用到 ACK。

### D4：宿主机中间件经 host.docker.internal 访问

- 创建集群后从 kind 节点读取 `host.docker.internal` 的解析结果（`docker exec <node> getent hosts host.docker.internal`），写入生成 values，并作为 Pod 的 `hostAliases`。
- Docker Desktop（本机实测）由平台提供该主机名到宿主机回环的转发，不需要 relay；原生 Docker 下节点解析不到该名称时，回退为读取网桥网关并启动 `host-loopback-relay.py --bind <gateway> --ports ...`。
- 两种模式都只暴露中间件与认证/JWKS 所需端口；服务配置统一使用 `host.docker.internal`，该主机名已在所有服务证书的 SAN 中，`VERIFY_IDENTITY` 与 Nacos mTLS 的主机名校验无需关闭。

备选：把 Compose 端口改绑 `0.0.0.0`（扩大暴露面，拒绝）；把中间件放进 Kind（C4 范围，拒绝）；Pod 使用 `hostNetwork`（绕过 NetworkPolicy，拒绝）。

### D5：TLS 与 Ingress

- 证书目录经 Kind `extraMounts` 挂到节点 `/certs`，Pod 以 `hostPath` 只读挂载，复用每服务证书与 Java 信任库。
- Ingress-nginx 在宿主机 `8443` 暴露（`extraPortMappings` → NodePort 30443），用门户证书终止外部 TLS；`backend-protocol: HTTPS` + `proxy-ssl-secret` 出示门户客户端证书，网关继续 `client-auth: need`。
- 网关到系统服务使用 Kubernetes Service 名 `iboot-system`，该名称在系统服务证书 SAN 中。

备选：新增一套 K8s 专用 CA（多一套信任链，拒绝）；关闭 TLS（违反 Security Native，拒绝）。

### D6：凭据由本地生成、不入仓

`scripts/kind-cluster.sh secrets`（或独立子命令）读取根 `.env`，只提取网关与系统服务需要的口令，写入 `k8s/values/secrets.local.yaml`；该文件被 `.gitignore` 覆盖，Helmfile 以 `values` 引用它生成 Secret。仓库内只保留 `secrets.example.yaml` 占位符。备选：`kubectl create secret`（不进入声明式同步，拒绝）；Sealed Secrets/Vault（S2/S7 触发条件，拒绝）。

### D7：镜像经 kind load，不使用仓库

`scripts/kind-images.sh` 复用 `docker-deploy.sh` 的 builder 流程构建 `iboot-gateway` 与 `iboot-system`，再 `kind load docker-image`；values 固定镜像 tag 并设 `imagePullPolicy: IfNotPresent`。

镜像获取分两层：

- 宿主机拉取 `kindest/node` 走 Docker daemon，受 Docker Desktop 代理或 `registry-mirrors` 影响；实施前必须能让 `docker pull kindest/node:v1.37.0` 成功。
- 集群节点拉取 Calico 与 local-path-provisioner 走节点内 containerd，不受 Docker daemon 镜像站影响；通过 kind `containerdConfigPatches` 配置镜像站，或先在宿主机拉取后 `kind load docker-image` 预载。ingress-nginx 与 metrics-server 来自 `registry.k8s.io`，实测可直连。

备选：本地 registry（kind 官方支持但不是前置，增加组件），C5 再引入 ACR。

### D8：可用性配置

每个服务两个副本，`maxUnavailable: 0`、`maxSurge: 1`；readiness 使用与 Compose 一致的 TCP 端口探测，另有 startup/liveness；PDB `minAvailable: 1`；`terminationGracePeriodSeconds` 与 `preStop` 留出端点摘除时间。HPA 清单存在但行为验证留给 C6。

### D9：NetworkPolicy 最小放行

命名空间 `iboot-dev` 默认拒绝入站与出站。放行：

- kube-system DNS（53/UDP、53/TCP）；
- `ingress-nginx` 命名空间 → 网关 `8088`；
- 网关 → 系统服务 `8080`；
- 所有 Pod → Kind 网桥网关上的中间件端口（3306、6379、8848、9848、9200、8181、4318、8083）；
- Kind 网桥网段 → Pod 探针端口（Calico 会把节点发起的 kubelet 探针纳入策略，必须显式放行，否则就绪探针失败）。

### D10：网关路由拆分

网关继续使用 `local` profile，静态路由中 `IBOOT_SYSTEM_URI` 指向 `https://iboot-system:8080`，其余 `IBOOT_*_URI` 指向 `https://host.docker.internal:808x`，使未迁入集群的宿主服务仍可经网关访问。集中日志 Kafka 在基线中关闭（日志是明确的非启动依赖），Tempo 追踪经 relay 保留。

## Risks / Trade-offs

- **Kind 网桥网关 IP 在重建集群后变化** → 脚本每次根据 `docker network inspect` 重新生成 values 与 hostAliases；不把 IP 写死进仓库。
- **单节点 Kind 无法验证节点级故障** → PDB/滚动升级只验证自愿驱逐与 Pod 级自愈；节点故障留给 C4/C6。
- **Calico 默认拒绝可能拦住 kubelet 探针** → D9 显式放行网桥网段到探针端口，并在验收中检查 readiness 不因策略失败。
- **内存压力（两副本 + 控制面 + 中间件）** → 文档写清最低可用内存与按需停用 observability profile；JVM 使用固定 `-Xmx`。
- **证书轮换后 Pod 仍持有旧证书** → 文档要求轮换后滚动重启两个服务；不在本变更内自动化。
- **relay 端口清单与宿主服务端口漂移** → 端口清单集中在脚本参数与 values，验收时用 `ss -ltn` 核对回环绑定未扩大。
- **Docker Hub 不可达导致 kind 或集群组件起不来** → 实施前置检查 `docker pull kindest/node`；不可达时配置镜像站或预载组件镜像，文档写明两条路径。

## Migration Plan

1. 前置：安装 `kind`/`kubectl`/`helm`/`helmfile`，修复 Docker Desktop 代理或镜像站并确认 `docker pull kindest/node:v1.37.0` 成功，运行 `scripts/tls-init.sh`，由 `dev-init.sh` 或 Compose 提供中间件与认证服务。
2. `scripts/kind-cluster.sh up` 创建集群、安装 Calico/ingress-nginx/metrics-server/local-path 并启动 relay。
3. `scripts/kind-images.sh build` 构建并装载两个镜像；生成本地 secrets 与 values。
4. `helmfile sync` 发布；重复执行验证幂等；按验收脚本检查滚动升级、自愈、NetworkPolicy 与 Ingress。
5. 回滚：`scripts/kind-cluster.sh down` 删除集群，删除 `k8s/values/secrets.local.yaml` 与生成的 values；Compose、数据卷与 `docker/certs` 不受影响。

## Open Questions

- Kind 节点镜像、Calico 与 ingress-nginx 的具体固定版本在实施时按上游发布说明选定并写入脚本；不改变本设计与任务拆分。
