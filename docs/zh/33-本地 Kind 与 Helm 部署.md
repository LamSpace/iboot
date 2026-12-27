# 33-本地 Kind 与 Helm 部署

> 语言：[中文](<./33-本地 Kind 与 Helm 部署.md>) · [English](../en/33-local-kind-helm-deployment.md)

> 适用：在本地 Docker 上验证 Cloud Native 的 C2/C3 基线——用 Kind 拉起 Kubernetes 集群、用 Helmfile 发布
> 全部业务服务、网关、运维控制台与门户，验证滚动升级、Pod 自愈、NetworkPolicy、门户唯一入口、Ingress mTLS
> 与 C6 本地弹性验证（CPU + QPS 自定义指标 HPA 扩缩容、PDB 驱逐保护与资源配额调优；集群内 Prometheus / Prometheus Adapter）。
> 这是显式启用的可选路径，不替代 `dev-init.sh` 与 Compose 全栈部署。

## 1. 范围

- 命名空间固定 `iboot-dev`；部署 8 个业务服务、`iboot-gateway`、`iboot-ops` 与 `iboot-portal`。
- 门户是唯一公开入口：`https://localhost:8443` 经 Ingress 到 `iboot-portal`，由门户 nginx 以 mTLS 代理到
  `iboot-gateway`、`iboot-system` 与 `iboot-ops`；网关不再单独暴露 Ingress。
- 网关到各业务服务使用集群内 Service 名称；服务校验令牌的公钥集指向集群内 `iboot-auth`。
- 中间件（MySQL、Redis、Nacos、Elasticsearch、Silo、RocketMQ TLS、Seata、OPA、Tempo、Sentinel Dashboard，
  以及启用图谱时的 Neo4j）继续运行在宿主机，由 Compose 提供；Pod 经 `host.docker.internal` 访问。
- 副本策略：`iboot-portal`、`iboot-gateway`、`iboot-system`、`iboot-auth` 各 2 副本，其余服务各 1 副本。
- 证书复用 `scripts/tls-init.sh` 生成的 `docker/certs/runtime/`，集群内继续使用 mTLS。
- 集群内 `monitoring` 命名空间由 `kind-cluster.sh up` 安装 Prometheus 与 Prometheus Adapter，提供 mTLS 指标抓取与 `custom.metrics.k8s.io` 自定义指标 API，供入口链 QPS HPA 使用；不增加公开入口。
- 不把中间件迁入集群（C4）、不接入 CI/CD（C5），不修改业务代码与默认 Compose。

## 2. 前置条件

### 2.1 工具

| 工具 | 版本 | 说明 |
|---|---|---|
| Docker | Docker Desktop 或原生 Docker | Kind 节点由 Docker 容器承载 |
| kind | v0.33.0 | 本地集群 |
| kubectl | v1.37.4 | 与集群 1.37 匹配 |
| helm | v4.3.3 | chart 渲染与发布 |
| helmfile | v1.9.0 | release 编排 |
| python3 | 3.x | 凭据生成（含 `cryptography` 生成认证 JWK）与 `host-loopback-relay.py` |

`bash scripts/kind-cluster.sh preflight` 会检查以上工具、证书目录（含 `clients/prometheus.pem` 监控抓取客户端证书）
与 `kindest/node:v1.37.0` 镜像。

### 2.2 镜像拉取

宿主机必须能拉取 `kindest/node:v1.37.0`；若无法直连 Docker Hub，修复 Docker Desktop 代理或配置
`registry-mirrors`（例如 `https://docker.m.daocloud.io`）。Calico、ingress-nginx、metrics-server、Prometheus、
Prometheus Adapter 与 local-path-provisioner 的镜像由脚本在宿主机拉取后装载进节点，不依赖节点内 containerd 访问仓库。
Prometheus 使用本地已有的 `prom/prometheus:v3.16.0`，Prometheus Adapter 使用
`registry.k8s.io/prometheus-adapter/prometheus-adapter:v0.12.0`；首次拉取 Adapter 镜像需要能访问
`registry.k8s.io`（必要时启用网络代理）。

### 2.3 证书与宿主机中间件

```bash
scripts/tls-init.sh
```

按以下顺序启动宿主机中间件并完成一次性初始化（可复用 `dev-init.sh` 的初始化逻辑）：

```bash
COMPOSE="docker compose --env-file .env -f docker/docker-compose.yml"
# 1. 基础中间件与平台组件
$COMPOSE --profile platform up -d mysql redis silo elasticsearch elasticsearch-init \
  nacos tempo sentinel-dashboard seata-server opa opa-lb \
  rocketmq-namesrv rocketmq-store-init rocketmq-broker rocketmq-proxy rocketmq-tls rocketmq-init
# 2. 一次性初始化
$COMPOSE run --rm --no-deps mysql-users-init
mvn -s /home/lam/repo/settings.xml -q -DskipTests -pl iboot-db-init -am package
set -a; . ./.env; set +a
MYSQL_HOST=localhost MYSQL_PORT=3306 MYSQL_USERNAME=iboot_migrator \
  MYSQL_PASSWORD="$MYSQL_MIGRATOR_PASSWORD" IBOOT_DB_NAME=iboot MYSQL_TLS_ENABLED=true \
  JAVA_TOOL_OPTIONS="-Djavax.net.ssl.trustStore=$PWD/docker/certs/truststore.p12 -Djavax.net.ssl.trustStorePassword=changeit -Djavax.net.ssl.trustStoreType=PKCS12" \
  java -jar iboot-db-init/target/iboot-db-init-1.0.0-exec.jar
$COMPOSE run --rm --no-deps mysql-grants-init
$COMPOSE --profile platform run --rm --no-deps nacos-init
$COMPOSE run --rm --no-deps es-users-init
$COMPOSE run --rm --no-deps silo-init
$COMPOSE run --rm --no-deps rocketmq-acl-init
bash scripts/sentinel-init.sh
```

若 `.env` 中 `IBOOT_AI_GRAPH_ENABLED=true`，再启动 Neo4j：`$COMPOSE --profile graph up -d neo4j`。
集中日志 Kafka 在本基线中关闭（`IBOOT_LOGGING_KAFKA_ENABLED=false`）。

`dev-init.sh` 默认启用 SPIRE SVID；Kind 中的 Pod 使用 `docker/certs/runtime/services/*.pem`（mkcert 链），
宿主机服务使用 SVID 时双方仍能互相校验，因为两侧信任库都包含本地 CA 与 SPIRE CA。若宿主机进程改为
`IBOOT_SVID_ENABLED=false`，同样使用这套 PEM 证书。

## 3. 目录结构

```text
k8s/
  helmfile.yaml              # 全栈发布入口（11 个 release，按依赖顺序）
  charts/
    iboot-common/            # library chart：标签与命名模板
    iboot-service/           # 通用服务 chart：Deployment/Service/ConfigMap/Secret/Ingress/NetworkPolicy/PDB/HPA
  values/
    common.yaml              # 公共非敏感 env（宿主中间件地址、集群内 auth 公钥集、TLS 等）
    system.yaml gateway.yaml auth.yaml ai.yaml file.yaml notify.yaml job.yaml workflow.yaml monitor.yaml ops.yaml portal.yaml
    secrets.example.yaml     # 凭据占位符（不含真实口令）
    secrets.local.yaml       # 由脚本生成，已 gitignore
  kind/
    kind-config.yaml         # Kind 配置模板（extraMounts / extraPortMappings / disableDefaultCNI）
    .generated-config.yaml   # 脚本替换 __REPO_ROOT__ 后的实际配置（gitignore）
    generated-values.yaml    # 宿主访问通道与网段（gitignore）
    generated-images.yaml    # 本次构建的镜像 tag（gitignore）
    .auth-jwk.json           # 认证签名密钥（首次生成，gitignore）
    addons/monitoring/       # 集群内 Prometheus、Prometheus Adapter 与自定义指标 API 清单

scripts/
  kind-cluster.sh            # preflight / up / down / status / relay / secrets
  kind-images.sh             # 构建并装载全部服务与门户镜像
  kind-load-test.sh          # C6 本地弹性验证压测脚本
```

## 4. 快速开始

```bash
# 1. 前置检查（首次会拉取 kindest/node）
bash scripts/kind-cluster.sh preflight

# 2. 创建集群并安装 Calico、ingress-nginx、metrics-server、Prometheus、Prometheus Adapter、local-path 与宿主访问通道
bash scripts/kind-cluster.sh up

# 3. 按服务生成凭据与认证签名 JWK（首次生成 k8s/kind/.auth-jwk.json）
bash scripts/kind-cluster.sh secrets

# 4. 构建并装载全部后端服务与门户镜像（同一 tag，含 git 短 SHA）
bash scripts/kind-images.sh

# 5. 全栈发布
helmfile -f k8s/helmfile.yaml sync
```

发布后查看状态：

```bash
kubectl -n iboot-dev get pods,svc,ingress
bash scripts/kind-cluster.sh status
```

## 5. 访问与验证

### 5.1 门户入口（Ingress HTTPS + mTLS）

Ingress 在宿主机 `127.0.0.1:8443` 暴露，使用本地 CA 签发的门户证书终止 TLS，并以 HTTPS 回源到
`iboot-portal:443`（Service 端口，容器监听 `8443`；校验门户证书）；门户 nginx 再以门户客户端证书代理到网关、系统与运维控制台：

```bash
# 门户静态页面
curl --cacert docker/certs/runtime/ca/rootCA.pem \
     https://localhost:8443/

# 经门户访问网关/系统 API（无令牌预期返回 401，而非 502/连不上）
curl -sS -o /dev/null -w '%{http_code}\n' \
     --cacert docker/certs/runtime/ca/rootCA.pem \
     https://localhost:8443/iboot/api/auth/scope
```

完整登录链路可用 `iboot-cli` 指向 `https://localhost:8443`（门户唯一入口）完成 OAuth 登录后调用业务接口。

### 5.2 宿主中间件连通

`scripts/kind-cluster.sh up` 会探测宿主访问通道并写入 `k8s/kind/generated-values.yaml`：

- **Docker Desktop**：从 kind 节点解析 `host.docker.internal`（通常是 `192.168.65.254`），Pod 经
  `hostAliases` 指向该地址，不需要 relay；
- **原生 Docker**：节点无法解析 `host.docker.internal` 时，读取 kind 网桥网关并启动
  `scripts/host-loopback-relay.py`（只绑定网桥网关）。

所有服务通过 `/certs` 下的服务证书与信任库连接宿主机 MySQL、Redis、Nacos、ES、Silo、RocketMQ TLS、
Seata、OPA 与 Tempo；`JWT_JWK_SET_URI` 指向集群内 `https://iboot-auth:8083/oauth2/jwks`。

### 5.3 认证签名密钥

`bash scripts/kind-cluster.sh secrets` 首次运行时生成 RSA JWK 并写入 `k8s/kind/.auth-jwk.json`，后续复用；
该文件以只读 Secret 卷挂载到两个 `iboot-auth` 副本的 `/app/keys/iboot-auth-jwk.json`。删除任一认证 Pod 或
滚动升级后 `kid` 保持不变；需要轮换时删除该文件后重新执行 `secrets` 并同步。

```bash
kubectl -n iboot-dev port-forward svc/iboot-auth 18083:8083 >/tmp/kind-auth-pf.log 2>&1 &
PF=$!; sleep 2
curl -sS --cacert docker/certs/runtime/ca/rootCA.pem \
  --cert docker/certs/runtime/portal.pem --key docker/certs/runtime/portal-key.pem \
  https://127.0.0.1:18083/oauth2/jwks | jq -r '.keys[].kid'
kill $PF
```

## 6. 验收演练

```bash
# 幂等：连续两次同步，第二次 Pod UID 不变
helmfile -f k8s/helmfile.yaml sync
kubectl -n iboot-dev get pods -o jsonpath='{range .items[*]}{.metadata.name}{" "}{.metadata.uid}{"\n"}{end}'
helmfile -f k8s/helmfile.yaml sync

# 滚动升级零 5xx（入口链）：持续请求门户，同时用新 tag 重建镜像并发布
while true; do curl -s -o /dev/null -w '%{http_code}\n' \
  --cacert docker/certs/runtime/ca/rootCA.pem \
  https://localhost:8443/; sleep 0.2; done
IBOOT_KIND_IMAGE_TAG=kind-"$(git rev-parse --short HEAD)-2" bash scripts/kind-images.sh
helmfile -f k8s/helmfile.yaml sync

# 自愈与认证密钥一致：读取 JWKS kid，删除认证 Pod 后重建再读，kid 不变
kubectl -n iboot-dev port-forward svc/iboot-auth 18083:8083 >/tmp/kind-auth-pf.log 2>&1 &
PF=$!; sleep 2
curl -sS --cacert docker/certs/runtime/ca/rootCA.pem \
  --cert docker/certs/runtime/portal.pem --key docker/certs/runtime/portal-key.pem \
  https://127.0.0.1:18083/oauth2/jwks | jq -r '.keys[].kid'
kill $PF
kubectl -n iboot-dev delete pod -l app.kubernetes.io/name=iboot-auth --wait=false

# NetworkPolicy：无放行标签的 Pod 不能访问系统服务，网关标签 Pod 可以
SYS_IP=$(kubectl -n iboot-dev get svc iboot-system -o jsonpath='{.spec.clusterIP}')
kubectl -n iboot-dev run np-test --rm -i --restart=Never --image=busybox:latest \
  --image-pull-policy=IfNotPresent --command -- sh -c "nc -z -w 5 $SYS_IP 8080; echo rc=\$?"
kubectl -n iboot-dev run np-gw-test --rm -i --restart=Never \
  --labels app.kubernetes.io/name=iboot-gateway,app.kubernetes.io/instance=iboot-gateway \
  --image=busybox:latest --image-pull-policy=IfNotPresent --command -- sh -c "nc -z -w 5 $SYS_IP 8080; echo rc=\$?"
```

宿主机监听面检查：

```bash
ss -ltn | grep -E ':(3306|6379|8848|9200|9000|18081|8181|8443)\b'
```

除既有门户 `80/443` 与新增的 `127.0.0.1:8443` 外，不新增对外端口；中间件仍只绑定 `127.0.0.1`。

## 7. 弹性验证（C6 本地）

本地验收覆盖 C6 的 CPU 与 QPS 自定义指标两个弹性维度：入口链 HPA 同时按 CPU 与每 Pod 请求速率扩缩容、PDB 驱逐保护，以及基于实测数据的资源配额调优。集群内 Prometheus 与 Prometheus Adapter 的安装、mTLS 抓取与指标规则见第 8 节“监控组件”；云上 ECI/ASK 与成本账单观测不在本地范围内。

### 7.1 前置条件

- 宿主机中间件与 Kind 全栈已按第 2、4 节启动并全部就绪，`metrics-server` 可用且 `kubectl -n iboot-dev top pods` 有数据。
- `kubectl -n monitoring get pods` 中 Prometheus 与 Prometheus Adapter 均为 Running，`kubectl get apiservice v1beta1.custom.metrics.k8s.io` 为 `Available=True`；
  `kubectl get --raw "/api/v1/namespaces/monitoring/services/prometheus:9090/proxy/api/v1/targets"` 显示 `iboot-gateway`、`iboot-system`、`iboot-auth` 的 Pod 抓取目标全部 `up`（mTLS）。
- `kubectl -n iboot-dev get hpa` 对 `iboot-gateway` 与 `iboot-system` 同时显示 CPU 百分比与 `http_requests_per_second` 目标（空闲时 QPS 可为 0 或刚启动时的 `<unknown>`，产生业务流量后出现数值）；`iboot-portal` 与 `iboot-auth` 只显示 CPU。
- 入口链 `iboot-portal`、`iboot-gateway`、`iboot-system`、`iboot-auth` 启用 HPA（`iboot-portal` 为 2→3，其余为 2→4），
  单副本服务 `iboot-ai`、`iboot-file`、`iboot-notify`、`iboot-job`、`iboot-workflow`、`iboot-monitor`、`iboot-ops` 不启用 HPA。

### 7.2 压测与 HPA 扩缩容

`scripts/kind-load-test.sh` 使用宿主机 Python 3 标准库并发访问 HTTPS 业务接口，必须用本地 CA 校验；默认复用
`regress/lib.sh` 的授权码 + PKCE 登录（登录失败自动重试），支持 `--duration`、`--concurrency`、`--path`、
`--entry`、`--cacert`、`--token`。默认入口为 `https://localhost:8443`，路径为 `/iboot/api/user/list`。

```bash
# 基线
kubectl -n iboot-dev get hpa
kubectl -n iboot-dev top pods

# 300 秒压测（并发 16 可触发扩容且不产生传输错误）
bash scripts/kind-load-test.sh --duration 300 --concurrency 16 --path /iboot/api/user/list

# 另开终端观察
kubectl -n iboot-dev get hpa -w
kubectl -n iboot-dev top pods
```

本机实测（CPU + QPS 自定义指标联合验收，2026-12-27，并发 16，300 秒，监控组件运行中）：

- 压测结果：`requests=9739`、`2xx=9739`、`non2xx=0`、`errors=0`、`rps=32.44`，p50/p95/p99 = `415.06 / 1009.16 / 1383.67 ms`，退出码 0。
- 扩容：压测开始于 `08:57:26 UTC`，`iboot-gateway`/`iboot-system` 新 Pod 分别于 `08:57:55`/`08:57:52` 创建（约 26–29 秒），两者从 2 副本扩到 4 副本；`iboot-portal` 的 CPU HPA 随后扩到 3 副本，`iboot-auth` 保持 2 副本；新 Pod 通过就绪探针后接收流量，扩容期间没有 401 或非 2xx。
- QPS 指标：负载期间 `http_requests_per_second` 每 Pod 峰值 `iboot-gateway` 为 11.04–11.73 rps、`iboot-system` 为 8.64–15.87 rps；HPA 快照分别显示 gateway `8541m/8`、system `9671m/8`（平均每 Pod 目标 8），同时 CPU 为 `116%/70%` 与 `156%/70%`（峰值约 11.3 QPS/8）。
- 资源：负载期间 `top pods` 单 Pod CPU 峰值 `iboot-gateway` 734m、`iboot-system` 1858m（limits 分别为 1 与 2 核），内存峰值 404Mi/1009Mi，未触发限流或传输错误。
- 缩容：负载停止后约 5 分 43 秒（实测从 09:02:26 到 09:08:09 UTC），`iboot-gateway` 与 `iboot-system` 回到 2 副本，`iboot-portal` 同步回到 2 副本，全部 Pod 就绪，入口 `/` 与 `/iboot/api/**` 均返回 200。
- 冷启动：新扩容 Pod 的首次并发验签等待 `iboot-kernel` 的 JWKS 首次回源完成（`JwkSetProvider` 同步刷新），扩容期间无 401。

### 7.3 Prometheus 与 QPS 自定义指标验证

`k8s/kind/addons/monitoring/` 中的清单由 `kind-cluster.sh up` 安装到 `monitoring` 命名空间。Prometheus 每 5 秒通过 EndpointSlice 发现三个入口链服务 Pod 的 HTTPS `/actuator/prometheus`，使用 `/certs/clients/prometheus.pem` 客户端证书并只保留业务请求计数；Prometheus Adapter 将 `http_server_requests_seconds_count` 的 1 分钟速率映射为按 Pod 的 `http_requests_per_second`。

```bash
# 监控组件与抓取目标（三个服务各 2 个 Pod，全部应为 up）
kubectl -n monitoring get pods,deploy,svc
kubectl get apiservice v1beta1.custom.metrics.k8s.io
kubectl get --raw "/api/v1/namespaces/monitoring/services/prometheus:9090/proxy/api/v1/targets" \
  | jq -r '.data.activeTargets[] | "\(.labels.job)\t\(.labels.pod)\t\(.health)"'

# 有业务流量时查询按 Pod QPS（Prometheus 数值格式，如 8541m = 8.541）
kubectl get --raw "/apis/custom.metrics.k8s.io/v1beta1/namespaces/iboot-dev/pods/*/http_requests_per_second" \
  | jq '.items[] | {pod: .describedObject.name, qps: .value}'

# HPA 的 spec.metrics 与 status.currentMetrics 同时包含 cpu 与 http_requests_per_second
kubectl -n iboot-dev get hpa iboot-gateway iboot-system
kubectl -n iboot-dev describe hpa iboot-gateway iboot-system
```

`http_requests_per_second` 随业务流量变化，无流量时为 0；Prometheus/Adapter 异常时 APIService 不再 Available 或 HPA 中对应指标显示 `<unknown>`，不会被当作 0 成功验收。

### 7.4 资源配额实测与调优

负载期间 `kubectl top pods` 峰值与调优结论如下（稳态为 3 次采样的区间）：

| 服务 | 稳态 CPU / 内存 | 负载峰值 CPU / 内存 | 调优前 requests / limits | 调优后 requests / limits | 依据 |
|---|---|---|---|---|---|
| `iboot-gateway` | 8–17m / 311–318Mi | 499m / 403Mi | CPU 250m / 500m；内存 512Mi / 1Gi | CPU 250m / 1；内存 512Mi / 1Gi | 峰值贴住 500m 上限；提高到 CPU 1 消除限流，requests 不变以保持 HPA 阈值 |
| `iboot-system` | 40–56m / 579–584Mi | 998m / 759Mi | CPU 500m / 1；内存 1Gi / 2Gi | CPU 500m / 2；内存 1Gi / 2Gi | 峰值贴住 1 核上限并出现客户端超时；提高到 CPU 2 消除限流，内存 request 覆盖峰值，limits 覆盖 JVM 堆与堆外余量 |
| `iboot-auth` | 6–10m / 367–376Mi | 45m / 418Mi | CPU 250m / 500m；内存 512Mi / 1Gi | 不变 | 未触发 HPA，现有配额覆盖稳态与峰值 |
| `iboot-portal` | 5–9m / 3Mi | 90m / 13Mi | CPU 100m / 500m；内存 128Mi / 512Mi | 不变 | HPA 可正常触发，资源余量充足 |

节点可分配 8 CPU 与 24613900Ki 内存；调优前后 requests 不变（CPU 5500m、内存 8978Mi），因此扩容到最大副本数仍可调度。

压测对比（并发 16，300 秒）：

| 指标 | 调优前 | 调优后 |
|---|---|---|
| 请求 / 2xx / 非 2xx / 传输错误 | 9005 / 9001 / 0 / 4 TimeoutError | 10918 / 10918 / 0 / 0 |
| 吞吐（rps） | 29.98 | 36.38 |
| p50 / p95 / p99（ms） | 425.85 / 1057.01 / 1445.75 | 370.82 / 909.19 / 1216.80 |

上表为资源调优阶段的 CPU 压测对比；引入集群内 Prometheus/Prometheus Adapter 与 QPS 自定义指标后的联合验收为 9739 请求全部 2xx、32.44 rps（见 7.2）。

### 7.5 PDB 驱逐演练

```bash
# 演练前确认网关 2 副本且 PDB 允许 1 个中断
kubectl -n iboot-dev get pdb iboot-gateway

# 另开终端持续探测入口
while true; do curl -sS -o /dev/null -w '%{http_code}\n' \
  --cacert docker/certs/runtime/ca/rootCA.pem https://localhost:8443/; sleep 0.5; done

# 仅驱逐网关 Pod，超时后因 PDB 阻止而返回非零
kubectl drain iboot-control-plane --pod-selector=app.kubernetes.io/name=iboot-gateway \
  --ignore-daemonsets --delete-emptydir-data --timeout=60s
kubectl -n iboot-dev get pdb iboot-gateway

# 恢复节点调度并等待网关回到 2 个就绪副本
kubectl uncordon iboot-control-plane
```

预期与实测：drain 驱逐一个网关 Pod 后，因 `minAvailable: 1` 阻止第二个 Pod 被驱逐并以非零退出；期间
`iboot-gateway` 保持 1 个就绪副本、`ALLOWED DISRUPTIONS` 为 0，入口探测全部 2xx（实测 69 次）；`uncordon` 后网关
恢复到 2 个就绪副本、`ALLOWED DISRUPTIONS` 回到 1，其余服务无重启、业务接口返回 200。

### 7.6 本地边界

- 本地同时验证 CPU 与 QPS 自定义指标 HPA：QPS 指标只对 `iboot-gateway`、`iboot-system` 启用；`iboot-portal` 无 Actuator 指标、`iboot-auth` 保持仅 CPU，单副本服务不启用 HPA。
- 云上 ECI/ASK、成本与账单观测（R5）不在本地范围；本地 HPA 最大副本数为 `iboot-portal` 3、其余入口链服务 4。
- 并发 32 会在单 Pod CPU limit 下产生超时，本地验收使用并发 16；修改 CPU requests 会改变 HPA 阈值，需复测。
- 单节点 Kind 不覆盖节点级故障与多节点调度。
- 集群内 Prometheus/Prometheus Adapter 为单副本并使用 `emptyDir`（保留 6 小时），`kind-cluster.sh down` 会随集群一起删除，不保留历史指标，也不覆盖云上托管可观测与成本看板。

## 8. 配置说明

- **公共配置**：`k8s/values/common.yaml` 提供宿主中间件地址、集群内公钥集、OPA/Tempo、TLS 等公共 env；
  每个服务 values 覆盖自己的端口、镜像、资源、副本与 Java/TLS 参数。
- **凭据**：`scripts/kind-cluster.sh secrets` 从 `.env` 按服务生成 `systemSecrets`…`opsSecrets` 与 `authFiles`，
  写入 `k8s/values/secrets.local.yaml`（已 gitignore）；仓库内只保留 `secrets.example.yaml` 占位符。
- **宿主通道**：`k8s/kind/generated-values.yaml` 由 `up`/`relay` 生成，提供 `hostGateway`、
  `hostAccessMode` 与 `kindNodeCidr`。
- **镜像 tag**：`scripts/kind-images.sh` 写入 `k8s/kind/generated-images.yaml`；`image.tag` 为空时使用该 tag。
- **门户入口**：Ingress 资源由 `iboot-portal` release 创建，`proxy-ssl-name` 使用 `localhost`（门户证书 SAN
  含 `localhost`）；门户容器以 UID/GID 999 非 root 运行并监听 `8080`/`8443`，Service `443` 转发到容器 `8443`；网关 release 关闭 Ingress。
- **NetworkPolicy**：`iboot-default-deny` 默认拒绝命名空间入站/出站；各服务按调用边最小放行：
  Ingress→门户；门户→网关/系统/ops；网关→全部业务服务；各服务→认证（公钥集/令牌交换）；
  `ai`→系统/调度/工作流/监控；`file`→系统；`job`→系统/ai；`workflow`→系统/ai；`monitor`→系统；
  各服务实际使用的宿主机中间件端口；`monitoring` 命名空间→网关/系统/认证的指标端口（仅 `monitoring`
  命名空间内，Prometheus 抓取与 Adapter 通信另有最小放行）。
- **监控组件**：`scripts/kind-cluster.sh up` 在 `monitoring` 命名空间安装单副本 Prometheus 与 Prometheus
  Adapter（均非 root、无公开入口、有限资源，Prometheus 使用 `emptyDir` 与 6 小时保留）。Prometheus 以
  `hostPath /certs` 只读挂载本地 CA 与 `clients/prometheus.pem` 客户端证书，通过 mTLS 抓取 `iboot-gateway`、
  `iboot-system` 与 `iboot-auth` 的 `/actuator/prometheus`；Adapter 暴露 `custom.metrics.k8s.io/
  v1beta1` 的按 Pod 指标 `http_requests_per_second`，供 QPS HPA 使用。
- **HPA/PDB**：入口与登录链（门户、网关、系统、认证）双副本并启用 PDB/HPA；单副本服务关闭 PDB/HPA。

## 9. 清理与回滚

```bash
bash scripts/kind-cluster.sh down
```

`down` 只删除 Kind 集群、停止 relay 并清理 `k8s/` 下的生成物（Kind 配置、宿主通道 values、镜像 tag、
`secrets.local.yaml` 与 `.auth-jwk.json`）；Compose 容器、数据卷与 `docker/certs/` 不受影响。再次发布前
需要重新执行 `secrets` 与 `images`。

## 10. 排障

| 现象 | 处理 |
|---|---|
| `preflight` 报无法获取 `kindest/node` | 修复 Docker Desktop 代理，或配置 `registry-mirrors` 后重启 Docker Desktop |
| 节点内 crictl 拉取报 `proxyconnect ... 127.0.0.1` | 节点继承了不可达的回环代理；本方案所有镜像都经宿主机预载，无需节点拉取 |
| `helmfile sync` 卡在 Pod 就绪 | `kubectl -n iboot-dev describe pod <pod>` 查看镜像、挂载与探针；确认 `docker/certs/runtime` 已生成 |
| 服务连不上 MySQL/Nacos/ES/Silo/RocketMQ | 查看 `k8s/kind/generated-values.yaml` 的 `hostGateway`，确认对应宿主机中间件已启动且只监听回环 |
| 门户返回 502 | 确认网关/系统/ops Pod 就绪且门户日志显示上游主机名可解析；检查 `iboot-ingress-client-tls` |
| 认证 Pod 报签名密钥失败 | 确认 `secrets` 已生成 `.auth-jwk.json` 且 `iboot-auth-files` Secret 存在 |
| 服务被 NetworkPolicy 拒绝 | 对照第 8 节边表检查 `ingressSources`/`egressTargets`/`hostPorts` |
| `kind load docker-image` 报 `content digest ... not found` | 脚本已改用 `docker save` + `ctr images import` 规避多平台 manifest 问题 |
| 拉取 Prometheus Adapter 镜像失败 | 宿主机需要访问 `registry.k8s.io`；启用网络代理或配置 `registry-mirrors` 后重跑 `kind-cluster.sh up` |
| `monitoring` Pod 未就绪或 `custom.metrics.k8s.io` 不可用 | `kubectl -n monitoring get pods,deploy`、`kubectl describe apiservice v1beta1.custom.metrics.k8s.io` 与 `kubectl -n monitoring logs deploy/prometheus-adapter` 定位；确认 `/certs/clients/prometheus.pem` 存在且已预载镜像 |
| Prometheus 抓取目标为 DOWN | 检查 `monitoring` 命名空间 NetworkPolicy、目标服务 Pod 是否就绪，以及 `prometheus` 客户端证书与服务授权日志（`/actuator/**` 仅允许 `prometheus` 等调用方） |

## 11. 已知边界

- 仅支持单节点 Kind；节点级故障演练与云上弹性不在本地范围。
- 中间件仍在宿主机，`host.docker.internal` 在 Docker Desktop 下依赖平台转发；原生 Docker 才使用 relay。
- 入口链与登录链双副本保证滚动升级零 5xx；单副本业务服务升级期间可能短暂不可用。
- 所有运行期镜像（含门户）以 UID/GID 999 非 root 运行；门户容器只监听 `8080`/`8443`，由 Compose 或 Service 映射到对外 `80`/`443`。
- 证书与认证签名密钥轮换后需要滚动重启相关服务使新证书/密钥生效。
