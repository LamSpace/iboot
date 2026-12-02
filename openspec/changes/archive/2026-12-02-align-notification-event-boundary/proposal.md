# Proposal

## Why

M2 边界复盘发现，审批通知从“HTTP 登记”迁移到“outbox + RocketMQ”后，边界资产没有同步收口：

- `iboot-system` 与 `iboot-workflow` 的 `application.yml` 仍保留无人读取的 `iboot.notification.base-url` / `internal-token`，Compose 与 `.env.example` 也继续注入 `IBOOT_NOTIFY_BASE_URL`。
- `docs/zh/23` 的跨服务调用清单仍登记 `workflow → notify 审批通知登记`，`docs/zh/10` 仍称“管理端调用通知服务内部端点”，`ServiceClientConfig` 的 Javadoc 仍以通知登记为例。
- 生产方 `NotificationCommand` 与消费方 `NotificationEventMessage` / `NotificationEventType` 是两份独立定义；双方单测各自构造 JSON，没有任何测试锁住真实线上载荷。字段或事件类型不一致时，只有运行时消费失败并重试到死信才会暴露。

现有 `notification` 规格已定义消息必须包含 `eventId`、`eventType`、`templateCode`、`recipientId`、`params`，本次不需要改变规格行为，只需把契约测试与过期配置补齐。

## What Changes

- 删除 `iboot-system`、`iboot-workflow` 中无人读取的 `iboot.notification.*` 配置；清理 Compose 与 `.env.example` 中不再被任何服务读取的 `IBOOT_NOTIFY_BASE_URL`（保留 notify 内部端点仍在使用的 `IBOOT_NOTIFY_INTERNAL_TOKEN`）。
- 修正 `ServiceClientConfig`、`LeaveQuotaClientConfig` 的 Javadoc，使其描述当前的额度调用，而不是已删除的通知 HTTP 调用。
- 在 `iboot-kernel` 增加一份规范的审批待办事件 JSON 载荷；工作流生产方测试用真实 `ObjectMapper` 序列化并与之比对，通知消费方测试从同一载荷反序列化并重建登记命令。两侧测试共同锁住线上消息契约。
- 更新 `docs/zh/23` / `docs/en/23` 的跨服务调用清单与通知章节、`docs/zh/10` / `docs/en/10` 的配置说明，以及 `docs/zh/29` / `docs/en/29` 的消息契约覆盖范围。
- 不新增权限码、数据库迁移或运行时依赖；不改变审批、outbox、RocketMQ 或通知投递行为。

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

（无。现有 `notification` 规格已经规定消息字段与重建要求，本次只补契约测试并清理过期配置，属于验证与文档收口。）

## Impact

- 配置：`iboot-system`、`iboot-workflow` 的 `application.yml`；`docker/docker-compose.yml`、`.env.example` 中的 notify 基础地址注入。
- 测试：`iboot-workflow` 的 outbox 载荷测试、`iboot-notify` 的监听器测试；新增 `iboot-kernel` 测试资源。
- 文档：docs 10、23、29 的中英文版本；不涉及 API、数据库或外部依赖变化。
- 回滚：回退配置与文档改动即可恢复原状；契约测试失败会阻断构建，不会影响运行时。
