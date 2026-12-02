# Design

## Context

现有同步入口是 `GraphController#sync`，只做 `ai:graph:use` 权限校验，然后把调用者令牌交给 `GraphSyncService`；快照由 `AdminOrgSnapshotClient` 分页读取 admin 的部门、用户、角色、菜单接口，最后 `Neo4jGraphRepository#replace` 在一个事务内整体替换图。admin 的 `/api/dept/list` 与 `/api/user/list` 受数据权限拦截器过滤，非超管只能取到可见部门范围内的数据。

`docs/zh/22` 已提示“使用超级管理员账号同步”，但代码没有强制。现有 `knowledge-graph` 规格只要求“以调用者身份执行”，没有规定快照必须是完整组织范围。

## Goals / Non-Goals

**Goals:**

- 非超级管理员无法触发全量同步，且在读取 admin 或写图之前失败。
- 超管同步行为、同步的原子性与幂等性保持不变。
- 只读查询与状态查询继续使用 `ai:graph:use`，不受影响。
- 失败关闭：权限范围服务不可用时同步失败，不用未过滤结果兜底。

**Non-Goals:**

- 不引入服务账号、Token Exchange 或代调用身份；同步仍使用调用者登录态。
- 不新增权限码、数据库迁移或菜单种子。
- 不改变图查询的数据权限过滤，也不实现增量同步或定时同步。
- 不解决“非超管能否查看图谱”的产品问题；只收紧全量写路径。

## Decisions

### 决策 1：在同步入口校验超级管理员，而不是新增权限码

在 `GraphController#sync` 调用 `PermissionScopeClient#fetchCurrentUserScope()`；`superAdmin()` 为 `false` 时抛出现有的 `GraphAccessDeniedException`（映射 403，`code=graph_access_denied`），不进入 `GraphSyncService`。`PermissionScopeUnavailableException` 继续映射 503，失败关闭。

理由：

- 数据范围问题的根因是“调用者的数据范围”与“全局图”不匹配；新增 `ai:graph:sync` 权限只能区分能力，不能保证快照完整，仍需超管校验。
- 复用现有 scope 客户端与异常映射，零迁移、零新权限码，改动面最小。
- 权限校验发生在读取 admin 之前，满足“非超管不触发下游读取与图写入”。

替代方案：

- 新增 `ai:graph:sync` 权限并只授予超管：仍需超管校验才能防止管理员把该权限授予受限角色，且增加迁移与菜单维护。
- 同步改用服务身份读取全量组织：违反现有规格“不得使用服务账号/提权身份”，且需要 Token Exchange 或内部令牌，超出本变更范围。
- 在 `GraphSyncService` 内校验：服务当前只接收 token，不持有用户上下文；放在控制器更贴近 HTTP 授权边界，也便于切片测试。

### 决策 2：把“超管”作为同步的前置条件写入规格

修改 `knowledge-graph` 的「同步以调用者身份执行」：保留调用者身份与 admin 侧校验，新增“全量同步仅限超级管理员；非超管在读取 admin 前被拒绝”。只读查询的 `ai:graph:use` 要求不变。

### 决策 3：测试在 Web 切片层覆盖授权，在服务层保留原有原子性测试

- `GraphControllerTest`：mock `PermissionScopeClient`，覆盖超管同步 200、非超管 403 且 `syncService` 未被调用、scope 不可用 503。
- `GraphSyncServiceTest`：保持现有“中途失败保持旧图”“重复同步幂等”覆盖，不重复授权逻辑。
- 不新增端到端测试；同步仍为手工运维动作。

## Risks / Trade-offs

- [非超管被 403 后无法自行同步] → 文档明确由超管执行；这是有意的权限收紧。
- [每次同步多一次 scope 查询] → 同步是低频手工动作；scope 客户端已有 60 秒缓存，额外开销可接受。
- [新晋升的超管在缓存过期前仍被拒绝] → 最多等待 60 秒重试；可在文档排障中说明。
- [scope 服务不可用时同步 503] → 失败关闭，符合“不得以未过滤结果兜底”的既有约束。
- [仅控制器校验可能被未来新入口绕过] → 在控制器 Javadoc 与规格中明确“同步入口必须先做超管校验”；新增入口时复用同一校验。

## Migration Plan

1. 先发布 `iboot-ai` 代码与测试；无数据库变更。
2. 回滚即回退本次提交；同步恢复为仅 `ai:graph:use` 校验，不影响已同步的图数据。
3. 发布后由超级管理员执行一次同步验证；非超管调用应得到 403。
