# Proposal

## Why

定时任务失败后目前只有执行日志，运维需要人工打开日志、判断原因并决定后续动作。A4b-2a 已落地服务主体身份，使没有用户令牌的 Quartz 执行也能安全地触发只读智能体；A4b-2b 把这条链路接到任务失败事件上，让失败分析自动发生，同时保持业务执行、日志保存和 AI 可用性之间的故障隔离。

## What Changes

- `iboot-job` 在任务失败日志保存成功后，异步向上报 `JOB_FAILED`；使用 `client_credentials` 服务令牌触发，不依赖用户请求上下文。
- 增加失败分析开关、按任务冷却与每日上限；被抑制、AI 不可用或定义缺失时只记录指标，不影响任务结果与日志。
- `iboot-ai` 接受 `iboot-job` 服务主体上报的 `JOB_FAILED`，只允许 `source=job` 的只读智能体，审批事件仍拒绝服务主体。
- 触发记录增加主体类型与主体标识；任务服务发起的分析可按 `sourceRef=jobId` 被持有 `job:log` 的用户查询，其他用户仍只能查询自己的触发记录。
- `iboot-job` 的只读内部日志端点对服务主体放行用户数据范围过滤；该例外只适用于 `/internal/agent-tools/**` 的只读路径，且仍校验受众、服务间授权、`@PreAuthorize` 与 scope。
- 任务日志详情页增加最小“AI 分析”区块，展示最新状态与结果摘要；首版不做站内通知。
- V26 为 `ai_agent_trigger_run` 增加 `principal_type` 与 `principal_id`。
- 补充指标、配置、操作文档与全栈回归脚本。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `ai-agent-triggers`: 增加服务主体触发、任务失败事件、防风暴、服务运行可见性与主体审计字段。
- `job-scheduling`: 增加失败自动分析、非阻塞与幂等、冷却与每日上限，以及服务主体读取执行日志的边界。
- `service-principal`: 增加服务主体读取内部只读数据的范围约束，明确不得绕过提供方授权或访问用户接口。

## Impact

- `iboot-job`：失败 Hook、服务触发客户端、冷却与每日上限、数据权限例外、配置与测试。
- `iboot-ai`：服务主体 caller 解析、触发记录主体字段、任务失败事件、结果可见性、测试。
- `iboot-kernel`：`AgentTriggerEvent` 增加 `JOB_FAILED`。
- `iboot-db-init`：V26 增加触发记录主体字段；`SchemaMigratorTest` 更新迁移数。
- `iboot-portal`：任务日志详情页增加 AI 分析展示；不新增独立页面。
- 配置与文档：任务失败分析开关、冷却、每日上限、AI 触发定义示例、服务令牌 scope、指标说明。
- 无新表、无新权限码、无站内通知、无按任务单独开关。
