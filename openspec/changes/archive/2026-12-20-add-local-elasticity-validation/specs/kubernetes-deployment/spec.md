# Spec Delta

## ADDED Requirements

### Requirement: 多副本入口链弹性伸缩

集群 SHALL 为多副本入口链服务配置基于 CPU 利用率的水平自动伸缩，使负载升高时自动扩容、负载回落后回到最小副本数。

- 门户、网关、系统与认证服务 MUST 配置 HPA，`minReplicas` 不小于 2 且 `maxReplicas` 大于 `minReplicas`。
- 单副本服务 MUST NOT 启用 HPA，副本数保持配置值。
- HPA MUST 依赖就绪的 metrics-server 读取当前 CPU 利用率；指标不可用时 MUST 可观测到 `<unknown>` 而非静默按 0 处理。
- 扩容产生的新副本 MUST 通过就绪探针后才接收流量；扩容与缩容 MUST NOT 要求手工修改副本数。
- 负载停止并经过缩容稳定窗口后，副本数 MUST 回落到 `minReplicas`。

#### Scenario: 压测触发扩容

- **WHEN** 对入口链持续施压使其 CPU 利用率超过 HPA 目标
- **THEN** 对应服务副本数增加到 `minReplicas` 以上且不超过 `maxReplicas`
- **AND** 新增副本通过就绪探针后接收流量
- **AND** 期间入口请求没有非 2xx 响应

#### Scenario: 负载停止后缩容

- **WHEN** 压测停止并经过缩容稳定窗口
- **THEN** 对应服务副本数回落到 `minReplicas`
- **AND** 剩余副本全部就绪且入口请求正常

#### Scenario: 单副本服务不参与自动伸缩

- **WHEN** 检查单副本服务与 HPA 列表
- **THEN** 单副本服务没有启用的 HPA
- **AND** 其副本数保持配置值 1

### Requirement: 资源配额以实测为依据

入口链服务的 CPU 与内存配额 SHALL 以实测使用量为依据，并与 JVM 堆参数匹配，作为调度与 HPA 利用率计算的基准。

- 每个服务 MUST 声明 CPU 与内存的 requests 和 limits，且 limits MUST 不小于 requests。
- 内存 limits MUST 为 JVM 堆与堆外开销留出余量；requests MUST 覆盖稳态占用并可作为调度依据。
- HPA 目标利用率 MUST 相对声明的 CPU requests 计算。
- 调优前后的实测 CPU/内存数据与最终配额 MUST 记录在本地部署文档中。

#### Scenario: 配额声明完整

- **WHEN** 渲染任一服务的 Deployment 清单
- **THEN** 清单包含 CPU 与内存的 requests 和 limits
- **AND** limits 不小于 requests

#### Scenario: HPA 利用率基于 CPU requests

- **WHEN** 查看 HPA 当前指标与目标值
- **THEN** 当前利用率按声明的 CPU requests 计算
- **AND** 文档中的配额调整与实测数据一致
