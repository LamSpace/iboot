# Tasks

## 1. 环境预检与集群

- [ ] 1.1 新增 `scripts/kind-cluster.sh preflight`：检查 `kind`、`kubectl`、`helm`、`helmfile` 版本，并检查 `kindest/node:v1.37.0@sha256:a1ed56cfb0e7b93589bdf97c8cd566405a265939e3620fc4f5de89adff580ae5` 是否可获取；在当前代理未修复的环境下运行，输出缺工具/缺镜像与两条修复路径并以非零退出；修复代理或镜像站后同一命令通过
- [ ] 1.2 在 `scripts/kind-cluster.sh` 中提供 `up` / `down` / `status` / `relay` 子命令；运行 `bash scripts/kind-cluster.sh status`，能报告集群、工具与 relay 状态
- [ ] 1.3 新增 `deploy/kind/kind-config.yaml`：`disableDefaultCNI: true`、`extraMounts` 把 `docker/certs/runtime` 挂到节点 `/certs`、`extraPortMappings` 把宿主机 `8443` 映射到 `30443`；执行 `scripts/kind-cluster.sh up` 后 `kubectl get nodes` 为 Ready，且节点内可见 `/certs/ca/rootCA.pem`
- [ ] 1.4 为 Calico 与 local-path-provisioner 配置节点镜像来源：优先在 `kind-config.yaml` 用 `containerdConfigPatches` 指向可达镜像站，失败时回退为宿主机拉取后 `kind load docker-image` 预载；执行后 `docker exec <node> crictl images` 能看到这两个组件镜像
- [ ] 1.5 在 `kind-cluster.sh` 中安装固定版本的 Calico manifest，并等待其 Pod 就绪；执行 `kubectl get pods -n kube-system`，calico-node 全部 Ready
- [ ] 1.6 安装固定版本的 ingress-nginx、metrics-server 与 local-path-provisioner，ingress 以 NodePort `30443` 暴露；执行 `kubectl get pods -A` 相关 Pod 全部 Ready，`curl -k https://localhost:8443` 能到达 ingress 默认后端
- [ ] 1.7 在 `kind-cluster.sh` 中实现宿主访问通道探测：从 kind 节点解析 `host.docker.internal`；Docker Desktop 下把该地址写入生成 values 且不启动 relay，原生 Docker 下才读取网桥网关并启动 `host-loopback-relay.py`；用一个临时 Pod 连接宿主机已发布端口验证可达，并用 `ss -ltn` 确认 Docker Desktop 下没有额外 relay 监听
- [ ] 1.8 更新 `scripts/README.md` 与 `scripts/README.en.md` 的新脚本说明；运行 `bash scripts/check-docs-i18n.sh` 通过

## 2. 镜像与装载

- [ ] 2.1 新增 `scripts/kind-images.sh`，复用共享 builder 构建 `iboot-gateway` 与 `iboot-system` 运行期镜像，并以固定 tag（含 git 短 SHA）装载；执行后 `docker exec <kind-node> crictl images` 能看到两个镜像
- [ ] 2.2 脚本在镜像缺失或构建失败时明确指出模块与阶段并非零退出；人为指定不存在的模块运行一次，确认错误信息包含模块名

## 3. Helm 结构与凭据

- [ ] 3.1 新增 library chart `deploy/charts/iboot-common`（镜像、环境变量、探针、资源、安全上下文模板）；运行 `helm lint deploy/charts/iboot-common` 通过
- [ ] 3.2 新增通用服务 chart `deploy/charts/iboot-service`，输出 Deployment、Service、ConfigMap、Secret、Ingress、NetworkPolicy、PDB、HPA；运行 `helm template iboot-system deploy/charts/iboot-service -f deploy/values/system.yaml`，确认八类资源都出现且命名空间为 `iboot-dev`
- [ ] 3.3 新增 `deploy/helmfile.yaml` 与 `deploy/values/gateway.yaml`、`deploy/values/system.yaml`：网关使用 `local` profile 且系统路由指向 `https://iboot-system:8080`，其余路由指向 `host.docker.internal:808x`；运行 `helmfile template` 成功并检查两份 release 的 values 合并结果
- [ ] 3.4 新增 `deploy/values/secrets.example.yaml`、本地生成命令（读取根 `.env` 写入 `deploy/values/secrets.local.yaml`）与 `.gitignore` 条目；运行 `git check-ignore -v deploy/values/secrets.local.yaml` 命中，且 `git grep` 搜不到真实口令
- [ ] 3.5 为两份 values 配置资源限制、两副本、`maxUnavailable: 0`、PDB `minAvailable: 1`、就绪/存活/启动探针；运行 `helm template` 后确认副本数、更新策略、PDB 与三类探针字段存在

## 4. 发布与连通

- [ ] 4.1 执行 `helmfile sync` 发布两个 release；`kubectl get pods -n iboot-dev` 两个服务各两个副本 Ready，`kubectl logs` 无启动失败
- [ ] 4.2 把 1.7 探测到的地址写入 Pod `hostAliases` 的 `host.docker.internal`，并覆盖 MySQL/Redis/Nacos/ES/OPA/Tempo/JWKS 地址；从系统服务 Pod 内连接 MySQL、Redis、Nacos 成功，TLS 与客户端证书校验通过
- [ ] 4.3 配置 Ingress `backend-protocol: HTTPS` 与 `proxy-ssl-secret`（门户客户端证书），网关继续要求客户端证书；用本地 CA 与门户证书执行 `curl --cacert ... --cert ... https://localhost:8443/actuator/health` 返回 2xx
- [ ] 4.4 配置命名空间 `iboot-dev` 的默认拒绝 NetworkPolicy 与放行规则（DNS、ingress→gateway、gateway→system、Pod→宿主访问通道、网桥网段→探针端口）；`kubectl describe networkpolicy` 能逐条对应 D9
- [ ] 4.5 新增中英双语 `docs/zh|en/33-本地 Kind 与 Helm 部署.md`，覆盖前置工具、Docker Desktop 代理/镜像站与预载、启动顺序、生成凭据、发布、验收与清理；按文档从零执行一遍命令均可完成，运行 `bash scripts/check-docs-i18n.sh` 通过
- [ ] 4.6 更新 `docs/zh|en/08-部署指南.md` 与文档索引，指向新指南；再次运行 `bash scripts/check-docs-i18n.sh` 通过

## 5. 验收与收尾

- [ ] 5.1 连续执行两次 `helmfile sync`；第二次成功且 Pod 未被重建（`kubectl get pods -o jsonpath` 的 UID 不变），达到「发布可重复执行」
- [ ] 5.2 在持续请求 `/actuator/health` 的同时替换镜像 tag 并发布；升级完成后统计请求结果，无任何非 2xx，达到「滚动升级零不可用」
- [ ] 5.3 删除一个网关 Pod，不执行其他命令；控制器重建 Pod 并就绪，健康端点恢复 2xx，达到「工作负载自愈」
- [ ] 5.4 启动一个无放行标签的测试 Pod 访问系统服务端口，连接被拒绝；网关 Pod 访问同一端口成功，达到「命名空间网络默认拒绝」
- [ ] 5.5 检查宿主机监听：中间件仍只绑定 `127.0.0.1`；Docker Desktop 下没有 relay 监听，原生 Docker 下 relay 只绑定 Kind 网桥网关；新增对外端口只有 `8443`，达到「宿主机中间件保持 TLS 连通」与暴露面约束
- [ ] 5.6 执行 `scripts/kind-cluster.sh down` 后重新运行 `scripts/dev-init.sh` 状态检查；Kind 集群与生成凭据被清理，Compose 容器、数据卷与证书目录不受影响，达到「不改变默认部署路径」
- [ ] 5.7 更新 `ROADMAP.md` §5.3：C2、C3 标记为已完成并附本变更与指南；运行 `bash scripts/check-docs-i18n.sh` 通过
- [ ] 5.8 运行 `openspec validate add-local-kind-helm-baseline --strict` 通过；运行 `mvn -s /home/lam/repo/settings.xml -DskipTests install` 确认无代码构建回归

## Workflow follow-up

- 按项目评审要求完成后归档本变更。
- 归档后核对 `openspec/specs/kubernetes-deployment/spec.md` 已生成且 `ROADMAP.md` 链接有效。
