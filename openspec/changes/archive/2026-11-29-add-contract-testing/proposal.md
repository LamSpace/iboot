# Proposal

## Why

现有的 `api-contract-regression` 是提供者视角的全量 OpenAPI 快照与运行时回归：它只能在拉起全栈后发现问题，且把无关的结构变化与真正的消费者破坏一视同仁。跨服务调用缺少一道在**构建期**验证「消费者期望仍被提供者满足」的机制——workflow 调 system 的请假额度、gateway 路由到 auth/system 这两条边目前只有手写桩测试，提供者改字段时构建不会失败。

## What Changes

- 引入 Spring Cloud Contract 5.0.3（BOM 托管 5.0.0，但其 `convert` 目标与 Maven 3.9.16 不兼容；同时将 RestAssured 提升到 7.0.0 以适配 Spring Framework 7），在提供者模块编写 HTTP 契约，由插件生成并执行提供者验证测试；契约被破坏时提供者构建失败。
- 契约覆盖两条关键服务边：
  - `workflow → system`：请假额度 `POST /internal/leave/quota/deduct` 与 `GET /internal/leave/quota`，含 `X-Internal-Token`、`TX_XID` 与统一响应结构。
  - `gateway → auth/system`：认证路由 `POST /api/auth/logout` 与系统域 `GET /api/auth/scope` 的路径、白名单与响应信封。
- 消费者侧使用 stub-runner 验证真实客户端与网关路由：workflow 用现有 `HttpLeaveQuotaClient` 对契约桩发起调用；gateway 用 `lb://` 路由把契约桩注册为服务实例。
- CI 在 `regress.yml` 的 PR 构建任务中增加契约门禁；本地用同一条 Maven 命令可复现。
- 修正 ROADMAP M1 的服务边表述：`workflow → notify` 实际是 outbox + RocketMQ 事件，不存在 HTTP 调用；第二条契约边改为 `workflow → system`。
- 同步更新双语文档（`docs/zh`、`docs/en` 与 `docs/en/i18n-lock.json`）及 ROADMAP 的 M1 状态。

## Capabilities

### New Capabilities

- `consumer-driven-contracts`: 以消费者期望为契约、由提供者构建验证、消费者用契约桩测试的跨服务契约机制，并作为持续集成门禁。

### Modified Capabilities

无。`api-contract-regression` 的提供者快照、路由覆盖、冒烟与权限矩阵行为不变；新能力与其边界互补。

## Impact

- Maven：根 `pom.xml` 增加 SCC 插件版本属性；`iboot-system`、`iboot-auth` 增加契约插件与提供者测试支撑；`iboot-workflow`、`iboot-gateway` 增加 stub-runner 测试依赖。
- 测试：新增契约文件、提供者基类与消费者契约测试；不改变生产代码行为。
- CI：`.github/workflows/regress.yml` 增加契约测试步骤。
- 文档：`docs/zh` 与 `docs/en` 对应文档、`docs/en/i18n-lock.json`、`ROADMAP.md`。
