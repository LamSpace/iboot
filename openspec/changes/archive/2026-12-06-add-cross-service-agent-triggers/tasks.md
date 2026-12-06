# Tasks

## 1. Auth 令牌链

- [x] 1.1 在 `JwtTokenVerifier` 增加 subject 验签模式（跳过受众校验，保留签名、过期与算法校验），并让 `TokenExchangeSubjectResolver` 使用该模式；运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel,iboot-auth -am -Dtest=JwtTokenVerifierTest,TokenExchangeSubjectResolverTest test`，验证派生令牌可作为 subject，非法签名与已撤销会话仍失败
- [x] 1.2 在 `AuthServerProperties.TokenExchange.ExchangeClient` 增加 `allow-derived-subject`（仅 `iboot-ai` 打开），在 `AuthServerProperties.TokenExchange` 增加 `max-act-depth`；运行 `TokenExchangeAuthenticationProviderTest`，验证非受信任客户端提交带 `act` 的令牌被拒绝
- [x] 1.3 修改 `TokenExchangeAuthenticationProvider.issueToken` 保留嵌套 `act` 调用链，并记录链深度；运行 `TokenExchangeAuthenticationProviderTest`，验证两跳交换后最外层为 `iboot-ai`、内层保留 `iboot-workflow`
- [x] 1.4 在 `iboot-auth` 登记 `iboot-workflow` 交换客户端（受众 `iboot-ai`），为 `iboot-job` 增加 `iboot-ai` 受众，并把 `iboot-workflow` 加入 `/oauth2/token` 服务间调用方；更新 `.env.example`、`scripts/dev-init.sh`、`docker/docker-compose.prod.yml`，运行 `AuthorizationServerConfigTokenExchangeClientTest` 与 `scripts/regress/token-exchange.sh` 验证
- [x] 1.5 在 `JwtAuthenticationFilter.buildPrincipal` 中暴露 `act` 声明，供触发端点校验来源；运行 `JwtAuthenticationFilterTest` 验证派生令牌 principal 含 `act`、普通登录令牌不含
- [x] 1.6 更新 `docs/zh|en/10` 的令牌交换配置与链式交换说明、`docs/zh|en/30` 的调用链边界；运行 `python3 scripts/check_docs_i18n.py` 验证双语文档一致

## 2. AI 触发定义与数据

- [x] 2.1 在 `AiProperties.Agent` 下增加 `triggers` 配置（开关、变量长度上限、定义列表），启动时校验事件、来源、agentId 与模板；运行 `AgentTriggerPropertiesTest` 验证非法定义使启动失败
- [x] 2.2 新增 `iboot-db-init/src/main/resources/db/migration/V25__ai_agent_trigger.sql`，创建 `ai_agent_trigger_run`（`event_id` 唯一、来源/业务引用/用户/运行/状态/结果摘要）；并更新 `scripts/mysql-table-grants.tsv` 为 `iboot_ai` 授予该表写权限；运行 `AgentTriggerIntegrationTest` 的迁移用例验证表结构与唯一约束
- [x] 2.3 新增 `AgentTriggerRepository` 与领域记录，支持按 `eventId` 插入、按 `triggerId`/`runId` 查询、更新状态与结果；运行仓储单元测试与 MySQL Testcontainers 用例，验证重复 `eventId` 不新增记录
- [x] 2.4 更新 `docs/zh|en/10` 的 `iboot.ai.agent.triggers.*` 配置说明与示例；运行 `python3 scripts/check_docs_i18n.py` 验证

## 3. AI 触发服务与端点

- [x] 3.1 实现 `AgentTriggerApplicationService`：按 `act` 映射来源、匹配定义、校验所需权限、加载 Agent、拒绝含写工具的白名单、按 `eventId` 幂等、渲染仅含引用的 Prompt、异步订阅运行并累积结果；运行 `AgentTriggerApplicationServiceTest` 覆盖正常、无定义、重复、写工具拒绝、配额失败
- [x] 3.2 新增 `InternalAgentTriggerController`（`POST /internal/agent-triggers/runs`，`@Hidden`）：校验 JWT、`ai:agent:use`、`act` 与来源匹配；运行 `InternalAgentTriggerControllerTest` 覆盖 202/200/204/400/401/403/409/429
- [x] 3.3 新增查询接口 `GET /api/ai/agent/triggers/{id}` 与按来源/业务引用查询，按用户隔离；运行 `AgentTriggerQueryControllerTest` 验证本人可见、他人不可见
- [x] 3.4 增加 `agent_trigger_total` 与 `agent_trigger_run_total` 指标；运行 `AiMetricsTest` 或 Micrometer 断言，验证 accepted/no_definition/duplicate/rejected/failed 与运行状态标签
- [x] 3.5 在 `iboot-ai` 的 `service-authorization.extra-rules` 增加 `/internal/agent-triggers/**` → `["iboot-workflow","iboot-job"]`；运行 `ServiceAuthorizationPolicyTest`，验证 workflow/job 通过、其他证书 403
- [x] 3.6 在网关回归中增加 `/internal/agent-triggers/**` 不匹配外部路由的用例，并覆盖 `/internal/agent-triggers/runs` 经网关 404；运行 `GatewayRoutingTest` 验证
- [x] 3.7 更新 `docs/zh|en/22` 的跨服务触发章节、`docs/zh|en/11` 的指标与告警、`docs/zh|en/30` 的内部端点边界；运行 `python3 scripts/check_docs_i18n.py` 验证

## 4. Workflow 触发

- [x] 4.1 在 `iboot-workflow` 增加 `AgentTriggerProperties` 与 `AgentTriggerClient`（令牌交换到 `aud=iboot-ai`、短超时、异常吞掉并记指标）；运行 `AgentTriggerClientTest` 与 `MockRestServiceServer` 用例，验证请求路径、派生令牌与失败不抛出
- [x] 4.2 在 `ApprovalController` 的提交、通过、驳回成功后调用触发客户端，事件分别为 `APPROVAL_SUBMITTED`/`APPROVAL_APPROVED`/`APPROVAL_REJECTED`，变量只放 `applicationId`；运行 `ApprovalControllerTest` 验证成功触发一次、业务失败不触发、AI 失败不影响接口返回
- [x] 4.3 保持 `InternalAgentToolApprovalController` 无触发，运行 `InternalAgentToolApprovalControllerTest` 新增断言，验证内部工具批准不产生触发
- [x] 4.4 增加 `iboot.security.token-exchange`（`iboot-workflow`）、`iboot.agent-trigger` 配置与密钥环境变量，更新 `.env.example`、`scripts/dev-init.sh`、Compose；运行启动检查或配置测试，验证缺少密钥时不阻断业务启动、触发失败关闭
- [x] 4.5 更新 `docs/zh|en/10` 的 workflow 触发配置、`docs/zh|en/22` 的审批触发说明、`docs/zh|en/30` 的调用链；运行 `python3 scripts/check_docs_i18n.py` 验证

## 5. Job 分析动作

- [x] 5.1 在 `iboot-job` 增加 `AgentTriggerClient`（复用既有 `TokenExchangeClient`，受众 `iboot-ai`）；运行 `AgentTriggerClientTest` 验证派生令牌、路径、超时与失败吞噬
- [x] 5.2 新增 `POST /api/job/{id}/analyze`，要求 `job:log`，取该任务最近一条 `JobLog`，把 `jobId`/`logId` 作为变量触发 `JOB_ANALYZE_REQUESTED`；运行 `JobControllerTest` 验证无日志 400/404、正常触发一次、AI 失败不影响响应
- [x] 5.3 运行 `InternalAgentToolJobControllerTest` 新增断言，验证内部工具触发任务或查询日志不产生新的触发
- [x] 5.4 更新 `docs/zh|en/22` 的任务分析说明与 `docs/zh|en/10` 的 job 触发配置；运行 `python3 scripts/check_docs_i18n.py` 验证

## 6. 契约与集成验证

- [x] 6.1 为 `/internal/agent-triggers/runs` 增加 provider contract，并在 workflow/job 增加 consumer 测试；运行 `mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-ai -DskipTests install` 后运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-workflow,iboot-job clean test`，验证契约通过
- [x] 6.2 新增 `AgentTriggerIntegrationTest`（Testcontainers MySQL + `SchemaMigrator`）：覆盖正常触发、重复 `eventId`、写工具拒绝、配额失败、会话撤销、结果可查；运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai -Dtest=AgentTriggerIntegrationTest test`
- [x] 6.3 新增 `scripts/regress/agent-trigger.sh` 全栈脚本：审批通过后查触发与运行、重复事件不新增、网关 404、非 workflow/job 证书 403、错误 `aud` 401、提示注入不产生写操作、AI 停止时审批仍成功；用 `scripts/dev-init.sh` 启动后运行脚本
- [x] 6.4 在 `AgentEvaluationReplayTest` 增加触发场景：只选只读工具、拒绝写工具、注入内容不扩权、不进入待确认；运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai -Dtest=AgentEvaluationReplayTest test`
- [x] 6.5 运行完整验证：`openspec validate --strict`、`openspec validate --specs`、受影响模块全量测试（以 `IBOOT_TLS_CERT_DIR=$PWD/docker/certs` 与 `MYSQL_SSL_PARAMS='useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=utf8'` 运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel,iboot-auth,iboot-ai,iboot-workflow,iboot-job,iboot-gateway -am test`）与 `python3 scripts/check_docs_i18n.py`，确认全部通过

## Workflow follow-up

- 在功能分支提交并推送，使用 `gh pr create --base master --head <branch>` 创建 PR。
- CI 通过后使用 `gh pr merge <number> --merge --delete-branch` 合并，并更新本地 `master`。
- 合并后归档本变更，同步主规格并运行 `openspec validate --specs`。
