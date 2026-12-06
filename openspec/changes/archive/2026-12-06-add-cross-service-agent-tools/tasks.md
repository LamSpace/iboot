# Tasks

## 1. 安全与配置基础

- [x] 1.1 在 `iboot-system`、`iboot-monitor`、`iboot-job`、`iboot-workflow` 的 `service-authorization.extra-rules` 增加 `/internal/agent-tools/**` 仅允许 `iboot-ai`；验证：配置/策略测试断言 `iboot-ai` 通过、其他服务 CN 被拒绝。
- [x] 1.2 收窄 `iboot-system` 的 `/internal/**` 白名单为 `/internal/leave/quota/**`；验证：额度端点无 JWT 仍可用，`/internal/agent-tools/**` 无 JWT 返回 401。
- [x] 1.3 在认证服务为 `iboot-ai` 交换客户端增加 `iboot-workflow` 受众；验证：令牌交换测试可签发 `aud=iboot-workflow`，未登记受众仍被拒绝。
- [x] 1.4 在 `AiProperties.Agent` 增加 workflow base URL 并在 `application.yml` / `application-test.yml` 配置；验证：配置绑定测试断言默认值与环境变量覆盖。

## 2. system 与 monitor 内部工具端点

- [x] 2.1 新增 `iboot-system` 的 `/internal/agent-tools/system/users`，复用用户列表查询；验证：MockMvc 覆盖 200、无 JWT 401、缺少 `user:list` 403。
- [x] 2.2 新增 `iboot-monitor` 的 `/internal/agent-tools/monitor/login-logs`；验证：MockMvc 覆盖 200、无 JWT 401、缺少 `loginlog:list` 403。
- [x] 2.3 若用户列表查询组装仍在公开 Controller，下沉到应用服务并保持公开接口行为不变；验证：`UserController` 既有测试与内部端点测试同时通过。
- [x] 2.4 把 AI `AdminApiClient` 的用户与登录日志请求改到内部路径，保持 scope 与结果裁剪不变；验证：客户端测试断言 URL、受众与派生令牌 scope。

## 3. job 内部工具端点与既有备份工具迁移

- [x] 3.1 新增 `/internal/agent-tools/job/backups/summary` 与 `POST /internal/agent-tools/job/backups`；验证：控制器测试覆盖 `backup:record:list` / `backup:record:create` 与 401/403。
- [x] 3.2 新增 `/internal/agent-tools/job/list`、`/internal/agent-tools/job/{id}/logs`、`/internal/agent-tools/job/{id}/run`；验证：控制器测试覆盖 `job:list` / `job:log` / `job:run` 与数据范围。
- [x] 3.3 AI `JobApiClient` 改走内部路径并增加任务列表、日志、立即执行方法；验证：客户端测试断言路径、受众与 scope。
- [x] 3.4 新增 `query_jobs`、`query_job_logs`、`run_job` 工具；验证：工具测试覆盖本地权限预检、只读无副作用、写工具停在待确认、确认后执行一次。
- [x] 3.5 回归既有 `query_backup_summary` 与 `trigger_backup`；验证：现有工具测试更新内部路径后全部通过。

## 4. workflow 内部工具端点与审批工具

- [x] 4.1 新增 `/internal/agent-tools/approval/todo`、`/{id}`、`/{id}/approve`、`/{id}/reject`；验证：控制器测试覆盖 200、无 JWT 401、缺少 `approval:approve` 403、驳回意见为空 400。
- [x] 4.2 新增 `WorkflowApiClient`，以 `aud=iboot-workflow` 与 `approval:approve` scope 调用内部端点；验证：客户端测试断言受众、scope 与失败映射。
- [x] 4.3 新增 `query_approval_todo`、`query_approval_detail`、`approve_leave`、`reject_leave` 工具；验证：工具测试覆盖权限预检、写工具待确认、确认后执行一次、重复确认不再执行。
- [x] 4.4 内部写端点加操作审计注解，标题带「智能体工具」前缀；验证：审计测试断言用户、操作与结果被记录。

## 5. 网关、服务授权与跨服务回归

- [x] 5.1 网关路由测试断言 `/internal/agent-tools/**` 不匹配任何外部路由并经网关返回 404；验证：`GatewayRoutingTest` 新用例。
- [x] 5.2 服务授权策略测试断言 `/internal/agent-tools/**` 只允许 `iboot-ai`；验证：`ServiceAuthorizationPolicyTest` 新用例。
- [x] 5.3 在确定性回放/评测集增加审批与任务用例，覆盖写确认与权限拒绝硬门禁；验证：`AgentEvaluationReplayTest` 新用例通过。
- [x] 5.4 运行受影响模块全量测试；验证：`IBOOT_TLS_CERT_DIR="$PWD/docker/certs" MYSQL_SSL_PARAMS="useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=utf8" mvn -s /home/lam/repo/settings.xml -pl iboot-ai,iboot-workflow,iboot-job,iboot-system,iboot-monitor,iboot-auth,iboot-gateway -am test` 全部通过。

## 6. 文档与国际化

- [x] 6.1 更新 `docs/zh/22` 与 `docs/en/22`，新增 A4a 章节：内部端点、权限、工具清单、确认与边界；验证：文档命令可直接执行，`check_docs_i18n.py` 通过。
- [x] 6.2 更新 `docs/zh/10` 与 `docs/en/10`，说明 workflow base URL、交换受众、service-authorization 规则与本地限制；验证：`check_docs_i18n.py` 通过。
- [x] 6.3 更新 `docs/zh/30` 微服务边界与 `docs/zh/11` 可观测性说明中与工具端点、审计相关的段落；验证：`check_docs_i18n.py` 通过。
- [x] 6.4 运行 `python3 scripts/check_docs_i18n.py`；验证：检查通过且无新增未翻译段落。

## Workflow follow-up

- 按项目评审要求归档本变更，并同步主规格。
