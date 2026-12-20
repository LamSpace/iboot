# 33-本地 Kind 与 Helm 部署

> 语言：[中文](<./33-本地 Kind 与 Helm 部署.md>) · [English](../en/33-local-kind-helm-deployment.md)

> 适用：在本地 Docker 上验证 Cloud Native 的 C2/C3 基线——用 Kind 拉起 Kubernetes 集群、用 Helmfile 发布
> `iboot-gateway` 与 `iboot-system`，验证滚动升级、Pod 自愈、NetworkPolicy 与 Ingress mTLS。
> 这是显式启用的可选路径，不替代 `dev-init.sh` 与 Compose 全栈部署。

## 1. 范围

- 命名空间固定 `iboot-dev`；首批只部署 `iboot-gateway` 与 `iboot-system`。
- 中间件（MySQL、Redis、Nacos、Elasticsearch、OPA、Tempo、认证服务）继续运行在宿主机，由
  `dev-init.sh` 或 Compose 提供；Pod 经 `host.docker.internal` 访问它们。
- 证书复用 `scripts/tls-init.sh` 生成的 `docker/certs/runtime/`，集群内继续使用 mTLS。
- 不部署门户、其余七个业务服务、中间件到集群（C4）与 CI/CD（C5）。

## 2. 前置条件

### 2.1 工具

| 工具 | 版本 | 说明 |
|---|---|---|
| Docker | Docker Desktop 或原生 Docker | Kind 节点由 Docker 容器承载 |
| kind | v0.33.0 | 本地集群 |
| kubectl | v1.37.4 | 与集群 1.37 匹配 |
| helm | v4.3.3 | chart 渲染与发布 |
| helmfile | v1.9.0 | release 编排 |
| python3 | 3.x | `host-loopback-relay.py` 与凭据生成 |

`bash scripts/kind-cluster.sh preflight` 会检查以上工具、证书目录与 `kindest/node:v1.37.0` 镜像。

### 2.2 镜像拉取

宿主机必须能拉取 `kindest/node:v1.37.0`；若无法直连 Docker Hub，修复 Docker Desktop 代理或配置
`registry-mirrors`（例如 `https://docker.m.daocloud.io`）。Calico、ingress-nginx、metrics-server 与
local-path-provisioner 的镜像由脚本在宿主机拉取后装载进节点，不依赖节点内 containerd 访问仓库。

### 2.3 证书与中间件

```bash
scripts/tls-init.sh                 # 生成 docker/certs/runtime
scripts/dev-init.sh                 # 或在另一模式执行 scripts/docker-deploy.sh up
```

`dev-init.sh` 默认启用 SPIRE SVID；Kind 中的 Pod 使用 `docker/certs/runtime/services/*.pem`（mkcert 链），
宿主机服务使用 SVID 时双方仍能互相校验，因为两侧信任库都包含本地 CA 与 SPIRE CA。若宿主机进程改为
`IBOOT_SVID_ENABLED=false`，同样使用这套 PEM 证书。

## 3. 目录结构

```text
k8s/
  helmfile.yaml              # 两个 release 的发布入口
  charts/
    iboot-common/            # library chart：标签与命名模板
    iboot-service/           # 通用服务 chart：Deployment/Service/ConfigMap/Secret/Ingress/NetworkPolicy/PDB/HPA
  values/
    gateway.yaml             # 网关 values
    system.yaml              # 系统服务 values
    secrets.example.yaml     # 凭据占位符（不含真实口令）
    secrets.local.yaml       # 由脚本生成，已 gitignore
  kind/
    kind-config.yaml         # Kind 配置模板（extraMounts / extraPortMappings / disableDefaultCNI）
    .generated-config.yaml   # 脚本替换 __REPO_ROOT__ 后的实际配置（gitignore）
    generated-values.yaml    # 宿主访问通道与网段（gitignore）
    generated-images.yaml    # 本次构建的镜像 tag（gitignore）

scripts/
  kind-cluster.sh            # preflight / up / down / status / relay / secrets
  kind-images.sh             # 构建并装载网关与系统服务镜像
```

## 4. 快速开始

```bash
# 1. 前置检查（首次会拉取 kindest/node）
bash scripts/kind-cluster.sh preflight

# 2. 创建集群并安装 Calico、ingress-nginx、metrics-server、local-path 与宿主访问通道
bash scripts/kind-cluster.sh up

# 3. 从 .env 与证书生成本地凭据 values
bash scripts/kind-cluster.sh secrets

# 4. 构建并装载两个服务镜像（tag 含 git 短 SHA）
bash scripts/kind-images.sh

# 5. 发布
helmfile -f k8s/helmfile.yaml sync
```

发布后查看状态：

```bash
kubectl -n iboot-dev get pods,svc,ingress
bash scripts/kind-cluster.sh status
```

## 5. 访问与验证

### 5.1 Ingress HTTPS + mTLS

Ingress 在宿主机 `127.0.0.1:8443` 暴露，使用本地 CA 签发的门户证书终止 TLS，并以门户客户端证书
回源到网关 `8088`（网关继续要求客户端证书）：

```bash
curl --cacert docker/certs/runtime/ca/rootCA.pem \
     --cert   docker/certs/runtime/portal.pem \
     --key    docker/certs/runtime/portal-key.pem \
     https://localhost:8443/actuator/health
```

### 5.2 宿主中间件连通

`scripts/kind-cluster.sh up` 会探测宿主访问通道并写入 `k8s/kind/generated-values.yaml`：

- **Docker Desktop**：从 kind 节点解析 `host.docker.internal`（通常是 `192.168.65.254`），Pod 经
  `hostAliases` 指向该地址，不需要 relay；
- **原生 Docker**：节点无法解析 `host.docker.internal` 时，读取 kind 网桥网关并启动
  `scripts/host-loopback-relay.py`（只绑定网桥网关）。

系统服务 Pod 通过 `/certs` 下的服务证书与信任库连接宿主机 MySQL、Redis、Nacos、OPA、Tempo。

## 6. 验收演练

```bash
# 幂等：连续两次同步，第二次 Pod UID 不变
helmfile -f k8s/helmfile.yaml sync
kubectl -n iboot-dev get pods -o jsonpath='{range .items[*]}{.metadata.name}{" "}{.metadata.uid}{"\n"}{end}'
helmfile -f k8s/helmfile.yaml sync

# 滚动升级零 5xx：持续请求健康端点，同时用新 tag 重新构建并发布
while true; do curl -s -o /dev/null -w '%{http_code}\n' \
  --cacert docker/certs/runtime/ca/rootCA.pem \
  --cert docker/certs/runtime/portal.pem \
  --key docker/certs/runtime/portal-key.pem \
  https://localhost:8443/actuator/health; sleep 0.2; done
IBOOT_KIND_IMAGE_TAG=kind-"$(git rev-parse --short HEAD)-2" bash scripts/kind-images.sh
helmfile -f k8s/helmfile.yaml sync

# 自愈：删除网关 Pod，控制器自动重建并就绪
kubectl -n iboot-dev delete pod -l app.kubernetes.io/name=iboot-gateway --wait=false
kubectl -n iboot-dev get pods -w

# NetworkPolicy：无放行标签的 Pod 不能访问系统服务，网关可以
kubectl -n iboot-dev run np-test --rm -it --restart=Never \
  --image=busybox:latest --image-pull-policy=IfNotPresent -- nc -z -w 3 iboot-system 8080; echo "exit=$?"
```

宿主机监听面检查：

```bash
ss -ltn | grep -E ':(3306|6379|8848|8181|8443)\b'
```

除既有门户 `80/443` 与新增的 `127.0.0.1:8443` 外，不新增对外端口；中间件仍只绑定 `127.0.0.1`。

## 7. 配置说明

- **values**：`k8s/values/gateway.yaml` 与 `system.yaml` 定义镜像、副本数（2）、资源、环境变量、
  NetworkPolicy 放行端口与 Ingress；所有非敏感配置写入 ConfigMap。
- **凭据**：`scripts/kind-cluster.sh secrets` 只从 `.env` 读取网关与系统服务需要的键，连同
  `docker/certs/runtime` 的证书一起写入 `k8s/values/secrets.local.yaml`（已 gitignore）。
- **宿主通道**：`k8s/kind/generated-values.yaml` 由 `up`/`relay` 生成，提供 `hostGateway`、
  `hostAccessMode` 与 `kindNodeCidr`。
- **镜像 tag**：`scripts/kind-images.sh` 写入 `k8s/kind/generated-images.yaml`；`image.tag` 为空时使用该 tag。
- **NetworkPolicy**：`iboot-default-deny` 默认拒绝命名空间入站/出站；各服务策略只放行 DNS、Ingress 到网关、
  网关到系统服务、Pod 到宿主机指定端口以及节点探针。
- **日志与追踪**：集中日志 Kafka 在基线中关闭（`IBOOT_LOGGING_KAFKA_ENABLED=false`）；Tracing 经宿主机
  Tempo `4318` 保留。
- **HPA**：清单已提供（最小 2、最大 4、CPU 70%）；行为验证与调优留给 C6。

## 8. 清理与回滚

```bash
bash scripts/kind-cluster.sh down
```

`down` 只删除 Kind 集群、停止 relay 并清理 `k8s/` 下的生成物（Kind 配置、宿主通道 values、镜像
tag 与 `secrets.local.yaml`）；Compose 容器、数据卷与 `docker/certs/` 不受影响。再次发布前需要重新
执行 `secrets` 与 `images`。

## 9. 排障

| 现象 | 处理 |
|---|---|
| `preflight` 报无法获取 `kindest/node` | 修复 Docker Desktop 代理，或配置 `registry-mirrors` 后重启 Docker Desktop |
| 节点内 crictl 拉取报 `proxyconnect ... 127.0.0.1` | 节点继承了不可达的回环代理；本方案所有镜像都经宿主机预载，无需节点拉取 |
| `helmfile sync` 卡在 Pod 就绪 | `kubectl -n iboot-dev describe pod <pod>` 查看镜像、挂载与探针；确认 `docker/certs/runtime` 已生成 |
| 系统服务连不上 MySQL/Nacos | 查看 `k8s/kind/generated-values.yaml` 的 `hostGateway`，确认宿主机对应端口监听回环且中间件已启动 |
| Ingress 返回 502 | 确认网关 Pod 就绪、`iboot-ingress-client-tls` Secret 存在且网关证书 SAN 包含 `iboot-gateway` |
| `kind load docker-image` 报 `content digest ... not found` | 脚本已改用 `docker save` + `ctr images import` 规避多平台 manifest 问题 |

## 10. 已知边界

- 仅支持单节点 Kind；节点级故障演练留给 C4/C6。
- 只部署网关与系统服务；其余服务仍在宿主机，经 `host.docker.internal:808x` 由网关路由。
- 中间件在宿主机，`host.docker.internal` 在 Docker Desktop 下依赖平台转发；原生 Docker 才使用 relay。
- 证书轮换后需要滚动重启 `iboot-system` 与 `iboot-gateway` 使新证书生效。
