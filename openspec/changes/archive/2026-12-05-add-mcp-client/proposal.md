# Proposal

## Why

A1 技能库已完成，AI 工作台的下一步是安全接入外部工具。MCP 服务能快速扩展工具面，但外部服务自报的只读标记不可信、地址与工具名由第三方控制，直接接入会绕过现有的工具白名单、权限与写操作二次确认。A2 要在不改变既有 `AgentTool` 治理模型的前提下，把 MCP 工具纳入同一套权限、确认、审计、配额与故障隔离。

## What Changes

- 新增 `ai_mcp_server` 表与技能库同级的治理入口：名称、地址、传输方式、启用状态、非敏感请求头、认证环境变量引用、工具发现快照、允许工具与显式只读工具、最近检查时间与错误。
- 新增权限码 `ai:mcp:use`（运行期调用 MCP 工具）与 `ai:mcp:manage`（维护 MCP 服务），配套菜单、按钮与管理员授权。
- 使用项目已有的 AgentScope MCP 客户端（`McpClientBuilder` / `McpClientWrapper`，底层 MCP SDK 0.17.0 已随 AgentScope 传递依赖）实现连接与工具发现；只允许 SSE 与 Streamable HTTP，不提供 stdio 配置入口。
- 新增动态 MCP 工具注册：服务启用或刷新后连接、发现工具并注册到 `AgentToolRegistry`；对外工具名为 `mcp__<server>__<tool>`；与本地工具或其他服务器冲突时失败关闭。
- 新增 `McpAgentToolAdapter implements AgentTool`：所有 MCP 工具默认按写操作处理，只有管理员在服务器配置中显式列入只读工具才可免确认；写操作复用现有待确认动作、参数摘要与一次性授权流程。
- 新增管理 API 与门户「MCP 服务」页面：增删改查、测试/刷新工具、查看最近错误与发现到的工具，并按工具选择允许列表与只读列表。
- MCP 服务不可达或初始化失败不阻断 `iboot-ai` 启动与普通对话；健康检查失败时注销该服务的工具，恢复后重新注册。
- 认证令牌不落库：数据库只保存请求头名称、前缀与环境变量名，连接时从环境变量解析；缺失时失败关闭并在管理页面显示原因。
- 数据迁移、每服务授权矩阵、双语文档与回归测试同步更新；ROADMAP A2 在实施完成后移入已完成。

## Capabilities

### New Capabilities

- `ai-mcp`: MCP 服务配置与治理、传输约束、地址与工具名约束、动态工具发现与注册、健康检查、故障隔离、运行期权限与写操作确认。

### Modified Capabilities

- `ai-agent`: 外部 MCP 工具纳入统一工具治理；MCP 自报只读标记不可信；MCP 服务故障不影响普通对话与既有工具。

## Impact

- 代码：`iboot-ai`（MCP 领域、仓储、注册表、适配器、应用服务、控制器、动态工具注册）、`iboot-portal`（MCP 服务页面、API 与 i18n）。
- 数据：新增 Flyway 迁移（`ai_mcp_server`、菜单/权限种子）；`scripts/mysql-table-grants.tsv` 增加 `iboot_ai` 写授权。
- 接口：新增 `/api/ai/mcp/servers/**`；智能体配置接口返回的工具清单中会出现 MCP 工具。
- 依赖：复用 AgentScope 传递的 MCP SDK 0.17.0，不新增第二套 MCP SDK；若 spike 发现需要显式声明，必须锁定同一版本。
- 文档：`docs/zh` / `docs/en` 的 AI 工作台、功能模块、数据库、配置与架构文档，`README.md`、`ROADMAP.md`。
- 无新增中间件、无云资源依赖；测试使用本地假 MCP 服务。
