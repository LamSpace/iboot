# Tasks

## 1. 门户镜像非 root 化与端口映射

- [x] 1.1 修改 `iboot-portal/Dockerfile` 与 `iboot-portal/nginx.conf`：创建 UID/GID 999 的 `app` 用户并 chown `/var/cache/nginx`、日志目录，nginx 主配置使用 `pid /tmp/nginx.pid`、日志输出到 `/dev/stdout` 与 `/dev/stderr`、监听 `8080`（HTTP 重定向）与 `8443`（HTTPS），镜像使用 `USER 999:999` 且 `EXPOSE 8080 8443`；执行 `docker build -f iboot-portal/Dockerfile -t iboot-portal:nonroot-test iboot-portal`，用 `docker run --rm --entrypoint sh iboot-portal:nonroot-test -c 'id -u; id -g'` 确认输出 `999`，确认镜像声明 `8080/8443` 且 nginx.conf 只监听 `8080`/`8443`（基础镜像继承的 `EXPOSE 80` 元数据不影响实际监听）
- [x] 1.2 更新 `docker/docker-compose.yml` 的 `iboot-portal`：端口映射改为 `80:8080` 与 `443:8443`，健康检查改为访问 `https://127.0.0.1:8443/`；运行 `docker compose --env-file .env -f docker/docker-compose.yml config` 确认映射为 `published: 80 → target: 8080` 与 `443 → 8443` 且健康检查 URL 正确
- [x] 1.3 更新 `k8s/values/portal.yaml`：`containerPort: 8443`（保留 `service.port: 443`），删除 root `podSecurityContext` 覆盖，三个探针改为 `https://127.0.0.1:8443/`；用 `helm template` 渲染门户 release，确认 Deployment 的 `podSecurityContext` 为 `runAsNonRoot: true` / `runAsUser: 999`、`containerPort: 8443`、探针指向 `8443`，Service 为 `port: 443`/`targetPort: 8443`，Ingress 后端端口仍为 `443`，NetworkPolicy 端口为 `8443` 且全清单无 `runAsUser: 0`
- [x] 1.4 更新 `docs/zh/33-本地 Kind 与 Helm 部署.md` 与 `docs/en/33-local-kind-helm-deployment.md` 中门户容器端口、Service `443 → 8443`、非 root 安全上下文与已知边界条目；运行 `bash scripts/check-docs-i18n.sh` 通过（必要时 `--update-hashes`）

## 2. GitHub Actions 交付门禁

- [x] 2.1 新增 `.github/workflows/images-helm.yml` 的 `helm` 任务：`pull_request`（路径过滤镜像/k8s/工作流文件）与 `workflow_dispatch` 触发；安装固定版本 Helm `v4.3.3` 与 Helmfile `v1.9.0`；复制 `secrets.example.yaml` 为 `secrets.local.yaml` 并写入占位 `generated-values.yaml`/`generated-images.yaml`；执行 `helm lint k8s/charts/iboot-service` 与 `helmfile -f k8s/helmfile.yaml template`，用 Python + PyYAML 断言 11 个 Deployment、11 个 Service、1 个门户 Ingress、4 个 HPA、4 个 PDB、门户非 root/8443/443→8443 且无 `runAsUser: 0`；本地执行相同步骤验证渲染断言通过，并验证 YAML 可被解析
- [x] 2.2 在 `.github/workflows/images-helm.yml` 增加 `images` 任务：构建共享 builder（`docker/Dockerfile.backend-builder`）、10 个后端运行期镜像（`docker/Dockerfile.backend`，端口映射与 `scripts/kind-images.sh` 一致）与门户镜像（`VITE_OIDC_ISSUER=https://localhost`），逐个执行 `docker run --rm --entrypoint sh <image> -c 'test "$(id -u)" -ne 0'` 并检查门户镜像声明 `8080/tcp` 与 `8443/tcp`、nginx.conf 未监听 `80/443`；本地用已有 builder 构建门户与至少一个后端运行期镜像并执行同样的非 root 校验，确认工作流 YAML 解析通过
- [x] 2.3 确认工作流不引用仓库 Secrets、不访问 ACR/ACK、写入的占位文件均位于 `.gitignore` 路径；在本地运行 `python3 -c 'import yaml; yaml.safe_load(open(".github/workflows/images-helm.yml"))'` 通过，且 `git check-ignore` 命中 `k8s/values/secrets.local.yaml`、`k8s/kind/generated-values.yaml`、`k8s/kind/generated-images.yaml`

## 3. 集成验证与文档收口

- [x] 3.1 本地 Kind 全栈验证门户非 root 与新端口：启动宿主机最小中间件与初始化、`scripts/kind-cluster.sh up`、`secrets`、`scripts/kind-images.sh`、`helmfile -f k8s/helmfile.yaml sync`；确认两个 `iboot-portal` Pod 就绪且 `kubectl -n iboot-dev exec` 执行 `id -u` 为 `999`，`kubectl get pod -o jsonpath` 的 securityContext 非 root，经 `https://localhost:8443/` 返回 200 且带令牌访问 `/iboot/api/user/list` 返回 200
- [x] 3.2 更新 `docs/zh/08-部署指南.md` 与 `docs/en/08-deployment.md`：门户 nginx 配置说明改为容器监听 `8080/8443`、宿主机外部仍 `80/443`；GitHub Actions 章节补充 `.github/workflows/images-helm.yml` 的 `helm` 与 `images` 门禁；更新 `ROADMAP.md` 的 C1（所有镜像非 root，剩余 ACR 推送）、C5（本地镜像/清单 CI 门禁，剩余 ACR/ACK 发布与回滚演练）与 §2 Cloud Native 成熟度
- [x] 3.3 运行 `bash scripts/check-docs-i18n.sh`（必要时 `--update-hashes`）通过；运行 `openspec validate harden-images-and-add-ci-gates --strict` 通过；运行 `mvn -s /home/lam/repo/settings.xml -DskipTests install` 确认无后端回归；确认 `git diff` 不包含真实凭据或镜像构建产物

## Workflow follow-up

- 按项目评审要求完成后归档本变更。
- 归档后核对 `openspec/specs/container-deployment/spec.md` 与 `openspec/specs/ci-delivery-gates/spec.md` 已同步，且 `ROADMAP.md` 与文档链接有效。
