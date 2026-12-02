# Tasks

## 1. 共享消息载荷与生产方契约测试

- [x] 1.1 新增 `iboot-kernel/src/main/resources/contracts/messaging/approval-todo.json`，字段为 `eventId`、`eventType`、`templateCode`、`recipientId`、`params`，值与现有审批待办事件一致；验证：文件可被 Jackson 解析，`mvn -pl iboot-kernel compile` 通过
- [x] 1.2 在 `OutboxNotificationPortTest` 增加用例：用真实 `ObjectMapper` 序列化固定 `NotificationCommand`，解析为 JSON 树后与共享载荷比对（忽略字段顺序）；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-workflow test -Dtest=OutboxNotificationPortTest` 通过
- [x] 1.3 确认生产方仍写入稳定 `eventId`、`eventType`、`templateCode` 与 `params`；验证：现有 `persistsPendingEventWithStableIdAndPayload` 用例仍通过

## 2. 消费方契约测试

- [x] 2.1 把 `NotificationMessageListenerTest` 的内联 JSON 替换为从 classpath 读取共享载荷；验证：测试从 `contracts/messaging/approval-todo.json` 读取并成功重建 `NotificationCommand`
- [x] 2.2 保留并复核非法载荷、重复投递与登记失败用例；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-notify test -Dtest=NotificationMessageListenerTest` 通过
- [x] 2.3 增加断言：共享载荷中的 `eventType` 必须能被消费方枚举解析；验证：新增用例在未知事件类型时失败，已知类型时成功

## 3. 清理过期 HTTP 配置与 Javadoc

- [x] 3.1 删除 `iboot-system/src/main/resources/application.yml` 与 `iboot-workflow/src/main/resources/application.yml` 中的 `iboot.notification.*` 块；验证：`grep -rn 'iboot.notification.base-url' iboot-system iboot-workflow` 无结果，服务启动配置不因缺失项报错
- [x] 3.2 删除 `docker/docker-compose.yml` 与 `.env.example` 中的 `IBOOT_NOTIFY_BASE_URL`，保留 `IBOOT_NOTIFY_INTERNAL_TOKEN`；验证：`grep -rn 'IBOOT_NOTIFY_BASE_URL' . --exclude-dir=.git --exclude-dir=target` 无结果
- [x] 3.3 更新 `ServiceClientConfig`、`LeaveQuotaClientConfig` 的 Javadoc，改为描述额度服务调用；验证：`grep -n 'notify' iboot-workflow/src/main/java/com/iboot/workflow/infrastructure/config/*.java` 无过时描述，`mvn -pl iboot-workflow compile` 通过

## 4. 文档

- [x] 4.1 更新 `docs/zh/23-微服务底座操作指南.md` 与 `docs/en/23-microservice-foundation-guide.md`：跨服务调用清单删除 `workflow → notify` 行，表后注明审批通知走 outbox + RocketMQ；验证：清单与 §14 的 outbox 描述一致
- [x] 4.2 更新 `docs/zh/10-后端配置详解.md` 与 `docs/en/10-backend-configuration.md` §10.25：删除“管理端新增两项配置”表与过期指标描述，保留 notify 自身渠道配置；验证：中英文段落对应
- [x] 4.3 更新 `docs/zh/29-消费者驱动契约测试.md` 与 `docs/en/29-consumer-driven-contract-testing.md`：未覆盖边表中的 `workflow → notify` 改为“由共享载荷契约测试覆盖”，说明不采用 SCC 消息 DSL 的原因；验证：中英文对应
- [x] 4.4 运行 `python3 scripts/check_docs_i18n.py`；验证：退出码 0

## 5. 集成验证

- [x] 5.1 运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-workflow,iboot-notify test -Dtest='OutboxNotificationPortTest,NotificationMessageListenerTest'`；验证：全部通过
- [x] 5.2 运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-system,iboot-workflow -DskipTests package`；验证：配置删除后两服务可打包
- [x] 5.3 运行 `openspec validate align-notification-event-boundary --strict`；验证：通过

## Workflow follow-up

- 实现完成并合并后归档变更。
- 在 M2 复盘报告中登记“通知事件契约已由共享载荷测试覆盖”。
