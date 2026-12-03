# Spec Delta

## ADDED Requirements

### Requirement: 多窗口燃烧率判据

可用性与延迟 SHALL 各定义三档燃烧率告警：快速 14.4x（长窗口 1h、短窗口 5m）、中速 6x（6h/30m）、慢速 1x（1d/6h）。告警 MUST 在长、短两个窗口同时超过阈值时触发；只有单窗口超阈值 MUST NOT 触发。

#### Scenario: 快速燃烧双窗口确认

- **WHEN** 1h 与 5m 窗口的可用性燃烧率同时超过 14.4x
- **THEN** 触发可用性快速燃烧告警

#### Scenario: 单窗口尖峰不触发

- **WHEN** 1h 窗口燃烧率超过 14.4x，但 5m 窗口未超过
- **THEN** 不触发快速燃烧告警

#### Scenario: 延迟中速燃烧

- **WHEN** 6h 与 30m 窗口的延迟燃烧率同时超过 6x
- **THEN** 触发延迟中速燃烧告警
- **AND** 告警标记的 SLI 为延迟

### Requirement: 燃烧率窗口受本地保留约束

燃烧率最长窗口 MUST 不超过时序库可真实计算的保留范围。本地 Prometheus 保留 24h 时，最长窗口 MUST 使用 1d；系统 MUST NOT 通过扩大 Prometheus 本地保留来伪算更长窗口。

#### Scenario: 24h 保留下使用 1d 长窗口

- **WHEN** 本地 Prometheus 保留为 24h
- **THEN** 慢速燃烧使用 1d + 6h 窗口
- **AND** 28 天 SLO 仍由 Thanos 长期存储提供

#### Scenario: 3d 窗口的启用条件

- **WHEN** Prometheus 保留达到 3d 或引入可评估 3d 窗口的规则运行时
- **THEN** 才允许另起变更增加 3d 长窗口

### Requirement: 低流量护栏

燃烧率告警 MUST 要求长窗口内请求数达到登记阈值 1000；低于阈值 MUST NOT 触发告警，且 MUST NOT 把该窗口的燃烧率表述为 SLO 违约。阈值 MUST 在告警注解与文档中可追溯。

#### Scenario: 流量不足时抑制告警

- **WHEN** 长窗口内请求数为 900 且燃烧率超过阈值
- **THEN** 不触发燃烧率告警

#### Scenario: 达到阈值时正常判定

- **WHEN** 长窗口内请求数达到 1000 且长短窗口都超过阈值
- **THEN** 按对应档位触发告警

#### Scenario: 阈值可追溯

- **WHEN** 查看告警注解或 Runbook
- **THEN** 能看到 1000 的取值与低流量抑制理由

### Requirement: 告警分级、路由与抑制

燃烧率告警 MUST 带 `severity`、`team`、`slo` 与 `application` 标签；快速燃烧 MUST 为 critical，中速与慢速 MUST 为 warning。Alertmanager MUST 将 `team="sre"` 路由到现有通知接收端，并在同应用同 SLI 的 critical 告警存在时抑制 warning；告警恢复后 MUST 发送 resolved 通知。

#### Scenario: 快速燃烧路由为 critical

- **WHEN** 可用性快速燃烧告警触发
- **THEN** 告警带 `severity="critical"`、`team="sre"`
- **AND** 被路由到 SRE 接收端

#### Scenario: critical 抑制同 SLI warning

- **WHEN** 同一应用与 SLI 同时存在 critical 与 warning 燃烧告警
- **THEN** warning 被抑制

#### Scenario: 恢复发送 resolved

- **WHEN** 燃烧率回落到阈值以下且告警关闭
- **THEN** Alertmanager 发送 resolved 通知

### Requirement: 每条告警有可执行 Runbook

每条燃烧率告警 MUST 带 `runbook_url` 注解，指向覆盖判据、确认、定位、缓解、恢复验证与本地模拟的 Runbook。Runbook MUST 能在本地按步骤执行并验证告警关闭。

#### Scenario: 注解指向对应章节

- **WHEN** 查看任一燃烧率告警
- **THEN** `runbook_url` 指向该告警的 Runbook 章节

#### Scenario: 本地按 Runbook 闭环

- **WHEN** 操作者按 Runbook 模拟错误尖峰
- **THEN** 能确认告警触发、执行缓解动作，并在恢复后确认告警关闭

#### Scenario: 新增告警必须补 Runbook

- **WHEN** 新增一条燃烧率告警规则
- **THEN** 同一变更中必须提供对应的 Runbook 章节

### Requirement: 燃烧率规则测试与回归

燃烧率规则 MUST 由合成数据测试覆盖快速触发、单窗口不触发、低流量抑制、无流量不产生告警与恢复关闭；回归 MUST 验证规则组已加载、告警规则健康且 Runbook 文件存在。任一检查失败 MUST 使 CI 失败。

#### Scenario: 合成数据测试通过

- **WHEN** 运行燃烧率规则测试
- **THEN** 双窗口触发、单窗口抑制、低流量抑制与恢复用例全部通过

#### Scenario: 规则未加载时回归失败

- **WHEN** 规则文件缺失或规则组未加载
- **THEN** 回归失败并指出缺失的规则组或规则

#### Scenario: 无流量不误报

- **WHEN** 两个服务都没有业务请求
- **THEN** 不产生燃烧率告警
