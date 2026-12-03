# log-sanitization Specification

## Purpose

让集中日志只包含显式白名单字段，阻止 logger context、环境变量与凭据进入日志栈，并提供历史敏感字段的可审计清理流程。

## Requirements

### Requirement: 结构化日志字段最小化

集中日志的 JSON 记录 MUST 只包含显式白名单字段：`app`、时间戳、级别、logger、线程、消息、异常/标签（如有）以及 `traceId`/`spanId`（存在时）。系统 MUST NOT 序列化 logger context、环境变量或连接凭据；`traceId`/`spanId` MUST 保留以维持 Trace-Log 关联。

#### Scenario: 凭据不进入日志

- **WHEN** 日志事件所在 logger context 含 `KAFKA_SASL_PASSWORD` 或其它连接凭据
- **THEN** 输出的 JSON 不包含这些字段及其值

#### Scenario: traceId 与 app 保留

- **WHEN** 请求上下文产生一条带 `traceId`/`spanId` 的日志
- **THEN** JSON 保留 `traceId`、`spanId` 与 `app`
- **AND** `message`、`level`、时间戳仍可查询

#### Scenario: 控制台与文件输出不受影响

- **WHEN** 同一事件写入控制台或本地文件
- **THEN** 既有 pattern 与 traceId 展示保持不变

### Requirement: 历史日志敏感字段清理

系统 SHALL 提供可重复执行的历史日志清理流程，从既有集中日志索引中移除已知 context 字段。流程 MUST 默认 dry-run，`--apply` 才写入；MUST NOT 删除整条日志或 `message`/`traceId`/`app` 等业务字段，并 MUST 报告匹配与修改数量。

#### Scenario: dry-run 只统计不修改

- **WHEN** 以默认模式运行清理脚本
- **THEN** 输出含敏感字段的文档数量
- **AND** 索引内容不变

#### Scenario: 应用后字段被移除

- **WHEN** 以 `--apply` 运行清理脚本
- **THEN** 目标索引不再包含登记的 context 字段
- **AND** 同一文档的 `message`、`traceId`、`app` 仍存在

#### Scenario: 重复执行幂等

- **WHEN** 在已清理的索引上再次运行
- **THEN** 匹配数量为 0
- **AND** 不产生错误或重复修改

### Requirement: 泄漏凭据轮换与旧缓冲处理

被写入日志的 Kafka 日志账号凭据 MUST 被轮换。轮换后旧凭据 MUST 无法再连接，新凭据 MUST 能继续投递日志；Kafka 中已存在的旧消息 MUST 在保留期后不可读，或在 Runbook 指导下被清理。

#### Scenario: 旧凭据被拒绝

- **WHEN** 使用轮换前的日志账号口令连接 Kafka
- **THEN** 认证失败
- **AND** 不产生新的日志消息

#### Scenario: 新凭据正常投递

- **WHEN** 使用轮换后的口令启动日志生产者
- **THEN** 连接成功并继续写入 `iboot-logs`

#### Scenario: 旧缓冲不再可读

- **WHEN** 旧消息超过保留期或按 Runbook 完成清理
- **THEN** 消费者无法再读取含敏感 context 的旧消息

### Requirement: 日志安全回归

回归 MUST 静态检查三份日志配置都关闭 context 序列化，并在运行时确认登记的 context 字段不会出现在集中日志中。任一检查失败 MUST 使 CI 失败。

#### Scenario: 配置缺失时回归失败

- **WHEN** 任一 `logback-spring.xml` 的 `LogstashEncoder` 未关闭 context 序列化
- **THEN** 回归失败并指出缺失配置的文件

#### Scenario: 登记 context 字段不出现在日志中

- **WHEN** 产生一条新的结构化日志
- **THEN** Kafka/Elasticsearch 中查不到 `KAFKA_SASL_PASSWORD` 等登记字段

#### Scenario: 正常字段仍可用

- **WHEN** 回归查询同一请求的日志
- **THEN** 能按 `traceId` 与 `app` 找到记录
