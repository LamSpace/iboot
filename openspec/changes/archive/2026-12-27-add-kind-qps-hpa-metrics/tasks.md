# Tasks

## 1. 集群监控组件与安装脚本

- [x] 1.1 新增 `k8s/kind/addons/monitoring/` 清单：`monitoring` Namespace、RBAC、Prometheus 配置（Kubernetes 服务发现抓取 `iboot-gateway`/`iboot-system`/`iboot-auth` 的 `/actuator/prometheus`，mTLS 使用 `/certs/clients/prometheus.pem` 与对应服务 `server_name`，补 `pod` 标签并把应用自带 `namespace=default` 覆盖为 `iboot-dev`，1 分钟请求速率并排除 Actuator 路径）、Prometheus Deployment/Service（hostPath `/certs` 只读、`emptyDir`、非 root、固定 `prom/prometheus:v3.16.0`）、Prometheus Adapter ConfigMap/Deployment/Service/APIService（`v1beta1.custom.metrics.k8s.io`、指标 `http_requests_per_second`、显式非 root UID）、`monitoring` NetworkPolicy（仅放行抓取、Adapter 到 Prometheus、API Server 到 Adapter 与 DNS）；运行 Python YAML 解析并断言关键 kind/name、非 root、镜像与证书路径、指标规则通过
- [x] 1.2 更新 `scripts/kind-cluster.sh`：`preflight`/`ensure_certs` 检查 `docker/certs/runtime/clients/prometheus.pem` 与私钥；新增 `install_monitoring` 在 `up` 中通过 `preload_images_from` 预载 Prometheus 与 Prometheus Adapter 固定版本镜像并应用监控清单，等待监控 Deployment 与 `APIService` 就绪；`status` 展示 `monitoring` Pod；保持重复执行幂等；运行 `bash -n scripts/kind-cluster.sh` 与 `scripts/kind-cluster.sh --help` 通过，确认缺少 Adapter 镜像时给出可操作错误
- [x] 1.3 更新 `scripts/README.md` 与 `scripts/README.en.md` 的 `kind-cluster.sh` 条目（说明安装 Prometheus/Prometheus Adapter 与 prometheus 客户端证书），以及 `docs/zh/33-本地 Kind 与 Helm 部署.md` 与 `docs/en/33-local-kind-helm-deployment.md` 的前置镜像、目录结构、配置说明与排障中监控组件内容（§7 实测数据留待验收后更新）；运行 `bash scripts/check-docs-i18n.sh --update-hashes` 后再次运行 `bash scripts/check-docs-i18n.sh` 通过

## 2. HPA 自定义指标、网络策略与 CI 门禁

- [x] 2.1 更新 `k8s/charts/iboot-service/values.yaml`、`templates/hpa.yaml`、`templates/networkpolicy.yaml` 与 `k8s/values/{gateway,system,auth,portal}.yaml`：新增默认关闭的 `hpa.qps`（`metricName: http_requests_per_second`、`targetAverageValue: "8"`）并支持 Pods 指标与 CPU 指标并存；`gateway`/`system` 开启 QPS 指标，`portal`/`auth` 保持仅 CPU，单副本服务保持关闭 HPA；新增 `networkPolicy.allowFromMonitoring` 并在 `gateway`/`system`/`auth` 开启、允许 `monitoring` 命名空间访问指标端口；使用 CI 占位 values 运行 `helm lint k8s/charts/iboot-service`、`helmfile -f k8s/helmfile.yaml template`，断言渲染出的 HPA 指标与 NetworkPolicy 符合上述要求
- [x] 2.2 更新 `.github/workflows/images-helm.yml` 的 Helm 清单门禁：断言 `iboot-gateway`/`iboot-system` HPA 同时包含 CPU 资源指标与 Pods 类型 `http_requests_per_second` 指标、`iboot-portal`/`iboot-auth` 仅有 CPU 指标、单副本服务无 HPA；解析 `k8s/kind/addons/monitoring/*.yaml` 断言 Namespace、Prometheus/Adapter Deployment 与 Service、`APIService` 存在且监控 Deployment 声明非 root 安全上下文；在本地以占位 values 渲染结果执行同等 Python 断言通过（不连接集群、不依赖真实凭据）

## 3. 本地 Kind 验收与文档

- [x] 3.1 启动宿主机中间件与 Kind 全栈：按 `docs/zh|en/33` 前置准备中间件与本地数据，执行 `scripts/kind-cluster.sh up`（安装监控组件）、`scripts/kind-cluster.sh secrets`、`scripts/kind-images.sh` 与 `helmfile -f k8s/helmfile.yaml sync`（若宿主机缺少 Adapter 镜像需先启用网络代理并记录）；验证 `monitoring` Pod 全部就绪、Prometheus 对 `iboot-gateway`/`iboot-system`/`iboot-auth` 的抓取目标全部 `UP` 且为 mTLS、`kubectl get apiservice v1beta1.custom.metrics.k8s.io` 为 Available、`kubectl get --raw /apis/custom.metrics.k8s.io/v1beta1/namespaces/iboot-dev/pods/*/http_requests_per_second` 可查询、`gateway`/`system` HPA 的 `spec.metrics` 与 `currentMetrics` 同时包含 CPU 与 `http_requests_per_second`、`portal`/`auth` 仅 CPU 且单副本服务无 HPA
- [x] 3.2 执行 QPS 弹性验收：运行 `scripts/kind-load-test.sh --duration 300 --concurrency 16 --path /iboot/api/user/list`（记录实际参数），期间轮询自定义指标 API、`kubectl -n iboot-dev get hpa` 与 `top pods`；断言自定义指标返回按 Pod 非负且随流量变化的值、`iboot-gateway` 或 `iboot-system` 至少一个副本数升到 `minReplicas` 以上且不超过 `maxReplicas`、新 Pod 就绪、压测脚本非 2xx 与传输错误均为 0；若首次未按预期触发，依据设计说明调整 `hpa.qps.targetAverageValue` 后 `helmfile -f k8s/helmfile.yaml sync` 复测并记录；记录吞吐、延迟、每 Pod QPS、CPU、扩容时间与最终目标值
- [x] 3.3 负载停止后等待缩容稳定窗口（≥ 6 分钟），确认 `iboot-gateway`、`iboot-system` 副本数回到 `minReplicas=2`、全部 Pod 就绪、入口 `/` 与 `/iboot/api/**` 返回正常且期间未出现非 2xx；记录缩容耗时与异常（如有）并确认既有 CPU HPA/PDB 配置无回归
- [x] 3.4 更新 `docs/zh/33-本地 Kind 与 Helm 部署.md` 与 `docs/en/33-local-kind-helm-deployment.md` 的弹性验证章节：改为 CPU + QPS 双指标，补充 Prometheus/Adapter 验证命令、自定义指标 API 查询、HPA 双指标输出特征、本次实测 QPS/扩容/缩容数据与本地边界（移除“自定义 QPS 指标另立项”，保留云上 ECI/ASK 与账单观测不在本地范围）；同步 `docs/zh/01-项目概述.md`、`docs/en/01-project-overview.md`、`ROADMAP.md` 的 C6 本地状态、Cloud Native 成熟度与最近更新日期；运行 `bash scripts/check-docs-i18n.sh --update-hashes` 后再次运行 `bash scripts/check-docs-i18n.sh` 通过
- [x] 3.5 运行 `openspec validate add-kind-qps-hpa-metrics --strict`、`helm lint k8s/charts/iboot-service`、`helmfile -f k8s/helmfile.yaml template`（使用与 CI 相同的占位 values 后清理生成文件）、`bash -n scripts/kind-cluster.sh`、`git diff --check`，确认工作区不包含临时渲染产物、真实凭据或本地生成证书

## Workflow follow-up

- 按项目评审要求完成后归档本变更。
- 归档后核对 `openspec/specs/kubernetes-deployment/spec.md` 与 `openspec/specs/ci-delivery-gates/spec.md` 的新增需求已同步，且文档、ROADMAP 与脚本索引链接有效。
- 如需清理本地 Kind 集群与中间件，按用户要求执行 `scripts/kind-cluster.sh down` 与本地环境清理；保留已下载镜像时不要删除镜像。
