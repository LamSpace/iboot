# Proposal

## Why

M3 要在 `sys_operate_log` 上引入分片，但 ShardingSphere-JDBC 5.5.3 与 Spring Boot 4.0.3 的兼容性没有官方结论：ShardingSphere 管理的 Groovy 4.0.22 / HikariCP 4.0.3 / SnakeYAML 2.2 与 Boot 4 管理的 Groovy 5.0.4 / HikariCP 7.0.2 / SnakeYAML 2.5 存在明显错位，社区 issue 也出现过 Boot 4 下 `!SHARDING` YAML 解析失败。直接改 8 个服务共同写入的审计表，会把依赖冲突、数据源、Seata、主键和读侧聚合的风险叠加在一起。

## What Changes

- 新增一个**临时 spike 工程** `spike/sharding-boot4/`：Boot 4.0.3 + JDK 25，主数据源保持 Druid，另建一个 ShardingSphere-JDBC 5.5.3 审计数据源，验证 4 个固定哈希分片与 Snowflake 主键。
- 验证范围：驱动启动与 YAML 解析、分片路由、`selectById`、分页 `ORDER BY ... LIMIT`、`COUNT`、`GROUP BY DATE()/HOUR()`、`LIKE`、Snowflake 主键、Druid/Seata 共存、MySQL TLS、Actuator health。
- 产出中英文 Spike 报告 `docs/{zh,en}/spike/sharding-boot4-report.md`，登记 Spike 索引，并更新 ROADMAP M3 状态。
- **不修改** `sys_operate_log`、`sys_job_log`、`sys_login_log` 的结构或生产配置；Spike 代码在报告完成后删除。
- 不引入新的运行时规格；Spike 只回答“JDBC 是否可行”，不改变任何服务行为。

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

（无。这是兼容性验证与报告，不改变规格行为；`.openspec.yaml` 已设置 `skip_specs: true`。）

## Impact

- 新增：`spike/sharding-boot4/`（临时工程）、`docs/zh|en/spike/sharding-boot4-report.md`。
- 更新：`docs/zh|en/spike/README.md` 索引、`ROADMAP.md` M3 状态；无服务代码、数据库迁移或生产配置变化。
- 依赖：仅 Spike 工程引入 ShardingSphere-JDBC 5.5.3、`shardingsphere-sharding-core`、MyBatis 4.0.1；不进入根 POM 或业务模块。
- 回滚：删除 Spike 工程与报告即可；测试数据库 `iboot_spike` 为临时库，验证后删除。
