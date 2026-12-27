# Spec Delta

## ADDED Requirements

### Requirement: 集群内监控组件安装与抓取

Kind 本地集群 SHALL 安装 Prometheus 与 Prometheus Adapter，并通过 mTLS 抓取入口链指标。

- `scripts/kind-cluster.sh up` MUST 使用预载的固定版本镜像安装监控组件，工作负载 MUST 以非 root 运行且不暴露公开入口。
- Prometheus MUST 使用本地 CA 与 `prometheus` 客户端证书通过 HTTPS 抓取入口链 `/actuator/prometheus`；服务授权 MUST 接受 `prometheus` 调用方访问 `/actuator/**`，NetworkPolicy MUST 只放行必要路径。

#### Scenario: 集群监控组件就绪

- **WHEN** 执行 `scripts/kind-cluster.sh up` 并等待集群组件就绪
- **THEN** Prometheus 与 Prometheus Adapter Pod 就绪且没有公开入口
- **AND** `custom.metrics.k8s.io` API 可用

#### Scenario: 抓取入口链指标

- **WHEN** Prometheus 抓取 `iboot-gateway`、`iboot-system` 与 `iboot-auth` 的指标端点
- **THEN** 抓取目标为健康状态且请求通过 mTLS 与服务授权校验
- **AND** 未纳入抓取的业务服务或未授权调用方不能读取指标

### Requirement: 按 Pod QPS 自定义指标 API

集群自定义指标 API SHALL 按 Pod 暴露入口链请求速率，供 HPA 使用。

- Prometheus Adapter MUST 提供 `custom.metrics.k8s.io` API 与指标 `http_requests_per_second`，值来源于 HTTP 请求计数速率。
- 指标 MUST 仅对被放行的命名空间目标提供数据；组件或 API 不可用时 MUST 可观测，不得静默按 0 处理。

#### Scenario: 读取按 Pod QPS 指标

- **WHEN** 入口链有业务请求并查询自定义指标 API
- **THEN** 能按 Pod 读取非负的 `http_requests_per_second` 值
- **AND** 指标值随请求速率变化而不是恒定 0

#### Scenario: 指标管道异常可观测

- **WHEN** Prometheus 或 Prometheus Adapter 不可用
- **THEN** 集群组件状态或 HPA 指标状态显示异常或 `<unknown>`
- **AND** 不会将缺失指标静默当作 0 处理

### Requirement: 入口链按 QPS 自定义指标弹性伸缩

入口链 SHALL 在 CPU HPA 之外按自定义 QPS 指标扩缩容，使请求速率升高时自动扩容、负载回落后回到最小副本数。

- `iboot-gateway` 与 `iboot-system` 的 HPA MUST 同时声明 CPU 资源指标与 Pods 类型 `http_requests_per_second` 指标；`iboot-portal` 与 `iboot-auth` 保持 CPU HPA，单副本服务 MUST NOT 启用 HPA。
- QPS 目标值 MUST 以平均每 Pod 请求速率定义并可配置；HPA MUST 在 CPU 或 QPS 任一指标超过目标时按 Kubernetes 语义扩容，且副本数受 `minReplicas`/`maxReplicas` 约束。
- 扩容产生的新副本 MUST 通过就绪探针后才接收流量；扩缩容 MUST NOT 要求手工修改副本数。
- 负载停止并经过缩容稳定窗口后，副本数 MUST 回落到 `minReplicas`；扩容、峰值与缩容期间入口请求 MUST NOT 出现非 2xx 响应。

#### Scenario: HPA 同时声明 CPU 与 QPS 指标

- **WHEN** 检查 `iboot-gateway` 与 `iboot-system` 的 HPA 状态
- **THEN** `currentMetrics` 同时包含 CPU 利用率与 `http_requests_per_second` 自定义指标
- **AND** 两个指标均有可观测数值而非 `<unknown>`

#### Scenario: 压测触发 QPS 扩容

- **WHEN** 对入口链持续施压使 QPS 超过自定义指标目标
- **THEN** 对应服务副本数增加到 `minReplicas` 以上且不超过 `maxReplicas`
- **AND** 新增副本通过就绪探针后接收流量
- **AND** 期间入口请求没有非 2xx 响应

#### Scenario: 负载停止后缩容

- **WHEN** 压测停止并经过缩容稳定窗口
- **THEN** 副本数回落到 `minReplicas`
- **AND** 剩余副本全部就绪且入口请求正常

#### Scenario: 非目标服务不启用 QPS 指标

- **WHEN** 检查 `iboot-portal`、`iboot-auth` 与单副本服务的 HPA 定义
- **THEN** `iboot-portal` 与 `iboot-auth` 只有 CPU 资源指标
- **AND** 单副本服务没有启用 HPA 且副本数保持配置值
