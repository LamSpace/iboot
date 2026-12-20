# 33-本地 Kind 与 Helm 部署

> 语言：[中文](<./33-本地 Kind 与 Helm 部署.md>) · [English](../en/33-local-kind-helm-deployment.md)

> 适用：在本地 Docker 上验证 Cloud Native 的 C2/C3 基线——用 Kind 拉起 Kubernetes 集群、用 Helmfile 发布
> 全部业务服务、网关、运维控制台与门户，验证滚动升级、Pod 自愈、NetworkPolicy、门户唯一入口与 Ingress mTLS。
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

`bash scripts/kind-cluster.sh preflight` 会检查以上工具、证书目录与 `kindest/node:v1.37.0` 镜像。

### 2.2 镜像拉取

宿主机必须能拉取 `kindest/node:v1.37.0`；若无法直连 Docker Hub，修复 Docker Desktop 代理或配置
`registry-mirrors`（例如 `https://docker.m.daocloud.io`）。Calico、ingress-nginx、metrics-server 与
local-path-provisioner 的镜像由脚本在宿主机拉取后装载进节点，不依赖节点内 containerd 访问仓库。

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

scripts/
  kind-cluster.sh            # preflight / up / down / status / relay / secrets
  kind-images.sh             # 构建并装载全部服务与门户镜像
```

## 4. 快速开始

```bash
# 1. 前置检查（首次会拉取 kindest/node）
bash scripts/kind-cluster.sh preflight

# 2. 创建集群并安装 Calico、ingress-nginx、metrics-server、local-path 与宿主访问通道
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
`iboot-portal:443`（校验门户证书）；门户 nginx 再以门户客户端证书代理到网关、系统与运维控制台：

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

## 7. 配置说明

- **公共配置**：`k8s/values/common.yaml` 提供宿主中间件地址、集群内公钥集、OPA/Tempo、TLS 等公共 env；
  每个服务 values 覆盖自己的端口、镜像、资源、副本与 Java/TLS 参数。
- **凭据**：`scripts/kind-cluster.sh secrets` 从 `.env` 按服务生成 `systemSecrets`…`opsSecrets` 与 `authFiles`，
  写入 `k8s/values/secrets.local.yaml`（已 gitignore）；仓库内只保留 `secrets.example.yaml` 占位符。
- **宿主通道**：`k8s/kind/generated-values.yaml` 由 `up`/`relay` 生成，提供 `hostGateway`、
  `hostAccessMode` 与 `kindNodeCidr`。
- **镜像 tag**：`scripts/kind-images.sh` 写入 `k8s/kind/generated-images.yaml`；`image.tag` 为空时使用该 tag。
- **门户入口**：Ingress 资源由 `iboot-portal` release 创建，`proxy-ssl-name` 使用 `localhost`（门户证书 SAN
  含 `localhost`）；网关 release 关闭 Ingress。
- **NetworkPolicy**：`iboot-default-deny` 默认拒绝命名空间入站/出站；各服务按调用边最小放行：
  Ingress→门户；门户→网关/系统/ops；网关→全部业务服务；各服务→认证（公钥集/令牌交换）；
  `ai`→系统/调度/工作流/监控；`file`→系统；`job`→系统/ai；`workflow`→系统/ai；`monitor`→系统；
  以及各服务实际使用的宿主机中间件端口。
- **HPA/PDB**：入口与登录链（门户、网关、系统、认证）双副本并启用 PDB/HPA；单副本服务关闭 PDB/HPA。

## 8. 清理与回滚

```bash
bash scripts/kind-cluster.sh down
```

`down` 只删除 Kind 集群、停止 relay 并清理 `k8s/` 下的生成物（Kind 配置、宿主通道 values、镜像 tag、
`secrets.local.yaml` 与 `.auth-jwk.json`）；Compose 容器、数据卷与 `docker/certs/` 不受影响。再次发布前
需要重新执行 `secrets` 与 `images`。

## 9. 排障

| 现象 | 处理 |
|---|---|
| `preflight` 报无法获取 `kindest/node` | 修复 Docker Desktop 代理，或配置 `registry-mirrors` 后重启 Docker Desktop |
| 节点内 crictl 拉取报 `proxyconnect ... 127.0.0.1` | 节点继承了不可达的回环代理；本方案所有镜像都经宿主机预载，无需节点拉取 |
| `helmfile sync` 卡在 Pod 就绪 | `kubectl -n iboot-dev describe pod <pod>` 查看镜像、挂载与探针；确认 `docker/certs/runtime` 已生成 |
| 服务连不上 MySQL/Nacos/ES/Silo/RocketMQ | 查看 `k8s/kind/generated-values.yaml` 的 `hostGateway`，确认对应宿主机中间件已启动且只监听回环 |
| 门户返回 502 | 确认网关/系统/ops Pod 就绪且门户日志显示上游主机名可解析；检查 `iboot-ingress-client-tls` |
| 认证 Pod 报签名密钥失败 | 确认 `secrets` 已生成 `.auth-jwk.json` 且 `iboot-auth-files` Secret 存在 |
| 服务被 NetworkPolicy 拒绝 | 对照第 7 节边表检查 `ingressSources`/`egressTargets`/`hostPorts` |
| `kind load docker-image` 报 `content digest ... not found` | 脚本已改用 `docker save` + `ctr images import` 规避多平台 manifest 问题 |

## 10. 已知边界

- 仅支持单节点 Kind；节点级故障演练留给 C4/C6。
- 中间件仍在宿主机，`host.docker.internal` 在 Docker Desktop 下依赖平台转发；原生 Docker 才使用 relay。
- 入口链与登录链双副本保证滚动升级零 5xx；单副本业务服务升级期间可能短暂不可用。
- 门户镜像的 nginx 主进程以 root 运行（镜像默认）；仅门户覆盖 `podSecurityContext`，其余服务保持非 root。
- 证书与认证签名密钥轮换后需要滚动重启相关服务使新证书/密钥生效。
