# Proposal

## Why

`sys_operate_log` 是 8 个服务共同写入、监控与系统服务共同读取的共享审计表。Spike 已证明
ShardingSphere-JDBC 5.5.3 可以在 Boot 4 / JDK 25 上运行，但真实写路径是 8 个 JVM 经内核
`JdbcTemplate` 直写，Spike 没有覆盖无主键插入、多 JVM 主键唯一性、数据权限拦截器与第二套
MyBatis 工厂。把数据迁移、读路径与 8 份配置和分片基础设施一次性做完，风险会叠加；
先交付可关闭的基础设施，才能在不改变现有行为的前提下验证真实写路径。

## What Changes

- 在 `iboot-kernel` 增加可选的审计数据源：ShardingSphere-JDBC 逻辑表 `sys_operate_log`
  路由到 4 个物理分片，Snowflake 生成主键。
- 审计数据源由 `AuditDataSourceProvider` 持有，不注册 `DataSource` / `JdbcTemplate` Bean，
  避免改变各服务主数据源与主模板的自动配置结果。
- 新增 `iboot.audit.*` 配置，默认关闭；URL、账号、口令默认继承主数据源，兼容
  `spring.datasource.druid.*` 与 `spring.datasource.*` 两种配置形态。
- `KernelLoggingAutoConfiguration` 在启用时优先使用审计数据源，未启用时保持现有主数据源写入。
- 增加单元测试与 Testcontainers 集成测试：真实 `JdbcTemplate` 无 id 插入、4 分片路由、
  按 id 详情、分页/聚合/按时间删除、多写入方主键唯一。
- 本变更不建分片表、不改 monitor/system 读路径、不在任何服务开启开关；这些属于后续
  M3b-2 变更。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `operation-logging`: 增加“可选独立审计分片数据源”的写入契约，明确默认关闭、
  不劫持主数据源、独立于 Seata、失败可观测。

## Impact

- 代码：`iboot-kernel`（日志自动配置、新增审计数据源配置与提供者）、根 `pom.xml`
  （ShardingSphere 版本管理）。
- 依赖：6 个 ShardingSphere 模块 + HikariCP 经 `iboot-kernel` 传递到 8 个业务服务；
  `commons-lang3` 对齐 Boot 4 管理的 3.19.0（ShardingSphere 需要 `Strings`）。必须在 POM
  显式声明，不依赖传递依赖。
- 配置：新增 `iboot.audit.*`，默认关闭；现有服务配置无需改动。
- 运行时：开关关闭时行为不变；开启时审计连接池独立于 Druid/Seata 主数据源。
- 后续：M3b-2 负责 V21 迁移、物理分片表、monitor/system 读路径、授权与开启开关。
