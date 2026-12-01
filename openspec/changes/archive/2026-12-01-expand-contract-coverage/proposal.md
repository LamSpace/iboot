# Proposal

## Why

现有消费者驱动契约只覆盖 `workflow → system` 的额度扣减/查询和 `gateway → auth/system` 的认证路由。另有两条真实跨服务边没有契约：

- `ai`、`monitor`、`file`、`job` 四个服务都直接调用 `system` 的 `GET /api/auth/scope`，各自解析 `data.data` 中的 `userId`、`superAdmin`、`dataScope`、`deptId`、`visibleDeptIds`。
- `workflow` 通过 TCC 调用 `system` 的 `POST /internal/leave/quota/transfer/try`，属于事务关键路径，目前只有单元测试。

提供者删除或改名这些响应字段时，提供者构建不会失败，问题会推迟到运行时。趁 SCC 工具链刚落地，把这两条边纳入同一套契约与 CI 门禁，边际成本最低。

## What Changes

- 复用 `iboot-system` 现有的 `auth/scope.yml` 契约覆盖 ai/monitor/file/job 四个消费者；移除该契约的 `Accept-Version` 请求头匹配，使请求形状与内部客户端真实调用一致（网关消费者测试仍可发送该头）。
- 在 ai/monitor/file/job 增加消费者契约测试：用 `com.iboot:iboot-system:1.0.0:stubs` 桩调用真实 `PermissionScopeClient`，断言各自解析出的 `userId`、`superAdmin`、`dataScope`、`deptId`、`visibleDeptIds`。
- 新增 `leave-quota/transfer-try.yml` 提供者契约；扩展 `SystemContractBase` 以挂载 `InternalLeaveQuotaTransferController` 并 mock `LeaveQuotaTransferTccAction`。
- 在 workflow 增加划转 Try 的消费者契约测试：绑定全局事务 XID，调用真实 `HttpLeaveQuotaTransferClient`，断言成功响应被接受。
- 更新 CI 契约步骤、文档 29（中英）、ROADMAP 与 i18n 锁文件。
- 非目标：`ai → system` 管理端接口与 `ai → job` 备份接口（P2）；gateway 其余路由（P3）；`workflow → notify` 消息契约；远程 stub 仓库；SCC 插件 Realm 与提供者测试 `clean` 相关的工程折衷。

## Capabilities

### New Capabilities

无。本变更扩展现有能力，不引入新的规格目录。

### Modified Capabilities

- `consumer-driven-contracts`: 扩展已覆盖的服务边与共享提供者接口的消费者范围，增加额度划转 Try 边；既有契约原则（只断言消费者依赖字段、提供者构建期验证、消费者用桩验证、CI 门禁、与全量回归保持边界）不变。

## Impact

- 提供者：`iboot-system` 的契约资源与 `SystemContractBase`。
- 消费者：`iboot-ai`、`iboot-monitor`、`iboot-file`、`iboot-job`、`iboot-workflow` 的测试依赖、surefire 配置与契约测试。
- CI：`.github/workflows/regress.yml` 增加消费者契约步骤。
- 文档：`docs/zh/29-消费者驱动契约测试.md`、`docs/en/29-consumer-driven-contract-testing.md`、双语 README、`docs/en/i18n-lock.json`、`ROADMAP.md`。
