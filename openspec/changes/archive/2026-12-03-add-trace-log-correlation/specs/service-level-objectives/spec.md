# Spec Delta

## ADDED Requirements

### Requirement: 燃烧率告警带 Trace 查询入口

六条 SLO 燃烧率告警 MUST 带 `trace_url` 注解，指向按告警 `application` 预过滤的 Trace 查询入口。该注解 MUST 能从 Prometheus 告警规则中直接读取，MUST 使用现有 Grafana/Tempo 供给，且 MUST NOT 指向具体 trace 标识（Prometheus 告警不携带该标识）。

#### Scenario: 每条燃烧率告警都有入口

- **WHEN** 检查六条燃烧率告警规则
- **THEN** 每条都包含非空的 `trace_url` 注解

#### Scenario: 入口按应用过滤

- **WHEN** 打开某条告警的 `trace_url`
- **THEN** Trace 查询默认选中 Tempo 数据源
- **AND** 查询按该告警的 `application` 标签过滤

#### Scenario: 链接可追溯

- **WHEN** 查看告警注解或 Runbook
- **THEN** 能看到 `trace_url` 的用途与使用方式
