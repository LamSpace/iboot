# Design

## Context

审批提交通知已改为：workflow 在同一事务写 `biz_notification_outbox` → `OutboxRelay` 投递到 RocketMQ topic `iboot-notification`（tag 为事件类型）→ notify 的 `NotificationMessageListener` 反序列化为 `NotificationEventMessage` 并重建 `NotificationCommand`。生产方用 `NotificationCommand` + Jackson 2 序列化，消费方用 `NotificationEventMessage` + Jackson 2 反序列化，两侧各自维护 `NotificationEventType` 枚举。

现有 `notification` 规格的「通知事件消息契约」已规定载荷字段、消息键与标签、消费方重建要求。本次不改变运行时行为，只补契约测试并清理迁移遗留的 HTTP 配置与文档。

## Goals / Non-Goals

**Goals:**

- 用一份共享的规范载荷锁住生产方序列化与消费方反序列化，字段名或事件类型漂移时构建失败。
- 删除无人读取的通知 HTTP 配置与环境变量，修正跨服务调用清单和配置文档。
- 保留 notify 内部登记端点及其令牌配置，作为既有回滚路径。

**Non-Goals:**

- 不引入 Spring Cloud Stream binder、消息契约框架或远程契约仓库。
- 不改变 RocketMQ 主题、标签、消息键、重试或死信策略。
- 不修改 `NotificationCommand` / `NotificationEventMessage` 的字段或行为。
- 不清理历史验收记录中已过期的指标名（docs 23 的历史章节保持原样）。

## Decisions

### 决策 1：规范载荷放在 `iboot-kernel` 的资源目录

新增 `iboot-kernel/src/main/resources/contracts/messaging/approval-todo.json`，两侧测试通过 classpath 读取同一份文件。

理由：

- workflow 与 notify 都已依赖 `iboot-kernel`，无需新增模块、test-jar 或 POM 配置。
- 一份文件避免两侧手写 JSON 漂移；契约变更只有一个修改点。
- 资源是惰性的，不改变任何运行时行为。

替代方案：

- 新建 `iboot-contracts` 模块：边界更清晰，但为一个载荷新增 Maven 模块、CI 反应堆与文档成本过高。
- 各自维护 fixture 并加校验和：仍需复制，且校验本身是额外机制。
- 使用 Spring Cloud Contract 消息 DSL：当前没有 Spring Cloud Stream binder，且 docs 29 已声明消息契约不在 SCC 范围。
- 把 DTO 抽到 kernel 共享代码：会让业务事件模型进入公共库，形成编译期耦合，违背服务边界。

### 决策 2：生产方测试比对真实序列化结果，消费方测试消费同一载荷

- workflow 的 `OutboxNotificationPortTest` 增加用例：用生产构造器 `OutboxNotificationPort` + 真实 `ObjectMapper` 序列化一个固定命令，解析为 JSON 树后与共享载荷比对（忽略字段顺序）。
- notify 的 `NotificationMessageListenerTest` 把内联 JSON 替换为从 classpath 读取共享载荷；断言监听器成功重建 `NotificationCommand`，字段与载荷一致。
- 保留现有“重复投递稳定 eventId”“非法载荷失败”等用例。

### 决策 3：删除无读取方的配置，保留 notify 内部端点

- 删除 `iboot-system` 与 `iboot-workflow` 的 `iboot.notification.*` 块；删除 `docker/docker-compose.yml` 与 `.env.example` 中的 `IBOOT_NOTIFY_BASE_URL`。
- 保留 `iboot.notify.internal-token` 与 `IBOOT_NOTIFY_INTERNAL_TOKEN`：notify 的 `/internal/**` 登记端点仍在，作为发布回滚路径。
- 同步修正 `ServiceClientConfig`、`LeaveQuotaClientConfig` 的 Javadoc，去掉“向 notify 登记通知”的过时描述。

### 决策 4：文档按当前链路改写

- docs 23 的跨服务调用清单删除 `workflow → notify` 行，并在表后注明审批通知走 outbox + RocketMQ，不是同步服务调用。
- docs 10 §10.25 删除“管理端新增两项配置”表和过期的 `notification_trigger_failed_total` 描述；保留 notify 自身的 `iboot.notification.*` 渠道配置。
- docs 29 的未覆盖边表把 `workflow → notify` 从“消息契约未覆盖”改为“由共享载荷契约测试覆盖”，并说明不使用 SCC 消息 DSL 的原因。

## Risks / Trade-offs

- [kernel 生产 jar 多一份 JSON 资源] → 资源约 1 KB 且无代码引用，不影响启动与打包；若未来契约增多，再评估独立 contracts 模块。
- [共享载荷与真实命令仍可能语义漂移] → 测试锁定字段名与事件类型；参数含义由模板与 notify 的模板校验兜底。
- [删除 `IBOOT_NOTIFY_BASE_URL` 可能影响未知部署] → 仓库内已无读取方；环境变量本就可选，部署方设置也不会失败，只是不再生效。
- [历史文档仍出现过期指标名] → 只在当前配置与调用清单中修正，历史验收记录保留原样，避免改写证据。

## Migration Plan

1. 先合并测试与共享载荷，确认两侧测试通过。
2. 再删除配置与文档；无数据库或服务依赖变更。
3. 回滚即回退提交；notify 内部端点与令牌未删除，旧 HTTP 回滚路径仍可用。

## Open Questions

（无）
