# Proposal

## Why

C1 镜像工程只剩 `iboot-portal` 以 root 运行（为监听 443 与写缓存目录），与其余以 UID 999 运行的后端镜像不一致，也是 `docs/zh/33` 已知边界里的最后一条镜像加固缺口；同时 C5 的 CI 目前只做代码/契约/回归检查，PR 阶段不验证镜像能否构建、镜像是否非 root、Helm chart 与 Helmfile 清单能否干净渲染，问题只能在本地 Kind 或云上发布时才暴露。把这两项本地可验证的部分收口，可在不依赖 ACR/ACK 的前提下补齐镜像与清单门禁。

## What Changes

- `iboot-portal` 镜像改为非 root 运行（UID/GID 999，与后端一致）：Dockerfile 准备缓存/日志目录与 `/tmp` pid 并声明 `USER 999:999`；`nginx.conf` 监听非特权端口 `8080`（HTTP 重定向）与 `8443`（HTTPS），证书与上游代理语义不变。
- **BREAKING**（仅针对直接访问门户容器端口 443 的自定义部署）：门户容器监听端口由 `80/443` 改为 `8080/8443`；Compose 宿主机映射改为 `80:8080`、`443:8443`，Kind 的 portal values 改为 `containerPort: 8443`、Service `443 → 8443`，探针与 NetworkPolicy 随容器端口更新，宿主机公开入口（Compose `80/443`、Kind Ingress `8443`）与门户 Service 端口 `443` 保持不变。
- 移除 `k8s/values/portal.yaml` 的 root `podSecurityContext` 覆盖，门户继承 chart 默认的 `runAsNonRoot: true` 与 UID/GID 999；Compose healthcheck 改探 `https://127.0.0.1:8443/`。
- 新增 GitHub Actions 工作流 `.github/workflows/images-helm.yml`：
  - `helm` 任务：固定版本 `helm v4.3.3` 与 `helmfile v1.9.0`，用占位 values（不含真实凭据）执行 `helm lint` 与 `helmfile -f k8s/helmfile.yaml template`，并断言 11 个 release 的渲染结构、门户 Deployment 非 root/8443、门户 Service `443 → 8443`、唯一 Ingress 指向门户。
  - `images` 任务：构建共享后端 builder、全部后端运行期镜像与门户镜像，并校验每个运行期镜像的实际运行用户不是 root。
- 更新 `docs/zh|en/33`（门户端口、探针、已知边界）、`docs/zh|en/08`（CI 工作流说明）、`ROADMAP.md`（C1/C5 本地部分状态）与双语锁文件。
- 不推 ACR、不部署 ACK、不实现云上回滚演练；这些保持 C1/C5 未完成的云上部分。

## Capabilities

### New Capabilities

- `ci-delivery-gates`: PR 阶段对镜像构建、镜像非 root 运行与 Helm/Helmfile 清单渲染的持续校验门禁。

### Modified Capabilities

- `container-deployment`: 所有运行期镜像（含门户）以非 root 用户运行，容器只监听非特权端口并由 Compose / K8s Service 映射对外端口。

## Impact

- 代码/配置：`iboot-portal/Dockerfile`、`iboot-portal/nginx.conf`、`docker/docker-compose.yml`、`k8s/values/portal.yaml`、`docker/Dockerfile.backend-builder`（可切换构建用 Maven 配置）、新增 `docker/maven/settings-ci.xml` 与 `.github/workflows/images-helm.yml`。
- 文档：`docs/zh|en/33`、`docs/zh|en/08`、`ROADMAP.md`、`docs/en/i18n-lock.json`；`docker/README` 如涉及门户容器端口说明则同步。
- 依赖：CI 使用 GitHub 托管 runner 的 Docker 与固定版本 Helm/Helmfile 下载；不引入新的运行期依赖，不修改后端 Java 代码。
- 回滚：恢复门户镜像 root 运行与 `80/443` 监听、Compose/K8s 端口映射，删除工作流文件并回退文档即可。
