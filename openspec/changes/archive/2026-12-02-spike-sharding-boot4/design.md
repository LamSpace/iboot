# Design

## Context

`sys_operate_log` 由 8 个服务经 `iboot-kernel` 的 `OperateLogRecorder` 异步写入，由 `monitor` 查询、`system` 做 Dashboard/Statistics 聚合。所有服务共用一个物理库 `iboot`，表所有权在 `iboot-monitor`，写入是既有登记的例外。

Boot 4.0.3 管理的依赖与 ShardingSphere-JDBC 5.5.3 期望的版本不一致：

| 依赖 | Boot 4.0.3 | ShardingSphere 5.5.3 |
|---|---|---|
| Groovy | 5.0.4 | 4.0.22 |
| HikariCP | 7.0.2 | 4.0.3 |
| SnakeYAML | 2.5 | 2.2 |
| Jackson | BOM 3.0.4 | 2.16.1 |

ShardingSphere 官方 Spring Boot 文档只给出 driver 方式，没有声明 Boot 4 支持；社区 issue #39336 在 Boot 4.1 上出现过 `Invalid tag: !SHARDING`，维护者表示未在 Boot 4 复现。因此必须先做隔离的 spike。

## Goals / Non-Goals

**Goals:**

- 证明或证伪：Boot 4.0.3 + JDK 25 下，ShardingSphere-JDBC 5.5.3 能启动、解析 `!SHARDING` YAML 并完成 4 分片读写。
- 验证 `selectById`、分页 `ORDER BY ... LIMIT`、`COUNT`、`GROUP BY DATE()/HOUR()`、`LIKE` 在分片下的行为；确认没有跨分片 join。
- 验证 Snowflake 主键在 `JdbcTemplate` 裸插入与 MyBatis `useGeneratedKeys` 下都可用。
- 验证独立审计数据源与 Druid 主数据源、Seata 依赖共存，不替换主数据源。
- 记录最终生效的 Groovy / SnakeYAML / Jackson / Hikari 版本与任何冲突。

**Non-Goals:**

- 不修改任何生产表结构、服务配置或 `iboot-db-init` 迁移。
- 不做完整 Seata AT 全局事务回滚（现有 Seata spike 已覆盖）；只验证 Seata 依赖与主数据源自动代理配置不被 ShardingSphere 数据源破坏。
- 不做性能压测、数据迁移、Proxy 方案对比；这些由 spike 结论决定后续变更。
- 不把 ShardingSphere 加入根 POM 或任何业务模块。

## Decisions

### 决策 1：独立 Spike 工程，不寄生在业务模块

在 `spike/sharding-boot4/` 建一个不加入根 reactor 的 Maven 工程，父 POM 使用 Boot 4.0.3。

理由：失败时直接删除，不污染 `iboot-job` / `iboot-monitor`；可自由组合依赖版本，复现 Boot BOM 覆盖问题。替代方案是在 `iboot-job` 临时加依赖，但回滚和依赖污染成本更高。

### 决策 2：主数据源保持 Druid，ShardingSphere 只做独立审计数据源

Spike 声明两个 DataSource：

```text
primaryDataSource (Druid)          -> spike_business
auditDataSource  (ShardingSphere)  -> spike_operate_log_0..3
```

理由：避免替换主数据源导致 Druid 监控、Seata AT 自动代理和 Boot 4 数据源自动配置一起变化；审计写入本来就是旁路异步，适合独立连接池。审计数据源内部使用 Hikari（ShardingSphere 默认），不要求 Druid 池插件。

### 决策 3：4 个固定哈希分片 + Snowflake 主键

分片键选 `id`，4 张固定物理表；`id` 使用 ShardingSphere `SNOWFLAKE` 生成。实现阶段发现 `HASH_MOD` 不能用于显式 `tables`（报 `can not use auto sharding algorithm`），改用等价的 `INLINE` 表达式 `spike_operate_log_${id % 4}`；这也顺带验证了 Boot 4 下 Groovy 5.0.4 的表达式执行。

理由：

- 详情接口只收 `id`，`id` 哈希让 `selectById` 单分片；时间范围统计广播 4 个分片，规模可接受。
- 固定分片不需要按月建表，`iboot-db-init` 只需一次性迁移；时间分片留到有归档需求时再评估。
- Snowflake 解决各分片自增主键重复；同时验证 MyBatis `useGeneratedKeys` 与裸 `JdbcTemplate` 插入。

### 决策 4：用项目 MySQL 容器与临时库

启动项目 Compose 的 `mysql` 服务，使用其 TLS 配置；通过容器内 root 创建临时数据库 `iboot_spike` 和专用账号，验证后删除。Spike 连接串使用 `sslMode=VERIFY_IDENTITY`，JVM 使用项目 `docker/certs/truststore.p12`。

### 决策 5：报告与代码分离

Spike 代码验证后删除；只保留中英文报告、Spike 索引与 ROADMAP 状态。报告记录原始命令、版本、失败堆栈与结论，符合 `docs/zh/spike/README.md` 的既有约定。

## Test Matrix

| 门禁 | 场景 | 通过标准 |
|---|---|---|
| G1 | 应用启动 + ShardingSphere YAML | `!SHARDING` 解析成功，无 Groovy/SnakeYAML 异常 |
| G2 | 4 分片建表 + 插入路由 | 插入落到预期分片；分片数据量可查 |
| G3 | `selectById` | 只访问一个分片并返回正确行 |
| G4 | 分页/排序/计数/分组/LIKE | 结果与单表基线一致；无跨分片 join |
| G5 | Snowflake + `useGeneratedKeys` | ID 唯一；MyBatis 能取回生成键 |
| G6 | 双数据源 + Druid/Seata 共存 | 主数据源本地事务回滚正常；审计写入不影响主事务；Seata 自动代理配置未报错 |
| G7 | TLS + Actuator | MySQL TLS 握手成功；health 为 UP |
| G8 | 依赖矩阵 | 记录 Groovy/SnakeYAML/Jackson/Hikari 生效版本；无不可接受冲突 |

## Risks / Trade-offs

- [Boot BOM 把 Groovy 覆盖到 5.0.4，ShardingSphere 5.5.3 编译在 Groovy 4.0.22] → 先验证启动与分片算法；若失败，记录为 JDBC 不可行证据，转向 Proxy 评估。
- [`!SHARDING` YAML 在 SnakeYAML 2.5 下解析失败] → 显式加入 `shardingsphere-sharding-core`；仍失败则记录堆栈并判定 JDBC 阻塞。
- [Hikari 7 与 ShardingSphere 期望的 4.0.3 不兼容] → 审计数据源使用 ShardingSphere 自带 Hikari 版本；必要时在 spike 工程显式锁定 4.0.3 并记录冲突。
- [Seata 完整 AT 全局事务不在 spike 范围] → 现有 Seata spike 与测试继续作为回滚证据；本 spike 只验证依赖/主数据源代理未被破坏。
- [Docker/MySQL 临时环境不可用] → 报告记录为环境限制，不以 H2 结果冒充 MySQL 结论；必要时用 Testcontainers 重跑。
- [临时库/容器残留] → 报告与任务中明确 `DROP DATABASE iboot_spike` 与停止 mysql 容器的清理步骤。
