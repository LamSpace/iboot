# Tasks

## 1. 事件、数据模型与仓储

- [x] 1.1 在 `AgentTriggerEvent` 增加 `JOB_FAILED("job")`，补充解析与来源匹配测试；验证 `iboot-kernel` 测试通过。

- [x] 1.2 新增 V26 迁移，为 `ai_agent_trigger_run` 增加 `principal_type`、`principal_id`；更新 `SchemaMigratorTest` 的迁移数并验证迁移测试通过。

- [x] 1.3 扩展 `AgentTriggerRecord`、`AgentTriggerRepository`、`AgentTriggerView` 的主体字段与读写映射；验证仓储集成测试覆盖 `user_id=0` 与主体字段。

- [x] 1.4 为现有触发记录补充 `principal_type=user`、`principal_id=<userId>` 的落库测试；验证用户触发行为不变。

## 2. job 失败 Hook 与服务触发

- [x] 2.1 在 `AgentTriggerProperties` 增加 `failure.enabled`、`failure.cooldown-seconds`、`failure.daily-limit`，并在 `application.yml` 提供环境变量映射；验证配置绑定测试覆盖默认值与越界值。

- [x] 2.2 在 `AgentTriggerClient` 增加 `triggerService(...)`，使用 `ServiceTokenClient` 获取服务令牌并异步上报；验证单元测试覆盖成功、令牌失败、AI 不可用、开关关闭与无用户上下文。

- [x] 2.3 新增 `JobFailureAnalysisService`：失败判定、`eventId=job:failed:<jobId>:<logId>`、变量只含 `jobId/logId`、Redis 冷却与每日上限；验证冷却、上限、抑制指标与 AI 失败隔离测试。

- [x] 2.4 修改 `AbstractQuartzJob.after` / `saveJobLog`，在失败日志保存成功且拿到 `logId` 后调用分析服务；验证成功不触发、保存失败不触发、分析异常不影响任务结果。

- [x] 2.5 在 `.env.example`、`docker/docker-compose.prod.yml` 与 `scripts/dev-init.sh` 登记失败分析开关、冷却与上限；验证默认关闭且配置可覆盖。

## 3. AI 服务主体触发与可见性

- [x] 3.1 修改 `InternalAgentTriggerController`，服务主体使用 `getCurrentClientId()` 作为 caller，用户主体继续使用 `getCurrentAct()`；验证服务令牌与用户令牌的 caller 测试。

- [x] 3.2 在 `AgentTriggerApplicationService` 写入 `principal_type`/`principal_id`，并拒绝服务主体上报审批事件或其他来源；验证服务主体触发、来源不匹配与用户触发回归测试。

- [x] 3.3 扩展 `AgentTriggerRepository.findBySourceRef` 与 `AgentTriggerApplicationService.find/list` 的可见性规则：用户记录按发起人隔离，`source=job` 的服务记录对 `job:log` 可见；验证正反向权限测试。

- [x] 3.4 调整 `AgentTriggerController` 方法级权限为 `ai:agent:use` 或 `job:log`，实际可见性仍由服务层校验；验证只持有 `job:log` 的用户可查询任务分析、不能查询其他来源记录。

- [x] 3.5 在 AI 配置示例与文档中增加 `source=job`、`event=JOB_FAILED` 的只读智能体定义，`required-permission: job:log`；验证示例可被配置绑定测试加载。

## 4. 服务主体读取任务日志

- [x] 4.1 在 job 的 `DataScopeInterceptor` 增加服务主体显式放行分支；验证服务主体读取日志不查询用户数据范围。

- [x] 4.2 验证服务主体仍受 `@PreAuthorize('job:log')` 约束，缺少权限返回 403；验证用户路径的数据权限过滤没有放宽。

- [x] 4.3 增加服务令牌访问 `/api/job/**` 与内部写端点的拒绝测试；验证服务主体只读取内部只读日志。

- [x] 4.4 在 `job-scheduling` 与 `service-principal` 文档中登记该例外的范围、调用方与撤销边界；验证双语文档检查通过。

## 5. 前端、指标与配置文档

- [x] 5.1 在 `iboot-portal` 增加触发查询 API，并在 `JobView.vue` 日志详情对话框增加“AI 分析”区块（状态、结果摘要、主体类型、刷新）；验证前端构建通过。

- [x] 5.2 在 `docs/zh/10-后端配置详解.md` 与 `docs/en/10-backend-configuration.md` 登记失败分析开关、冷却、每日上限、服务令牌 scope 与 AI 触发定义；验证双语文档检查通过。

- [x] 5.3 在 `docs/zh/11-可观测性设计.md` 与 `docs/en/11-observability.md` 登记 `JOB_FAILED` 触发、抑制、失败与配额指标及告警建议；验证双语文档检查通过。

- [x] 5.4 在 `docs/zh/22-AI 工作台操作指南.md` 与 `docs/en/22-ai-workbench-guide.md` 增加任务失败分析的操作与边界说明；验证双语文档检查通过。

## 6. 契约、集成与全栈验证

- [x] 6.1 增加 AI provider 契约：服务令牌上报 `JOB_FAILED` 返回 202/200/204，审批事件被拒绝；验证 provider 契约测试通过。

- [x] 6.2 增加 job consumer 契约：`triggerService` 成功、服务令牌失败、AI 拒绝与 AI 不可用；验证消费者契约测试通过。

- [x] 6.3 增加 Testcontainers 集成测试：真实 Quartz 失败任务产生 JobLog 与触发记录，运行包含 `query_job_logs`，冷却期内不重复；验证集成测试通过。

- [x] 6.4 新增 `scripts/regress/agent-trigger-job-failure.sh`，覆盖失败触发、`job:log` 查询、冷却抑制、网关 404、服务令牌越权拒绝与手动分析；验证脚本通过。

- [x] 6.5 运行 `iboot-kernel`、`iboot-auth`、`iboot-ai`、`iboot-job`、`iboot-db-init` 相关测试；验证无失败、无新增跳过。

- [x] 6.6 运行 `openspec validate add-job-failure-agent-analysis --strict` 与双语文档检查；验证通过。

## Workflow follow-up

- 归档变更提案并在归档前确认 `ai-agent-triggers`、`job-scheduling`、`service-principal` 主规格已同步。
- 新建功能分支提交、开 PR 合并到 master。
