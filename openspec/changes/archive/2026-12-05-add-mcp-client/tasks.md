# Tasks

## 0. Spike 与测试基础设施

- [x] 0.1 运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai dependency:tree -Dincludes=io.modelcontextprotocol.sdk`，确认依赖树只有 MCP SDK 0.17.0；若出现第二个版本，先收敛再继续；验证：命令输出只包含一个版本，并把结论写入 design.md 的 Context
- [x] 0.2 新增 `McpClientConcurrencyTest`：用假 `McpClientWrapper` 在 32 个虚拟线程 × 50 次调用下共享同一客户端、每次新建参数表，断言无串扰、无异常；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai -Dtest=McpClientConcurrencyTest test` 通过
- [x] 0.3 实现测试用假 MCP 服务 `FakeMcpServer`（基于 `com.sun.net.httpserver`，最小 SSE JSON-RPC：initialize、tools/list、tools/call），用 AgentScope `McpClientBuilder.sseTransport` 做一次发现与调用；验证：新增 spike 测试完成 initialize → listTools → callTool，确认测试选型成立

## 1. 数据模型与配置

- [x] 1.1 新增 `iboot-db-init/src/main/resources/db/migration/V23__ai_mcp.sql`：建 `ai_mcp_server` 表与索引；插入菜单 9813–9819 与 `sys_role_menu` 授权；验证：本地 db-init 执行迁移成功，`information_schema` 能查到表、索引与菜单
- [x] 1.2 新增 `McpSchemaMigrationTest`：覆盖表、唯一索引、菜单 9813–9819、`role_id=1` 授权与重复迁移幂等；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai -Dtest=McpSchemaMigrationTest test` 通过
- [x] 1.3 在 `scripts/mysql-table-grants.tsv` 增加 `iboot_ai ai_mcp_server INSERT,UPDATE,DELETE`；在 `docs/zh|en/07` 登记 `ai_mcp_server` 表；验证：`grep ai_mcp_server scripts/mysql-table-grants.tsv` 有输出，双语文档检查通过
- [x] 1.4 实现 MCP 领域模型：`McpTransport`、`McpServer`、`McpToolDescriptor`、`McpServerStatus`、工具名归一化与 URL/名称校验；验证：单元测试覆盖 SSE/Streamable HTTP 合法、stdio/非 HTTP(S)/userinfo/fragment/重名/非法工具名被拒绝
- [x] 1.5 实现 `AiMcpServerRepository`（`JdbcTemplate`）：按启用状态查询、CRUD、逻辑删除、刷新结果写回；验证：`AiMcpServerRepositoryTest` 使用 Testcontainers MySQL 覆盖查询、更新与删除
- [x] 1.6 新增 `McpProperties` 并绑定 `iboot.ai.mcp.*`（enabled、健康间隔、连接/调用超时、快照与描述上限），更新 `application.yml`；验证：配置绑定测试与 `McpPropertiesTest` 通过

## 2. 动态注册与工具适配

- [x] 2.1 扩展 `AgentToolRegistry` 支持动态工具：按服务原子替换、读路径无锁、与静态/其他服务冲突时失败关闭；验证：扩展 `AgentToolRegistryTest` 覆盖注册、替换、注销、冲突与并发读写
- [x] 2.2 实现 `McpAgentTool implements AgentTool`：工具名前缀与归一化、Schema 转换与大小限制、描述截断、`ai:mcp:use` 权限、默认写操作、显式只读、待确认/确认执行、错误与超时映射、结果裁剪；验证：`McpAgentToolTest` 覆盖只读、写确认、绕过拒绝、自报只读被忽略、权限拒绝、错误与超时
- [x] 2.3 实现 `McpServerRegistry`：启动加载、单服务锁、SSE/Streamable HTTP 连接、初始化与工具发现、允许列表过滤、刷新替换/失败注销、健康检查、关闭清理；验证：`McpServerRegistryTest` 用假 wrapper 覆盖发现、过滤、刷新、失败、恢复与并发刷新
- [x] 2.4 实现 `McpServerApplicationService`：CRUD、URL/传输/工具集合校验、环境变量认证解析、刷新与状态视图；验证：`McpServerApplicationServiceTest` 覆盖 CRUD、令牌不回显、环境变量缺失失败关闭、只读工具必须是允许工具
- [x] 2.5 实现 `/api/ai/mcp/servers/**` 控制器与 DTO：`ai:mcp:manage` 管理权限、刷新/工具端点、`@Log` 审计、错误码映射；验证：`McpServerControllerTest` 覆盖无权限 403、创建、刷新失败返回可辨识错误、响应不含令牌
- [x] 2.6 更新 `docs/zh|en/22` 的 MCP 服务章节（配置字段、权限、工具发现、写确认、故障隔离、错误码）与 `docs/zh|en/10` 的 `iboot.ai.mcp.*` 配置；验证：`scripts/check-docs-i18n.sh` 通过

## 3. 门户

- [x] 3.1 新增 `iboot-portal/src/api/mcp.ts` 与路由 `/ai/mcp-servers`，菜单组件指向 `ai/McpServerView`；验证：`cnpm run build` 通过，路由可访问
- [x] 3.2 实现 `McpServerView.vue`：服务列表、新建/编辑、启停、删除、刷新、工具快照、允许工具与只读工具多选；验证：`cnpm run build` 与 `cnpm run lint` 通过
- [x] 3.3 补充 `locales/zh-CN/ai.json` 与 `locales/en-US/ai.json` 的 MCP 服务文案；验证：`cnpm run build` 与 `cnpm run check:ui` 通过
- [x] 3.4 确认智能体管理页能列出已注册 MCP 工具并加入白名单；验证：本地刷新假 MCP 服务后，`/api/ai/agent/tools` 返回 `mcp__*`，页面无需改代码即可选择

## 4. 集成与回归

- [x] 4.1 新增 `FakeMcpServer` 的集成测试：用真实 AgentScope MCP 客户端完成发现、只读调用、写工具待确认、确认后执行；验证：`McpServerIntegrationTest` 通过
- [x] 4.2 新增故障隔离集成测试：MCP 服务停止后刷新/调用失败、工具注销、普通对话与本地工具仍可用、恢复后重新注册；验证：`McpServerFailureIsolationTest` 通过
- [x] 4.3 新增 `scripts/regress/fake-mcp-server.py` 与 `scripts/regress/mcp-client.sh`：登记服务、刷新、把工具加入智能体白名单、读调用、写确认、停服隔离；验证：在 `dev-init.sh` 环境跑通并通过 `reg_summary`
- [x] 4.4 更新 `README.md`、`ROADMAP.md`（A2 移入已完成）与 `docs/zh|en/01`、`docs/zh|en/03`、`docs/zh|en/04` 的能力描述；验证：`scripts/check-docs-i18n.sh` 通过
- [x] 4.5 运行后端全量测试：`IBOOT_TLS_CERT_DIR=<repo>/docker/certs mvn -s /home/lam/repo/settings.xml -pl iboot-ai,iboot-db-init -am test`；验证：测试全部通过
- [x] 4.6 运行前端与文档检查：`cd iboot-portal && cnpm run build && cnpm run lint && cnpm run check:ui`，再于仓库根执行 `scripts/check-docs-i18n.sh`；验证：命令均退出 0
- [x] 4.7 运行 `openspec validate add-mcp-client --strict`；验证：无错误与警告

## Workflow follow-up

- 上线前用现有云端评测基线跑「启用 MCP 工具 / 不启用」对照，确认本地工具选择准确率未被 MCP Schema 扰动；该步骤需要真实模型配额，不阻塞本地实现与验收。
- 实施与验收完成后归档该变更。
