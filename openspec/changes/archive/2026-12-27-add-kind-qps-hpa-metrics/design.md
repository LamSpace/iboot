# Design

## Context

- 当前 Kind 基线由 `scripts/kind-cluster.sh up` 安装 Calico、ingress-nginx、metrics-server 与 local-path-provisioner；metrics-server 只提供 CPU/内存资源指标，没有集群内 Prometheus 与自定义指标 API。
- `k8s/charts/iboot-service/templates/hpa.yaml` 只渲染 `type: Resource` 的 CPU 指标；`iboot-gateway`、`iboot-system`、`iboot-auth` 为 2→4、70%，`iboot-portal` 为 2→3、70%，其余单副本服务关闭 HPA/PDB。本地 CPU HPA、资源调优与 PDB 演练已由 C6 本地验证交付。
- `iboot-gateway`、`iboot-system`、`iboot-auth` 的 Actuator 暴露 `/actuator/prometheus`，HTTP 请求指标为 Micrometer 的 `http_server_requests_seconds_count`，标签含 `application` 与 `namespace=default`（应用配置里的 common tag，不是 Kubernetes 命名空间），且没有 Pod 标签。服务端口要求 mTLS（`server.ssl.client-auth=need`）。
- `iboot-tls.yml` 的服务间授权规则已经允许 `prometheus` 调用方访问 `/actuator/**`；`scripts/tls-init.sh` 在 `docker/certs/runtime/clients/` 生成 `prometheus.pem`/`prometheus-key.pem`（CN=`prometheus`，含 `spiffe://iboot.local/client/prometheus`）。Kind 节点已将仓库 `docker/certs/runtime` 挂到节点 `/certs`，业务 Pod 通过 hostPath 只读使用同一目录。
- `scripts/kind-cluster.sh` 通过 `preload_images_from` 在宿主机拉取并 `docker save | ctr import` 预载镜像；`kind-load-test.sh` 是现成的 HTTPS 压测入口，可复用做 QPS 验收。

## Goals / Non-Goals

**Goals:**

- 在 Kind 集群内提供可重复安装的 Prometheus + Prometheus Adapter（`monitoring` 命名空间），以 mTLS 抓取入口链指标，并暴露按 Pod 的 `http_requests_per_second` 自定义指标。
- `iboot-gateway` 与 `iboot-system` 的 HPA 同时使用 CPU 资源指标与 QPS Pods 自定义指标；用现有压测脚本验证扩容/缩容与零非 2xx。
- 保持现有 CPU HPA、PDB、门户唯一入口与业务服务代码不变；不引入云依赖或外部监控服务。

**Non-Goals:**

- 不实现云上 ECI/ASK、账单与成本观测（R5）、云上 ARMS/SLS/SLO 上云，也不新增 Grafana 看板。
- 不修改业务 Java 代码、镜像构建方式、Compose/dev-init 默认路径与已有的服务间授权规则（复用 `prometheus` 调用方白名单与本地证书）。
- 不把 Prometheus/Adapter 纳入 Helmfile 的 11 个业务 release，也不改变门户/认证/单副本服务的现有 HPA 策略。
- 不为 QPS 指标单独改造门户 nginx 指标端点；门户继续使用 CPU HPA。

## Decisions

### D1：监控作为 Kind 集群 addon，由 `kind-cluster.sh` 安装

- 在 `k8s/kind/addons/monitoring/` 放置静态 Kubernetes 清单（Namespace、RBAC、Prometheus 配置、Prometheus Deployment/Service、Adapter 配置、Adapter Deployment/Service、APIService、NetworkPolicy），由 `scripts/kind-cluster.sh` 在 `up` 流程中 `kubectl apply`，与 Calico/ingress-nginx/metrics-server/local-path 保持同一类集群组件生命周期。
- 不把监控组件加入 `k8s/helmfile.yaml`：保持 11 个业务 release 与现有 Helmfile 发布语义不变，也避免 CI 的 Helmfile 全栈断言引入监控组件 values 依赖。
- 固定镜像版本：Prometheus 复用 `prom/prometheus:v3.16.0`（本地已有）；Prometheus Adapter 使用 `registry.k8s.io/prometheus-adapter/prometheus-adapter:v0.12.0`（实施时验证与 Kubernetes 1.37 兼容，必要时通过脚本顶部环境变量固定一个兼容版本）。两个镜像在 `up` 中通过 `preload_images_from` 从宿主机拉取/装载；本地没有 Adapter 镜像时需要网络代理下载。
- Deployment 使用非 root 安全上下文（Prometheus 镜像默认 `nobody`，Adapter 显式 `runAsNonRoot: true` 与数字 UID 65534），资源 requests/limits 限量；不创建 NodePort/Ingress，监控 UI/API 仅集群内可达。
- `preflight`/`ensure_certs` 校验 `docker/certs/runtime/clients/prometheus.pem` 与私钥存在；`status` 输出 `monitoring` 命名空间 Pod；`down` 随集群删除自动清理。`up` 可重复执行，对已存在集群幂等应用清单。

### D2：Prometheus 抓取与 mTLS

- Prometheus Pod 以 hostPath 只读挂载节点 `/certs`，使用 `/certs/ca/rootCA.pem`、`/certs/clients/prometheus.pem`、`/certs/clients/prometheus-key.pem` 做 mTLS 客户端证书；证书目录在 `tls-init.sh` 中已为运行期目录设置可读权限。
- 抓取目标只包含 `iboot-gateway`（8088）、`iboot-system`（8080）、`iboot-auth`（8083）三个入口链服务；使用 Kubernetes 服务发现（EndpointSlice，按命名空间 `iboot-dev` 与服务名筛选）发现每个 Pod 端点，给时间序列补上 `pod` 标签；通过 metric relabel 将应用自带的 `namespace="default"` 覆盖为 Kubernetes 命名空间 `iboot-dev`，避免自定义指标资源映射错位。
- 每个服务单独配置 job 与 `tls_config.server_name`（`iboot-gateway`/`iboot-system`/`iboot-auth`），使 Pod IP 连接也能通过服务证书 SAN 校验；`scheme: https`，不跳过证书校验，`metrics_path: /actuator/prometheus`。这样服务间授权按客户端 CN `prometheus` 放行，无需修改 `iboot-tls.yml`。
- Prometheus 抓取间隔 5s，查询使用 1 分钟速率窗口 `sum(rate(http_server_requests_seconds_count{...}[1m])) by (pod, namespace)`，排除 `uri=~"/actuator.*"` 的自抓取请求；Prometheus 使用 `emptyDir` 存储并设置较短 retention（如 6h），不引入持久卷。
- NetworkPolicy：
  - `iboot-service` chart 增加 `networkPolicy.allowFromMonitoring: false`，为 true 时允许 `monitoring` 命名空间入站到 `containerPort`；在 `gateway`、`system`、`auth` values 中开启，`portal` 不开启。
  - `monitoring` 命名空间内的 NetworkPolicy 仅放行：Prometheus 到 `iboot-dev` 三个服务端口的抓取、Adapter 到 Prometheus 的 9090、Kubernetes API Server 到 Adapter 安全端口、DNS 与必要的 API Server 访问；不开放公开入口。

### D3：Prometheus Adapter 自定义指标规则

- Adapter 以 `--prometheus-url=http://prometheus.monitoring.svc:9090/`、`--metrics-relist-interval=10s`、`--secure-port=6443` 运行；APIService `v1beta1.custom.metrics.k8s.io` 指向 `monitoring/prometheus-adapter`。
- 规则将 `http_server_requests_seconds_count` 映射为指标名 `http_requests_per_second`：`seriesQuery` 限定有 `namespace`/`pod` 标签的序列，`resources.overrides` 把 `namespace`/`pod` 映射到对应 Kubernetes 资源；`metricsQuery` 为按 `pod,namespace` 聚合的 1 分钟 `rate`，并过滤 Actuator 抓取路径。
- 验收接口：`kubectl get apiservice v1beta1.custom.metrics.k8s.io` 为 Available；`kubectl get --raw /apis/custom.metrics.k8s.io/v1beta1/namespaces/iboot-dev/pods/*/http_requests_per_second` 在有流量时返回每个 Pod 的非负值，无流量时返回 0；Prometheus/Adapter 异常时 APIService 或 HPA `currentMetrics` 呈现 `<unknown>`，不静默按 0。

### D4：HPA 模板与配置

- `iboot-service` chart 的 `values.yaml` 在 `hpa` 下增加默认关闭的 `qps` 配置：
  - `enabled: false`
  - `metricName: http_requests_per_second`
  - `targetAverageValue: "8"`（平均每 Pod QPS 目标，可在 values 覆盖）
- `hpa.yaml` 在现有 CPU `Resource` 指标后追加：
  - `type: Pods`，`pods.metric.name` 取 `hpa.qps.metricName`，`pods.target.type: AverageValue`，`averageValue` 取 `hpa.qps.targetAverageValue`。
- `k8s/values/gateway.yaml` 与 `k8s/values/system.yaml` 开启 `hpa.qps.enabled: true`，保留 CPU 指标与现有 `minReplicas`/`maxReplicas`；`portal` 与 `auth` 不开启，单副本服务继续关闭 HPA。
- 目标值依据：C6 实测入口约 36 rps、2 副本起步约 18 rps/Pod，目标 8 可在 CPU 达标前引导扩到 4 副本；实际验收记录 QPS/CPU 与副本变化，如单 Pod 目标需微调只改 values 并重新同步，不改模板语义。

### D5：CI 清单门禁

- 在 `.github/workflows/images-helm.yml` 已有 PyYAML 渲染断言中增加：
  - 遍历渲染出的 `HorizontalPodAutoscaler`：`iboot-gateway` 与 `iboot-system` 必须同时有 `type: Resource`（CPU）与 `type: Pods`（`http_requests_per_second`）；`iboot-portal` 与 `iboot-auth` 只能有 CPU 指标；单副本服务无 HPA。
  - 解析 `k8s/kind/addons/monitoring/*.yaml`：断言存在 Namespace `monitoring`、Prometheus 与 Prometheus Adapter 的 Deployment/Service、`APIService` 为 `v1beta1.custom.metrics.k8s.io`、监控 Deployment 声明 `runAsNonRoot: true` 且 UID 非 0；任一缺失或解析错误使工作流非零退出。
- 所有校验仅使用仓库文件与已安装 Python，不连接集群、不依赖真实证书；路径触发沿用现有 `k8s/**`。

### D6：验收与文档

- 启动宿主机中间件与 Kind 集群后，验证 `kind-cluster.sh up` 安装监控组件、`monitoring` Pod 就绪、Prometheus 三个抓取目标 `UP`、APIService Available；部署全部服务后确认 `iboot-gateway`/`iboot-system` HPA 的 `currentMetrics` 同时显示 CPU 与 `http_requests_per_second`，`iboot-portal`/`iboot-auth` 仅 CPU，单副本服务无 HPA。
- 复用 `scripts/kind-load-test.sh` 执行 300s/并发 16 压测，期间记录自定义指标 API 的每 Pod QPS、HPA 副本变化、吞吐/延迟与零非 2xx；压测结束后等待缩容稳定窗口（≥6 分钟）确认回到 `minReplicas`，入口与登录链仍可用。若需要验证 QPS 指标独立驱动，可临时把 CPU 目标调高后压测或观察 HPA 目标/指标值（记录实际做法，不改动最终配置）。
- 更新 `docs/zh|en/33`：前置条件增加监控镜像/客户端证书，目录结构加入 `k8s/kind/addons/monitoring/`，弹性章节改为 CPU + QPS 双指标，补充监控组件验证命令、QPS 指标 API 验证、HPA 双指标输出、实测 QPS/扩容/缩容数据与本地边界（移除“自定义 QPS 指标另立项”；仍不包含云上 ECI/ASK 与账单观测）。
- 更新 `scripts/README.md|.en.md` 的 `kind-cluster.sh` 描述；同步 `docs/zh|en/01`、`ROADMAP.md` 的 C6 本地状态、Cloud Native 成熟度与最近更新日期，并运行 `scripts/check-docs-i18n.sh` 更新 `docs/en/i18n-lock.json`。

## Risks / Trade-offs

- **Prometheus Adapter 镜像未缓存** → `preload_images_from` 在宿主机拉取并重试；实施前告知用户需要网络代理下载该镜像，并将版本固定在脚本常量/环境变量，兼容 Kubernetes 1.37 才落地。
- **mTLS 抓取失败或证书不可读** → 复用 `tls-init.sh` 的运行期客户端证书与 `/certs` hostPath，非 root 也能读取 644 私钥；每个 job 固定 `server_name`，先验证 Prometheus Targets 全为 UP 再调 HPA。
- **应用自带 `namespace=default` 标签导致自定义指标映射错位** → 抓取时用 metric relabel 覆盖为 `iboot-dev`，先用 `kubectl get --raw` 验证返回的 Pod 名称与 namespace 正确。
- **Prometheus/Adapter 启动耗时或 APIService 短暂不可用** → `kind-cluster.sh up` 等待监控 Deployment/APIService 就绪；HPA 在指标未就绪时显示 `<unknown>`，验收前轮询确认，不把未就绪当作 0 成功。
- **单节点资源压力** → 监控组件限制 requests/limits（Prometheus/Adapter 约 100m/200m CPU、128–256Mi 内存级），压测前避免同时运行重型可观测组件；与既有入口链最大副本并存时观察节点可分配资源。
- **QPS 噪声与扩缩抖动** → 排除 Actuator 抓取路径，使用 1 分钟 rate 与默认缩容稳定窗口；目标值可配置，实测后只调整 values 并记录。
- **NetworkPolicy 误伤业务链路** → 新增 `allowFromMonitoring` 默认关闭，仅对 gateway/system/auth 开启；同步后先检查三个服务正常业务请求与抓取目标，再执行压测。
- **CI 断言对监控 YAML 的解析假设过强** → 使用简单门禁断言关键 kind/name/安全上下文，不绑定具体字段顺序；若后续更换监控部署方式需同步更新规格与门禁。

## Migration Plan

1. 新增 `k8s/kind/addons/monitoring/` 清单与 `scripts/kind-cluster.sh` 安装/预载/状态逻辑；更新 `preflight`/`ensure_certs` 对 prometheus 客户端证书的检查。
2. 修改 `iboot-service` chart 的 HPA、NetworkPolicy 默认值与 gateway/system/auth values；运行 `helm lint`、`helmfile -f k8s/helmfile.yaml template` 与渲染断言。
3. 更新 `.github/workflows/images-helm.yml` 的监控与 QPS HPA 断言。
4. 在本地启动宿主机中间件与 Kind 集群，执行 `kind-cluster.sh up`、`secrets`、`kind-images.sh`、`helmfile sync`，按 D6 验收并记录数据；若目标值需调整只改 values 后重新 `helmfile sync`。
5. 更新双语文档、ROADMAP、双语锁文件并执行 `openspec validate --strict` 与文档检查；按项目流程归档。

回滚：移除监控 addon 应用（或 `kind-cluster.sh down` 重建集群），将 `hpa.qps.enabled` 置回 `false` 并同步 Helmfile；业务镜像、数据库与宿主机中间件不受影响；原有 CPU HPA 继续生效。

## Open Questions

- Prometheus Adapter 版本与 Kubernetes 1.37 的兼容性需在实施时通过实际镜像运行验证；如 `v0.12.0` 不可用或不兼容，固定到首个兼容版本并在 `kind-cluster.sh` 与文档中记录（不改变规格与任务拆分）。
