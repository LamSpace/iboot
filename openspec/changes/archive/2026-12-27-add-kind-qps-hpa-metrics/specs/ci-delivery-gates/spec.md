# Spec Delta

## ADDED Requirements

### Requirement: PR 清单门禁覆盖 QPS HPA 与监控组件

持续集成 SHALL 在 Helm 清单门禁中校验自定义 QPS 指标 HPA 与 Kind 监控组件清单的结构，不依赖真实集群与真实凭据。

- 工作流 MUST 断言渲染结果中 `iboot-gateway` 与 `iboot-system` 的 HPA 同时包含 CPU 资源指标与 `http_requests_per_second` 自定义指标，`iboot-portal` 与 `iboot-auth` 仅保留 CPU 指标。
- 工作流 MUST 解析 Kind 监控组件清单并断言包含 Namespace、Prometheus 与 Prometheus Adapter 的 Deployment/Service、自定义指标 APIService 等关键资源；监控工作负载 MUST 声明非 root 安全上下文。
- 渲染或解析失败、关键资源缺失、HPA 指标缺失或监控工作负载以 root 运行时 MUST 使门禁以非零状态结束并指出失败项。
- 门禁 MUST NOT 连接真实 Kubernetes 集群，也 MUST NOT 依赖真实证书、口令或监控外网。

#### Scenario: 清单与监控组件校验通过

- **WHEN** 拉取请求修改了 chart、values 或 Kind 监控组件清单并触发工作流
- **THEN** Helm lint、Helmfile 模板渲染与监控组件 YAML 解析成功
- **AND** QPS HPA 指标与监控组件结构断言全部通过

#### Scenario: QPS 指标或监控组件缺失

- **WHEN** 渲染结果缺少网关或系统的 QPS 指标，或监控组件清单缺少关键资源或声明 root 用户
- **THEN** 门禁以非零状态结束
- **AND** 输出指出失败的断言项或清单
