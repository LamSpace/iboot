# Proposal

## Why

AI 智能体工具通过 `AdminApiClient`、`AdminOrgSnapshotClient` 与 `JobApiClient` 调用 system、monitor、job 的多个管理端接口。这些调用目前没有契约：提供者删除或改名 `roleIds`、`menuIds`、`total` 等字段时，提供者构建不会失败，问题会推迟到智能体运行时。

规划契约时还发现一个真实寻址缺陷：`/api/log/login/list` 实际由 `iboot-monitor` 提供，网关也把 `/api/log/**` 路由到 monitor，但 AI 客户端把它发往 `iboot-system`。本变更在补契约的同时修正该目标服务，避免契约按错误的服务边固化。

## What Changes

- 在 `iboot-system` 增加 `ai` 工具调用的契约：`GET /api/user/list`、`GET /api/dept/list`、`GET /api/menu/list`、`GET /api/role/list`、`GET /api/role/{id}`，并扩展提供者基类。
- 在 `iboot-monitor` 增加 `GET /api/log/login/list` 契约与独立契约基类，新增 `monitor` Maven 契约 profile。
- 修正 AI 登录日志调用目标：新增 `iboot.ai.agent.monitor-base-url` 与 `monitorRestClient`，`AdminApiClient.queryLoginLogs` 改走 monitor。
- 在 `iboot-job` 增加 `GET /api/monitor/backup/summary` 与 `POST /api/monitor/backup/records` 契约与契约基类，新增 `job` Maven 契约 profile。
- 在 `iboot-ai` 增加消费者契约测试：用 system、monitor、job 的桩调用真实 `AdminApiClient`、`AdminOrgSnapshotClient` 与 `JobApiClient`。
- CI 安装 system/auth/monitor/job 桩，执行 provider 契约测试与 AI 消费者测试；同步文档 29、10/22（新增 `monitor-base-url`）、ROADMAP 与 i18n 锁。
- 非目标：gateway 其余路由、`auth` 的 JWKS 边、RocketMQ 消息契约、远程 stub 仓库、SCC 插件 Realm 与提供者测试 `clean` 的工程折衷。

## Capabilities

### New Capabilities

无。本变更扩展现有能力。

### Modified Capabilities

- `consumer-driven-contracts`: 增加 AI 工具下游接口（system 管理端、monitor 登录日志、job 备份）的契约覆盖，并要求消费者调用目标与提供者服务一致。

## Impact

- 提供者：`iboot-system`、`iboot-monitor`、`iboot-job` 的契约资源、契约基类与 Maven `contract` profile。
- 消费者：`iboot-ai` 的 `AdminApiClient`、`AdminOrgSnapshotClient`、`JobApiClient` 配置与契约测试。
- CI：`.github/workflows/regress.yml` 增加 monitor/job 桩安装与 AI 消费者步骤。
- 文档：`docs/zh/29-消费者驱动契约测试.md`、`docs/en/29-consumer-driven-contract-testing.md`、`docs/zh/10-后端配置详解.md`、`docs/en/10-backend-configuration.md`、`docs/zh/22-AI 工作台操作指南.md`、`docs/en/22-ai-workbench-guide.md`、`ROADMAP.md`、`docs/en/i18n-lock.json`。
