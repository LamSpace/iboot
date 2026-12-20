# Tasks

## 1. Chart 与脚本能力扩展

- [x] 1.1 扩展 `k8s/charts/iboot-service`：支持覆盖 `podSecurityContext`、自定义探针、`extraHostPathMounts`、`secretFileVolumes`、`ingress.backendName`/`annotations` 以及 `pdb.enabled`/`hpa.enabled`；运行 `helm template` 渲染现有 gateway/system 与样本 portal/auth values，确认默认输出不回归
- [x] 1.2 扩展 `scripts/kind-images.sh`：默认构建并装载全部 10 个后端模块（`Dockerfile.backend`）与门户（`iboot-portal/Dockerfile`，`VITE_OIDC_ISSUER=https://localhost`），写入 `generated-images.yaml` 全部映射；运行 `bash -n` 与 `bash scripts/kind-images.sh iboot-nope`，确认语法正确且未知模块报错包含模块名
- [x] 1.3 扩展 `scripts/kind-cluster.sh secrets`：按服务生成 `systemSecrets`/`gatewaySecrets`/`authSecrets`/`aiSecrets`/`fileSecrets`/`notifySecrets`/`jobSecrets`/`workflowSecrets`/`monitorSecrets`/`opsSecrets`；首次生成认证 RSA JWK 到 `k8s/kind/.auth-jwk.json` 并写为 `authJwk`，加入 `.gitignore`；运行 `secrets` 两次确认 JWK 复用且 `git check-ignore` 命中，`git grep` 无真实口令
- [x] 1.4 更新 `scripts/README.md` 与 `scripts/README.en.md` 的 `kind-cluster.sh`/`kind-images.sh` 说明；运行 `bash scripts/check-docs-i18n.sh` 通过

## 2. 全栈 Values、路由与网络策略

- [x] 2.1 新增 `k8s/values/` 下 `auth.yaml`、`ai.yaml`、`file.yaml`、`notify.yaml`、`job.yaml`、`workflow.yaml`、`monitor.yaml`、`ops.yaml`：各自镜像、端口、副本（auth 2，其余 1）、资源、公共 env（宿主中间件地址、TLS 与 JWKS 指向集群内 `iboot-auth`）、`secretsKey` 与宿主中间件放行端口；运行 `helm template` 逐个渲染通过
- [x] 2.2 新增 `k8s/values/portal.yaml`：镜像 `iboot-portal`、容器/Service 端口 443、2 副本、`podSecurityContext` 覆盖、证书 hostPath 挂载、`curl` 就绪探针、启用 Ingress（`proxy-ssl-name: localhost`、回源 HTTPS 与本地 CA）与门户到网关/系统/ops 的 NetworkPolicy；运行 `helm template iboot-portal` 确认 Ingress、Deployment、Service 与 NetworkPolicy 正确
- [x] 2.3 更新 `k8s/values/gateway.yaml` 与 `system.yaml`：网关关闭自身 Ingress，8 个 `IBOOT_*_URI` 改为 `https://iboot-<service>:<port>`；系统 `JWT_JWK_SET_URI` 改为 `https://iboot-auth:8083/oauth2/jwks`；网关/系统 NetworkPolicy 按边表放行到各服务与 `iboot-auth`；运行 `helm template` 确认无 `host.docker.internal:808x` 业务路由
- [x] 2.4 更新 `k8s/helmfile.yaml` 为 11 个 release 并声明依赖顺序（`iboot-system` 最先，其余业务服务与 ops 依赖它，`iboot-gateway` 在后，`iboot-portal` 依赖网关/系统/ops）；运行 `helmfile -f k8s/helmfile.yaml template`，确认 11 个 release 全部渲染且 image tag 来自 `generated-images.yaml`
- [x] 2.5 按 D6 边表为每个服务配置并渲染 NetworkPolicy（含门户、网关、系统、认证、AI、文件、通知、调度、工作流、监控、ops 与默认拒绝）；`helmfile template | kubectl apply --dry-run=client -f -` 通过，确认每个服务只有声明过的入站/出站
- [x] 2.6 更新 `docs/zh|en/33-本地 Kind 与 Helm 部署.md` 的目录、values、全栈 release、门户唯一入口与路由章节；运行 `bash scripts/check-docs-i18n.sh` 通过

## 3. 中间件前置与全栈镜像

- [x] 3.1 按最小前置启动宿主机 Compose 中间件：mysql/redis/nacos/opa/opa-lb/seata-server/tempo/sentinel-dashboard 之外补起 silo、elasticsearch、RocketMQ（namesrv/store-init/broker/proxy/tls/init），执行 `mysql-users-init`、`db-init`、`mysql-grants-init`、`nacos-init`、`es-users-init`、`silo-init`、`rocketmq-acl-init` 与 `sentinel-init.sh`；确认各容器健康且 9200/9000/18081 仅在 `127.0.0.1` 可达
- [x] 3.2 执行 `bash scripts/kind-cluster.sh up`、`secrets` 与 `bash scripts/kind-images.sh`；确认节点 `crictl images` 包含 10 个后端服务与门户的同一 tag
- [x] 3.3 更新 `docs/zh|en/33` 的中间件前置与镜像构建章节（含 Silo/ES/RocketMQ/可选 Neo4j 启动命令与初始化步骤）；运行 `bash scripts/check-docs-i18n.sh` 通过

## 4. 全栈发布与验收

- [x] 4.1 执行 `helmfile -f k8s/helmfile.yaml sync` 发布全部 11 个 release；`kubectl -n iboot-dev get pods` 全部 Ready（入口链各 2 副本，其余 1 副本），各服务日志无启动失败且 health 为 UP
- [x] 4.2 验证门户入口：用本地 CA 访问 `https://localhost:8443/` 返回门户页面；通过门户完成一次登录（CLI 或 OAuth 流程）并携带令牌经 `/iboot/api/**` 访问系统接口成功；`kubectl get ingress` 仅存在门户 Ingress
- [x] 4.3 验证网关集群内路由：网关到 auth/system/ai/file/notify/job/workflow/monitor 的路由均指向集群 Service（模板断言）；至少通过入口验证 auth 登录与 system 业务接口，并确认服务健康端点显示 db/redis/discovery 为 UP
- [x] 4.4 验证认证密钥一致性：两个 `iboot-auth` 副本返回的 JWKS `kid` 一致；删除一个认证 Pod 重建后 `kid` 不变，重启前签发的令牌仍能通过校验
- [x] 4.5 验证入口链滚动升级零 5xx：持续请求门户入口 `/` 与可用的 API 路径期间替换入口链镜像并 `helmfile sync`；统计无非 2xx 响应；单副本服务升级不在此判据内
- [x] 4.6 验证 NetworkPolicy 边表：非调用边（如 `iboot-auth` 访问 `iboot-file`、`iboot-monitor` 访问 `iboot-ai`）连接被拒绝；必要边（Ingress→门户、门户→网关、网关→auth/system、ai→system 内部工具端点、各服务→auth 公钥集）连接建立；各服务访问未声明的宿主端口被拒绝
- [x] 4.7 验证暴露面与清理：宿主机中间件仍只绑定 `127.0.0.1`，新增对外仅 `127.0.0.1:8443`，Docker Desktop 下无 relay；执行 `scripts/kind-cluster.sh down` 后集群与生成物（含 `.auth-jwk.json`）被清理，Compose 容器/数据卷/证书不受影响，`dev-init.sh --status` 正常
- [x] 4.8 更新 `ROADMAP.md`（C3 覆盖范围与 Cloud Native 成熟度改为全服务与门户）与相关文档；运行 `bash scripts/check-docs-i18n.sh` 通过
- [x] 4.9 运行 `openspec validate extend-kind-helm-baseline-to-all-services --strict` 通过；运行 `mvn -s /home/lam/repo/settings.xml -DskipTests install` 确认无代码构建回归

## Workflow follow-up

- 按项目评审要求完成后归档本变更。
- 归档后核对 `openspec/specs/kubernetes-deployment/spec.md` 的修改/新增需求已同步，且 `ROADMAP.md` 链接有效。
