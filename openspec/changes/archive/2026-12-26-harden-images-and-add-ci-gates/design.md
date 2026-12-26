# Design

## Context

- 当前后端与运维控制台运行期镜像已使用 `eclipse-temurin:25.0.5_8-jre`，`docker/Dockerfile.backend` 以 `USER app`（UID/GID 999）运行；`k8s/charts/iboot-service/values.yaml` 默认 `podSecurityContext` 为 `runAsNonRoot: true`、UID/GID/fsGroup 999。
- 门户镜像 `iboot-portal/Dockerfile` 使用 `nginx:1.30.6-alpine3.24`，以 root 运行 nginx 主进程监听 `80/443`；`iboot-portal/nginx.conf` 直接写着 `listen 80` 与 `listen 443 ssl`、默认 pid 与缓存/日志路径位于 root 可写位置。
- `k8s/values/portal.yaml` 覆盖 `podSecurityContext` 为 root（`runAsNonRoot: false`、`runAsUser: 0`），`containerPort` 与 `service.port` 都是 `443`；探针使用 `https://127.0.0.1/`；Ingress 以 `backend-protocol: HTTPS` 指向门户 Service 端口 `443`；NetworkPolicy 的入站端口取 `containerPort`。
- `docker/docker-compose.yml` 的 `iboot-portal` 把宿主机 `80/443` 直接映射到容器 `80/443`，健康检查访问 `https://127.0.0.1/`。
- 现有 GitHub Actions：`docs-i18n.yml` 做文档双语检查；`regress.yml` 的 PR 任务跑路由覆盖、构建、契约与网关测试，没有镜像构建、非 root 校验或 Helm 清单渲染校验。
- `k8s/helmfile.yaml` 通过 5 个 values 文件（含 gitignored 的 `values/secrets.local.yaml`、`kind/generated-values.yaml`、`kind/generated-images.yaml`）发布 11 个 release；`k8s/charts/iboot-service/templates/secret.yaml` 对缺失的 secret map 渲染 `stringData: {}`，因此可用示例/占位 values 做静态渲染；渲染结果共 11 个 Deployment、11 个 Service、1 个 Ingress（门户）、4 个 HPA 与 4 个 PDB（入口链）。

## Goals / Non-Goals

**Goals:**

- 门户镜像与后端一致以 UID/GID 999 非 root 运行，容器只监听非特权端口。
- Compose 与 Kind 对外入口保持不变，Kubernetes 门户由 chart 默认非 root 安全上下文运行。
- PR 阶段自动校验镜像构建与非 root、`helm lint` 与 `helmfile template` 全量渲染及关键结构。

**Non-Goals:**

- 不推送镜像到 ACR、不部署到 ACK、不实现云上发布与回滚演练（C1/C5 云上部分）。
- 不引入新的基础镜像（继续固定 `nginx:1.30.6-alpine3.24`），不修改后端 Java 代码与业务接口。
- 不在 CI 中拉起 Kind 集群或中间件，不运行全栈回归（`regress.yml` 的定时任务保持现状）。
- 不改变宿主机/Ingress 公开端口（Compose `80/443`、Kind Ingress `8443`）与外部门户 URL。

## Decisions

### D1：门户镜像非 root 化与非特权端口

- 在 `iboot-portal/Dockerfile` 运行阶段创建 `app` 组与用户（GID/UID 999），把 `/var/cache/nginx` 与日志目录的属主改为 `app:app`；在 `nginx.conf` 顶层增加 `pid /tmp/nginx.pid;` 并把访问/错误日志显式指向 `/dev/stdout`、`/dev/stderr`；最终镜像使用 `USER 999:999`，`EXPOSE 8080 8443`。
- `nginx.conf` 的两个 `server` 改为 `listen 8080;` 与 `listen 8443 ssl;`；其余静态文件、TLS 证书路径、mTLS 上游代理、路由重写与超时保持不变。
- 不更换为第三方 `nginx-unprivileged` 镜像：复用已验证的官方固定标签镜像，只增加用户与目录准备步骤；`curl` 已存在于该镜像并继续用于健康检查。

### D2：Compose 与 Kubernetes 端口映射

- Compose：`iboot-portal` 的 `ports` 改为 `"80:8080"` 与 `"443:8443"`，健康检查改为 `curl -fsS --cacert /certs/rootCA.pem https://127.0.0.1:8443/ >/dev/null`；宿主机对外仍是 `https://localhost`。
- `k8s/values/portal.yaml`：`containerPort: 8443`，保留 `service.port: 443`（Service 自动 `443 → targetPort 8443`）；删除 root `podSecurityContext` 覆盖，使门户继承 chart 默认 `runAsNonRoot: true`、`runAsUser: 999`、`runAsGroup: 999`、`fsGroup: 999`；三个探针 URL 改为 `https://127.0.0.1:8443/`；Ingress 注解与 `service.port` 不变，NetworkPolicy 与探针端口由 `containerPort` 自动变为 `8443`。
- 证书与 CA 以 hostPath 只读挂载，文件权限为 `644`，UID 999 可读；无需改动证书生成脚本。

### D3：GitHub Actions 工作流 `.github/workflows/images-helm.yml`

- 触发：`pull_request`（带路径过滤：`docker/**`、`iboot-*/**`、`iboot-portal/**`、`k8s/**`、`pom.xml`、`scripts/kind-images.sh`、`.github/workflows/images-helm.yml`）与 `workflow_dispatch`；不触发定时全栈回归。
- 任务一 `helm`（`timeout-minutes: 10`）：
  1. 检出代码，从官方发布地址安装固定版本 `helm v4.3.3` 与 `helmfile v1.9.0`，打印版本确认；
  2. 生成仅供渲染的占位文件：复制 `k8s/values/secrets.example.yaml` 到 `k8s/values/secrets.local.yaml`，写入最小 `k8s/kind/generated-values.yaml`（`hostGateway`、`hostAccessMode`、`kindNodeCidr`）与 `k8s/kind/generated-images.yaml`（`imageTags: {}`）；这些路径已被 `.gitignore` 覆盖且不含真实凭据；
  3. 执行 `helm lint k8s/charts/iboot-service` 与 `helmfile -f k8s/helmfile.yaml template > /tmp/rendered.yaml`；
  4. 用 `python3` + `PyYAML` 断言：共 11 个 Deployment、11 个 Service、仅 1 个 Ingress 且指向 `iboot-portal:443`、4 个 HPA 与 4 个 PDB；门户 Deployment 的 `podSecurityContext` 为 `runAsNonRoot: true`、`runAsUser: 999`，容器端口为 `8443`，全清单不存在 `runAsUser: 0`；门户 Service 为 `port: 443`、`targetPort: 8443`。任一断言失败退出非零并打印失败项。
- 任务二 `images`（`timeout-minutes: 30`）：
  1. 检出代码，通过 `--build-arg MAVEN_SETTINGS=docker/maven/settings-ci.xml` 让 builder 使用 Maven Central，再 `docker build -f docker/Dockerfile.backend-builder -t iboot-backend-builder:local .` 构建一次共享 builder；
  2. 按 `scripts/kind-images.sh` 的模块与端口映射用 `docker/Dockerfile.backend` 构建 10 个后端运行期镜像，再以 `VITE_OIDC_ISSUER=https://localhost` 构建门户镜像，统一打 `ci` tag；
  3. 对每个运行期镜像执行 `docker run --rm --entrypoint sh <image> -c 'test "$(id -u)" -ne 0'`，并额外检查门户镜像声明 `8080/tcp` 与 `8443/tcp`、`nginx.conf` 未监听 `80/443`（基础镜像继承的 `EXPOSE 80` 元数据不影响实际监听）；任一失败指出镜像并以非零退出。
- 工作流不引用任何仓库 Secrets，不访问 ACR；`regress.yml` 与 `docs-i18n.yml` 保持不变。

### D4：文档与路线图

- `docs/zh|en/33`：说明门户容器监听 `8080/8443`、K8s Service `443 → 8443`、门户继承非 root 安全上下文；更新已知边界（删除门户以 root 运行条目，改为所有镜像非 root 与非特权端口说明）；`docs/zh|en/08` 更新门户 nginx 配置/容器端口说明与 GitHub Actions 新增 `images-helm.yml`；`ROADMAP.md` 更新 C1（非 root 全部完成、剩余 ACR）、C5（本地 CI 门禁完成、剩余 ACR/ACK 发布回滚）与 Cloud Native 成熟度。
- 所有改动文档同步更新 `docs/en/i18n-lock.json` 并通过 `bash scripts/check-docs-i18n.sh`。

## Risks / Trade-offs

- **门户启动脚本与目录权限**：nginx 主进程非 root 需要可写 pid/缓存/日志目录 → 显式设置 pid 到 `/tmp`、日志到 `/dev/stdout`/`/dev/stderr`、缓存目录 chown 给 999，并用实际容器运行验证。
- **K8s 探针/NetworkPolicy 端口遗漏**：探针 URL、Service targetPort 与 NetworkPolicy 都依赖 `containerPort` → 统一改为 `8443` 并用 Helm 渲染断言与 Kind 实测覆盖。
- **CI 镜像构建耗时**：共享 builder 首次构建包含全模块 Maven 打包，耗时较长 → `images` 任务设置 30 分钟超时并仅在镜像相关路径变更时触发；`helm` 任务独立快速反馈。
- **占位 values 污染或误提交**：CI 生成的占位文件全部位于 `.gitignore` 路径 → 仅存在于 runner 工作区，用例不写任何真实密钥。
- **Helmfile 渲染依赖本地生成文件**：缺失值文件在 CI 中由占位文件补齐 → 断言渲染结构与当前 11 release 一致，避免静默漏发布。

## Migration Plan

1. 修改门户 Dockerfile 与 `nginx.conf`，构建镜像并验证非 root 运行与 `8443` 健康检查。
2. 更新 Compose 端口映射与健康检查；更新 Kind portal values，渲染并校验清单。
3. 新增 `.github/workflows/images-helm.yml`，本地执行其 helm 校验步骤与镜像构建/非 root 检查。
4. 在本地 Kind 全栈发布并验证门户 Pod 非 root、Ingress 入口与 API 正常。
5. 更新文档、ROADMAP 与双语锁文件，运行文档检查、OpenSpec 校验与 Maven 构建。

回滚：恢复门户 Dockerfile 的 root 运行与 `80/443` 监听、Compose 端口映射与 `k8s/values/portal.yaml` 的 root 覆盖，删除 `.github/workflows/images-helm.yml` 并回退文档。
