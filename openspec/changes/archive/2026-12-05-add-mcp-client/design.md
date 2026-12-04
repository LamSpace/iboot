# Design

## Context

A1 技能库已完成，`iboot-ai` 的智能体工具由 `AgentToolRegistry` 静态收集容器中的 `AgentTool` Bean，`AgentRunService` 对写工具使用待确认动作与一次性授权。AgentScope Java 2.0.1 已内置 MCP 客户端（`McpClientBuilder`、`McpClientWrapper`、`McpTool`、`McpContentConverter`），底层 MCP SDK 0.17.0 已作为传递依赖出现在 `iboot-ai` 的依赖树中；Spring AI BOM 虽列出 MCP 模块，但当前未引入，另引入会形成第二套客户端栈。

本变更选择数据库 + 门户管理方式：MCP 服务在 `ai_mcp_server` 中维护，管理员可在页面增删改、刷新工具、查看错误，运行期按数据库状态动态注册。认证令牌不落库，只保存环境变量引用。

## Goals / Non-Goals

**Goals:**

- 受控接入外部 MCP 工具，全部进入既有白名单、权限、确认、审计与结果裁剪路径。
- 管理员可动态登记、启停、刷新 MCP 服务；工具发现与注销不需要重启服务。
- MCP 自报只读标记不可信，默认按写操作；只读必须由管理员显式放行。
- 只支持 SSE 与 Streamable HTTP，不提供 stdio 入口。
- 单个服务故障不影响 `iboot-ai` 启动、本地工具与其他服务。
- 令牌不落库、不进入日志与接口响应。

**Non-Goals:**

- MCP 的 Prompt、Resource、Sampling、Elicitation 能力。
- OAuth 动态注册、按用户透传 MCP 身份；v1 只支持服务级静态认证头。
- stdio 传输与任何子进程启动。
- 按 MCP 工具粒度配置本地权限码；v1 统一使用 `ai:mcp:use`。
- MCP 服务之间的工具编排、聚合或重试。

## Decisions

### 1. 复用 AgentScope MCP 客户端，不新增客户端栈

使用 `io.agentscope.core.tool.mcp.McpClientBuilder` 构建 `McpClientWrapper`：

- `SSE` → `sseTransport(url)`
- `STREAMABLE_HTTP` → `streamableHttpTransport(url)`
- 通过 `header(name, value)` 注入认证头，`timeout(...)` 与 `initializationTimeout(...)` 控制连接和调用超时。
- `customizeSseClient` / `customizeStreamableHttpClient` 设置 `followRedirects(NEVER)` 与连接超时。

不暴露 `stdioTransport`。不引入 `spring-ai-starter-mcp-client`，避免与 AgentScope 的 MCP SDK 形成双版本；spike 已用 `mvn dependency:tree -Dincludes=io.modelcontextprotocol.sdk` 确认只有 0.17.0（`mcp`、`mcp-core`、`mcp-json`、`mcp-json-jackson2` 同版本）。

**备选**：Spring AI MCP client starter。它提供类似的自动配置，但会新增一套客户端生命周期与自动配置，且当前本地仓库没有对应制品；与 AgentScope 的工具模型也需要二次适配。

### 2. 数据模型

新增 `ai_mcp_server`：

| 列 | 说明 |
|---|---|
| `id` | 自增主键 |
| `name` | 服务短名，`[a-z0-9][a-z0-9_-]{0,31}`，用于工具名前缀 |
| `url` | 仅 HTTP(S)，不含 userinfo/fragment |
| `transport` | `SSE` / `STREAMABLE_HTTP` |
| `enabled` | 是否参与启动加载与健康检查 |
| `headers_json` | 非敏感请求头 |
| `auth_header_name` | 认证头名称，如 `Authorization` |
| `auth_env_var` | 保存令牌的环境变量名 |
| `auth_prefix` | 前缀，如 `Bearer `，可为空 |
| `allowed_tools_json` | 管理员允许暴露的工具名数组；空表示不注册任何工具 |
| `read_only_tools_json` | 允许列表的子集，显式放行为只读 |
| `tools_json` | 最近一次发现结果快照（名称、描述、输入 Schema） |
| `tools_updated_at` | 快照更新时间 |
| `last_check_at` / `last_error` | 最近刷新结果 |
| `request_timeout_seconds` | 单次调用超时，默认 30 |
| `created_by` / `create_time` / `update_time` / `deleted` | 审计与逻辑删除 |

约束：`uk_mcp_name(name, deleted)`；`idx_mcp_enabled(enabled, deleted)`。不新建 `ai_mcp_tool` 表，工具快照存入 `tools_json`，减少迁移与联表；快照大小受 `max-tools-json-chars` 限制。

### 3. 动态工具注册

`AgentToolRegistry` 保留静态工具映射，新增并发动态映射：

- `registerDynamic(collection)` / `replaceDynamic(serverName, collection)`：先构建新映射并检查与静态工具、其他服务的冲突，再原子替换该服务的工具集合。
- `find`、`allowed`、`names` 同时查询静态与动态映射；读路径无锁。
- 冲突（名称重复、长度超限、非法字符归一化后重复）时整个服务的刷新失败，保留旧集合，记录错误。
- 注销只移除该服务的动态工具，不影响静态工具。

`McpServerRegistry` 负责每个服务的连接、发现、刷新与关闭：

- 启动时加载启用服务；失败只记录，不抛出。
- 管理端刷新与健康检查共用单服务锁，避免并发刷新。
- 健康检查按 `iboot.ai.mcp.health-interval-seconds`（默认 60）顺序执行；失败注销该服务工具，恢复后重新注册。
- 关闭时关闭所有 `McpClientWrapper`。

### 4. MCP 工具适配器

`McpAgentTool implements AgentTool`：

- `name()`：`mcp__<server>__<tool>`，其中工具名按 `[^A-Za-z0-9_.-]` 归一化为 `_`，总长度上限 96。
- `description()`：`[MCP:<server>] ` + 截断后的原始描述。
- `parameterSchema()`：把 `McpSchema.JsonSchema` 转为普通 Map，保留 `type`、`properties`、`required`、`additionalProperties`、`defs`、`definitions`；序列化大小超限时拒绝该工具。
- `readOnly()`：仅当工具在 `allowed_tools` 且同时在 `read_only_tools` 中返回 `true`；忽略 `annotations.readOnlyHint`。
- `requiredPermission()`：固定 `ai:mcp:use`。
- `execute()`：
  1. 缺少 `ai:mcp:use` → `denied`，不连接服务。
  2. 写工具且授权不匹配 → 用 `ToolArguments.canonicalJson/digest` 生成待确认动作，返回 `pending`，不连接服务。
  3. 调用 `client.callTool(原始工具名, 参数)`，`block(timeout)`；`isError=true` → `failed`。
  4. 用 `McpContentConverter` 提取文本；无文本时返回结构化内容的 JSON 摘要；最后交给 `ToolResultTrimmer`。

确认流程沿用 `AgentRunService.confirm`：待确认动作保存的是**对外工具名**，确认时从动态注册表找回适配器，授权匹配后执行；服务已下线时返回既有“待确认工具已不可用”冲突。

### 5. 认证与密钥

- 连接前用 Spring `Environment` 解析 `auth_env_var`（主要来自环境变量）。
- 值为空或缺失 → 刷新失败，记录 `last_error`，不使用匿名连接。
- 管理接口只返回 `auth_header_name`、`auth_env_var`、`auth_prefix`，不返回令牌值。
- `headers_json` 只允许非敏感头；文档明确禁止把令牌写入该字段。

### 6. 地址与 SSRF 约束

- 地址只能来自 `ai_mcp_server`，模型、用户消息、工具结果都不能提供地址。
- 只接受 `http` / `https`；拒绝 userinfo、fragment、非标准 scheme；URL 长度上限 512。
- 禁止 HTTP 重定向；连接/初始化/调用均有超时。
- 不限制 localhost/私网地址，因为本地开发需要连接本机 MCP 服务；风险由 `ai:mcp:manage` 管理权限与数据库白名单承担。

### 7. API 与权限

控制器挂在 `/api/ai/mcp/servers`：

| 操作 | 权限 |
|---|---|
| 查询列表、查看工具快照 | `ai:mcp:manage` |
| 新建、修改、删除、刷新 | `ai:mcp:manage` |
| 智能体运行中调用 MCP 工具 | `ai:mcp:use` |

主要端点：`GET /`、`POST /`、`GET /{id}`、`PUT /{id}`、`DELETE /{id}`、`POST /{id}/refresh`、`GET /{id}/tools`。刷新返回服务视图与 `lastError`，配置校验错误返回 400，管理权限缺失返回 403。新增/修改/删除/刷新使用 `@Log`，请求与响应都不包含令牌。

### 8. 门户

新增 `/ai/mcp-servers` 页面与菜单 `9813`：

- 列表展示名称、地址、传输、启用状态、工具数、最近检查时间与错误。
- 新建/编辑表单包含名称、地址、传输、启用、非敏感请求头 JSON、认证头/环境变量/前缀、允许工具与只读工具。
- 「刷新」获取最新工具后，允许工具与只读工具使用多选；只读工具只能从允许工具中选择。
- 保存前校验服务名 slug、URL 与工具集合关系。
- 智能体管理页复用 `/api/ai/agent/tools`，MCP 工具注册后自动出现在工具白名单选项中，无需改页面。

### 9. 迁移与配置

新增 `V23__ai_mcp.sql`：

- 建 `ai_mcp_server` 表与索引。
- 菜单 `9813`「MCP 服务」挂在 `9800` 下，权限 `ai:mcp:manage`；`9814`–`9818` 为查询、新增、修改、删除、刷新按钮；`9819` 为 `ai:mcp:use` 授权按钮；授权给 `role_id=1`。
- `scripts/mysql-table-grants.tsv` 增加 `iboot_ai ai_mcp_server INSERT,UPDATE,DELETE`。
- 迁移只做前向变更；回滚靠关闭 `iboot.ai.mcp.enabled` 并保留表。

全局配置：

| 配置 | 默认值 | 说明 |
|---|---|---|
| `iboot.ai.mcp.enabled` | `false` | MCP 客户端总开关 |
| `health-interval-seconds` | `60` | 健康检查间隔；0 表示关闭定时检查 |
| `connect-timeout-seconds` | `5` | 建连超时 |
| `request-timeout-seconds` | `30` | 默认调用超时，可被服务级覆盖 |
| `max-tools-json-chars` | `262144` | 工具快照与 Schema 总大小上限 |
| `max-tool-description-chars` | `2000` | 进入模型上下文的工具描述上限 |

### 10. 测试策略

1. **Spike（先做）**：
   - `mvn dependency:tree` 确认只有一个 MCP SDK 版本。
   - 用假 `McpClientWrapper` 在 32 个虚拟线程 × 50 次调用下验证共享客户端与每请求新 `Toolkit` 无串扰。
   - 确认测试用假 MCP 服务的实现方式：优先用 `com.sun.net.httpserver` 实现最小 SSE/Streamable HTTP JSON-RPC 服务；若协议细节过多，再评估 test-scope 依赖 `mcp-spring-webmvc`。
2. **单元测试**：工具名归一化与冲突、Schema 转换、读写判定、权限拒绝、待确认与确认执行、错误/超时映射、结果裁剪。
3. **注册表测试**：发现、允许列表过滤、刷新替换、失败注销、恢复重注册、并发刷新单飞、关闭清理。
4. **服务与控制器测试**：CRUD、URL/传输校验、环境变量缺失、令牌不回显、权限 403、刷新结果。
5. **集成测试**：本地假 MCP 服务端到端覆盖 `initialize → tools/list → tools/call`，验证只读直调、写工具确认、服务宕机不影响普通对话。
6. **E2E 回归**：`scripts/regress/mcp-client.sh` 启动本地假 MCP 服务，经管理 API 登记并刷新，把工具加入智能体白名单，验证读调用、写确认、停服后的故障隔离。
7. **回归**：后端测试、前端构建/ lint / UI 检查、文档双语检查、`openspec validate --strict`。

### 11. 风险

- **AgentScope MCP 客户端并发**：`McpClientWrapper.initialize()` 的 `initialized` 是普通 volatile，重复初始化可能竞争；通过单服务锁保证只初始化一次，spike 锁定调用并发行为。
- **同步阻塞**：`AgentTool.execute` 是同步契约，适配器用 `block(timeout)`；确认工具调用发生在 AgentScope 的非事件循环线程，spike 验证虚拟线程下无死锁。
- **动态注册表读写并发**：使用不可变映射构建后替换，读路径无锁；刷新失败保留旧集合或整体注销，避免半更新。
- **工具 schema 成本**：Schema 与描述计入模型 token；通过大小上限与描述裁剪控制，并沿用现有配额。
- **第三方工具语义不可信**：全部默认写操作，管理员只读放行；结果按不可信文本处理，提示注入防护仍由 `ai-agent` 既有要求覆盖。
- **环境变量运维**：令牌必须注入服务进程；缺失时刷新失败并在页面展示，不静默降级。
- **健康检查误判**：暂时性失败会注销工具；间隔与超时可调，恢复后自动重新注册。

## Migration Plan

1. 执行 `iboot-db-init` 应用 `V23`，创建表、菜单与授权。
2. 重新构建并启动 `iboot-ai`，默认 `iboot.ai.mcp.enabled=false`，确认既有功能不受影响。
3. 构建门户，发布 MCP 服务页面。
4. 打开 MCP 开关，登记一个本地假服务并刷新，验证工具注册、只读调用、写确认与故障隔离。
5. 回滚：关闭 `iboot.ai.mcp.enabled`，回退 `iboot-ai` 与门户版本；保留 `ai_mcp_server` 表，不影响旧版本运行。
