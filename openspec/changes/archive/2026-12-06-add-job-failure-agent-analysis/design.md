# Design

## Context

见 `proposal.md - Why`。A4b-2a 已提供服务令牌、资源端服务主体识别与链式交换；本变更复用这些能力，不再新增身份机制。当前需要接入的代码点：

- `AbstractQuartzJob.after` 在 Quartz 线程保存 `JobLog`，没有请求上下文。
- `AgentTriggerClient` 只支持从当前请求读取用户令牌。
- `InternalAgentTriggerController` 用 `getCurrentAct()` 作为 caller，服务令牌没有 `act`。
- `AgentTriggerRepository` 只按 `user_id` 查询，触发记录没有主体类型字段。
- job 的 `DataScopeInterceptor` 对任何有 `userId` 的主体都会查询用户数据范围，`userId=0` 的服务主体会被 fail-closed 拒绝。
- `QuotaService` 按 `userId` 统计，`userId=0` 可用，会消耗系统保留用户的配额桶。

## Goals / Non-Goals

**Goals:**

- 任务失败日志保存后自动、异步触发只读分析，不影响任务结果。
- 使用 `iboot-job` 服务主体，不冒充用户、不引入长期 bearer。
- 防止失败循环造成模型费用风暴。
- 让持有 `job:log` 的运维人员能看到任务分析结果。
- 保持 A4b-1 的用户触发、手动分析、审批触发与只读约束不回归。

**Non-Goals:**

- 不做站内通知、独立分析页面、按任务单独开关。
- 不做定时重试队列、失败分析的自动修复或写操作。
- 不把服务主体数据权限例外扩展到 `/api/**` 或写端点。
- 不改变 A4b-2a 的令牌格式、受众与交换规则。
- 不新增权限码或菜单。

## Decisions

### D1：在 `AbstractQuartzJob.after` 保存日志后触发

`after` 已经有完整的 `Job` 与 `JobLog`，且失败状态明确；在 `saveJobLog` 成功拿到 `logId` 后调用 `JobFailureAnalysisService.analyze(jobLog)` 即可。Quartz Listener 需要重复判断任务状态并拿不到同一份日志对象，否决。

触发必须是旁路：

- `saveJobLog` 返回保存后的 `JobLog`；保存失败或没有 ID 时跳过分析。
- 分析服务内部捕获所有异常，只记录日志与指标。
- 不等待 AI 响应，使用现有虚拟线程执行器异步发送。

### D2：新增服务触发方法，不复用用户触发路径

`AgentTriggerClient` 增加 `triggerService(event, sourceRef, eventId, variables)`：

- 不读取 `SecurityContext` 或请求头。
- 调用 `ServiceTokenClient.token("iboot-ai", scopes)` 获取服务令牌。
- scopes 至少包含 `ai:agent:use`、`job:list`、`job:log`，使 AI 能把服务令牌继续交换为 `aud=iboot-job` 的日志读取令牌。
- 失败只计 `iboot.agent.trigger.client` 指标，不抛出。

用户触发方法保持不变；审批服务不感知本变更。

### D3：冷却与每日上限放在 job 侧

在 `JobFailureAnalysisService` 中使用 Redis：

- 冷却键：`iboot:job:failure:analysis:cooldown:<jobId>`，`SETNX` + TTL，默认 600 秒。
- 每日计数：`iboot:job:failure:analysis:daily:<jobId>:<yyyyMMdd>`，默认 20 次，TTL 1 天。
- 先取冷却，再取每日计数；任一不满足则记录 `suppressed` 指标并返回。
- Redis 不可用时跳过触发并计指标，不阻塞任务，也不 fail-open 发起 AI 请求。

放在 job 侧的收益是：在产生网络请求和模型费用之前就抑制；AI 侧仍用 `event_id` 做最终幂等。

备选：只在 AI 侧限流。它无法阻止大量失败请求打到 AI，且每个请求仍要获取服务令牌，否决为首版主控。

### D4：触发记录增加主体字段，任务分析按 `job:log` 可见

V26 为 `ai_agent_trigger_run` 增加：

```
principal_type varchar(16) NOT NULL DEFAULT 'user'
principal_id   varchar(64) NULL
```

- 用户触发写 `principal_type=user`、`principal_id=<userId>`。
- 服务触发写 `principal_type=service`、`principal_id=<clientId>`，`user_id=0`。
- `AgentTriggerRecord`、`AgentTriggerView`、仓储 SQL 与测试同步。
- `find`：记录属于当前用户，或记录为 `job` 来源服务主体且调用者持有 `job:log`。
- `list`：用户记录按 `user_id` 过滤；`source=job` 时额外包含服务主体记录，前提是调用者持有 `job:log`。
- `AgentTriggerController` 的权限从单一 `ai:agent:use` 放宽为 `ai:agent:use` 或 `job:log`，实际可见性仍由服务层校验，避免只给 `job:log` 的运维看不到结果。

### D5：服务主体读取任务日志时显式跳过用户数据权限

`DataScopeInterceptor` 增加：

```java
if (SecurityUtils.isServicePrincipal()) {
    return invocation.proceed();
}
```

边界：

- 该分支只对服务主体生效，且服务令牌在过滤器层已拒绝 `/api/**`，只能进入内部路径。
- 内部日志端点仍有服务间授权（仅 `iboot-ai` 证书）、`@PreAuthorize("hasAuthority('job:log')")` 与受众校验。
- 该例外只覆盖只读查询；内部写端点仍受原权限与确认语义约束。
- 用户查询保持原数据权限路径，不受影响。

备选：为服务主体创建系统用户并复用数据权限。它会把服务身份重新伪装成用户、污染用户表，否决。

### D6：结果展示采用最小任务详情区块

首版在 `JobView.vue` 的日志详情对话框中增加“AI 分析”区块：

- 打开日志详情时按 `source=job&sourceRef=<jobId>` 查询触发记录。
- 展示最新记录的状态、结果摘要、主体类型与完成时间；提供刷新按钮。
- 不新增独立页面、不新增菜单、不发送站内通知。

### D7：事件与变量

新事件 `JOB_FAILED`，来源 `job`。幂等键：

```
job:failed:<jobId>:<logId>
```

变量只放 `{jobId, logId}`。异常堆栈、日志正文和任务参数都不进入 Prompt 变量；智能体通过 `query_job_logs` 读取原始日志，继续受 `ToolResultTrimmer` 的裁剪与敏感字段屏蔽。

## Risks / Trade-offs

- **服务主体跳过数据权限被扩大** → 只在过滤后的内部只读路径生效；增加“服务令牌访问 `/api/**` 被拒绝”“写端点被拒绝”测试。
- **失败风暴消耗模型费用** → 冷却 + 每日上限 + 全局配额；默认关闭；抑制指标可告警。
- **`userId=0` 配额桶被耗尽** → 首版接受，服务分析失败会记录 `quota_exceeded`；后续可增加系统专用配额。
- **日志保存失败导致无法分析** → 跳过并记录指标，不伪造 ID，不重试写日志。
- **服务触发记录对普通用户不可见** → 只对 `job:log` 开放；其他用户仍按原隔离规则。
- **AI 定义缺失** → 返回无操作，不创建记录；job 侧仍消耗一次冷却窗口，避免反复请求。
- **`AbstractQuartzJob` 非 Spring Bean** → 继续使用现有 `SpringUtils.getBean` 模式；分析服务始终注册，内部判断开关。

## Migration Plan

1. 发布 V26 与 AI/Job 代码；`iboot.agent-trigger.failure.enabled` 默认 `false`，行为不变。
2. 配置 AI 触发定义 `source=job, event=JOB_FAILED` 与只读智能体。
3. 开启 `IBOOT_AGENT_TRIGGER_JOB_FAILURE_ENABLED=true`，逐步验证。
4. 回滚：关闭开关即可停止自动分析；V26 只增列，可保留。
5. 全栈回归覆盖服务授权、mTLS、服务令牌、冷却、可见性与手动分析。

## Open Questions

无。
