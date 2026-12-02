# Design

## Context

`sys_operate_log` 的写入路径是 8 个业务服务共用 `iboot-kernel` 的 `OperateLogRecorder`：
独立单线程池 + `JdbcTemplate.update`，INSERT 不包含 `id`，失败只记错误与指标，不影响业务。
读取路径在 `iboot-monitor`（日志页）与 `iboot-system`（dashboard/statistics）两处，均为
MyBatis，且挂载 `DataScopeInterceptor`。

当前全部服务共用数据库 `iboot`，审计表归 `iboot-monitor` 所有，写权限由
`scripts/mysql-table-grants.tsv` 的表级授权约束。`iboot-system` 与 `iboot-workflow` 开启
Seata AT，审计写入是旁路异步，不参与全局事务。

Spike 已验证 ShardingSphere-JDBC 5.5.3 在 Boot 4.0.3 / JDK 25 上可启动并完成 4 分片读写，
但验证用的是 MyBatis `useGeneratedKeys` 与单 JVM，未覆盖真实写入路径。本变更只交付可关闭的
基础设施；建分片表、迁移数据与切换读路径属于 M3b-2。

## Goals / Non-Goals

**Goals:**

- 在不改变现有服务行为的前提下，提供可选的审计分片数据源。
- 覆盖真实写入路径：`JdbcTemplate` 无 id 插入、Snowflake 生成、4 分片路由。
- 保证审计数据源不改变宿主主数据源、主 `JdbcTemplate` 与主事务管理器的注入结果。
- 让启用后的审计写入独立于 Druid/Seata 主数据源，并保持失败旁路语义。
- 用测试锁定多写入方主键唯一、分页/聚合/按时间删除等后续读路径依赖的行为。

**Non-Goals:**

- 不创建 `sys_operate_log_0..3`，不迁移数据，不修改 `iboot-db-init`。
- 不修改 monitor/system 的 MyBatis 配置与读 SQL。
- 不在任何服务打开 `iboot.audit.enabled`。
- 不验证 ShardingSphere-Proxy、Seata AT 下的分片写入、深分页性能与数据迁移回滚。

## Decisions

### 1. JDBC 内核化，而不是 Proxy 或原生分区

选择在 `iboot-kernel` 内构造 ShardingSphere-JDBC 数据源。理由：

- Spike 已验证 JDBC 5.5.3 与 Boot 4 的依赖矩阵；无需引入新部署组件与 TLS/mTLS 配置。
- 审计写入本来就是每个服务直连数据库的旁路行为，JDBC 改动面最小。
- 同库分片让数据权限拦截器的 `EXISTS (SELECT 1 FROM sys_user ...)` 子查询在每个分片上可执行；
  跨库分片会破坏这一点。
- ShardingSphere-Proxy 留作“8 份配置/依赖不可接受”时的备选；MySQL 原生月分区留作“只需控制
  日志增长”时的备选，两者都不在本变更内。

### 2. 分片键：`id` 哈希 4 片，Snowflake 生成主键

不能直接使用 `id % 4`：Snowflake 的低 12 位是毫秒内序列，时间戳左移 22 位、worker-id
左移 12 位都按 4 对齐；跨毫秒插入时序列归零，连续记录的低位相同，会集中到同一个分片。
实现改用 `CLASS_BASED` 的 `AuditIdShardingAlgorithm`：先用 MurmurHash3 finalizer 混合
高低位，再对分片数取模，保证连续主键仍能均匀分布。

选择哈希而不是时间范围：

- 4 个固定分片可以立即落地，不需要按月预建表与定期维护。
- 时间范围分片能裁剪查询，但需要建表轮转、`INTERVAL` 算法与保留策略配合，适合作为后续优化。

代价是所有按时间过滤的查询会广播到 4 个分片，深分页会被放大。4 片规模下可接受；M3b-2 需要
测量并决定是否限制最大 offset 或改 keyset 分页。

物理表的 `id` 不使用 `AUTO_INCREMENT`；主键由 ShardingSphere 的 `SNOWFLAKE` 生成。
每个服务实例必须显式配置唯一 `worker-id`，不能依赖默认值；建议每个服务一个固定基值，
多实例用环境变量覆盖。

物理表的 `id` 不使用 `AUTO_INCREMENT`；主键由 ShardingSphere 的 `SNOWFLAKE` 生成。
每个服务实例必须显式配置唯一 `worker-id`，不能依赖默认值；建议每个服务一个固定基值，
多实例用环境变量覆盖。

### 3. 用 `AuditDataSourceProvider` 持有数据源，不注册 `DataSource` / `JdbcTemplate` Bean

这是本变更最重要的边界。`iboot-system` 因为 TCC 已经显式声明 `@Primary` 主数据源与主
`JdbcTemplate`；其余 7 个服务依赖 Druid starter 与 Boot 自动配置。如果内核直接注册一个
`DataSource` 或 `JdbcTemplate` Bean：

- `DataSourceAutoConfiguration` / Druid 自动配置可能整体退避，主数据源不再按原方式创建；
- `JdbcTemplateAutoConfiguration` 会因已有 `JdbcOperations` 退避，业务代码可能静默拿到
  审计模板。

因此 `AuditDataSourceProvider` 是普通 Bean，内部持有 ShardingSphere `DataSource` 与
`JdbcTemplate`，只向内核记录器与未来的审计读路径暴露。它实现关闭钩子，在应用停止时关闭
ShardingSphere 数据源。

### 4. 配置默认继承主数据源，默认关闭

新增 `iboot.audit.*`：

| 属性 | 默认值 | 说明 |
|---|---|---|
| `enabled` | `false` | 关闭时完全走现有主数据源 |
| `url` | `spring.datasource.druid.url`，否则 `spring.datasource.url` | 兼容 Druid 与 Hikari 两种配置 |
| `username` | 同上，取 `spring.datasource.druid.username` 或 `spring.datasource.username` | 复用服务账号 |
| `password` | 同上 | 不新增凭据 |
| `database-name` | `iboot_audit` | ShardingSphere 逻辑库名，不是物理库名 |
| `table` | `sys_operate_log` | 逻辑表名 |
| `shard-count` | `4` | 物理分片数，必须与 `actualDataNodes` 一致 |
| `worker-id` | 无 | 必须显式配置；每个实例唯一 |

服务只需在迁移完成后加 `iboot.audit.enabled: true` 与 `iboot.audit.worker-id`。
`iboot-ai` 使用 `spring.datasource.*`（Hikari），其余服务使用 `spring.datasource.druid.*`，
占位符回退顺序覆盖两种形态。

### 5. 用 YAML 工厂构造，显式引入 6 个模块

沿用 Spike 的 `YamlShardingSphereDataSourceFactory.createDataSource(byte[])`，便于把配置
集中在 provider 内并做单元测试。分片算法使用 `CLASS_BASED` 指向
`AuditIdShardingAlgorithm`，而不是 `INLINE` 的 `id % N`：Snowflake 低位序列会让连续
插入集中到同一分片。POM 必须显式列出：

- `shardingsphere-jdbc`
- `shardingsphere-sharding-core`
- `shardingsphere-infra-data-source-pool-hikari`
- `shardingsphere-standalone-mode-repository-memory`
- `shardingsphere-authority-simple`
- `shardingsphere-parser-sql-engine-mysql`

不依赖 `shardingsphere-jdbc` 的传递依赖；缺模块会分别表现为 `Invalid tag: !SHARDING`、
`Map.get("url")` 空指针、`ContextManagerBuilder` SPI 找不到等错误。HikariCP 必须显式声明
（ShardingSphere 的 Hikari 池模块不传递本体）；`commons-lang3` 对齐 Boot 4 管理的 3.19.0
（ShardingSphere 需要 `Strings`）。

### 6. 失败语义：旁路优先，启动校验不阻断

- provider 构造失败或数据源创建失败：记录错误，标记为不可用；记录器回退到主数据源还是
  跳过写入？本变更选择**跳过写入并记录错误**，避免在分片表已迁移后把审计记录写回不存在的
  逻辑表。M3b-2 会通过启动检查把“开关关闭但表已分片”作为配置错误提示。
- 写入失败：沿用现有 `operate_log_write_failed` 计数器与一次性的错误日志。
- 启动校验：启用时执行一次 `SELECT 1 FROM <逻辑表> LIMIT 1`；失败只记录错误，不阻止启动。

### 7. 读路径设计预留给 M3b-2

本变更不改 monitor/system，但 provider 的接口按 M3b-2 的需要设计：
`getDataSource()` 可供第二个 `SqlSessionFactory` 使用。M3b-2 计划把 `OperateLogMapper`
移到主扫描包之外的兄弟包，XML 放到 `mapper/audit/`，用命名的 `auditSqlSessionFactory`
与 `auditSqlSessionTemplate` 绑定，并挂同一个 `DataScopeInterceptor`。

## Risks / Trade-offs

- **[依赖体积]** 6 个 ShardingSphere 模块经内核进入 8 个服务，jar 体积与启动类路径增加。
  → 用独立版本属性集中管理；在构建后记录 jar 体积变化；若不可接受，M3b-2 改走 Proxy。
- **[双连接池]** 每个服务多一个审计 Hikari 池（建议 2–5 连接），8 个服务约增加 16–40 个连接。
  → 池规格按审计写入量配置，并在文档中给出 MySQL `max_connections` 的预算。
- **[worker-id 冲突]** 默认值不唯一会导致主键冲突。→ 强制显式配置，固定服务基值 + 环境变量
  覆盖；集成测试并发写入多个 provider 验证唯一性。
- **[无查询裁剪]** `id` 哈希让时间范围查询广播到 4 片。→ 4 片规模可接受；M3b-2 测量深分页，
  必要时限制 offset 或改 keyset。
- **[Snowflake 低位分布]** 直接 `id % N` 会让跨毫秒、序列归零的连续插入集中到一个分片。
  → 用 MurmurHash3 混合后取模，并用 100 个跨毫秒主键与 1000 个连续主键的单测锁定分布。
- **[Seata 自动代理]** 启用服务中审计数据源可能被 AT 自动代理。→ provider 使用独立的
  `ShardingSphereDataSource` 类型；M3b-2 在 system/workflow 的
  `seata.excludes-for-auto-proxying` 中排除该类型，并加 Seata 开启的上下文测试。
- **[Boot 4 依赖覆盖]** Groovy 5 / SnakeYAML 2.5 / HikariCP 7 由 Boot 管理。→ 沿用 Spike
  的版本组合，不手工降级；POM 只固定 ShardingSphere 版本。
- **[CI 集成测试]** Testcontainers 测试默认在没有 Docker 时跳过，当前 CI 的构建任务只跑指定
  测试类。→ 把新集成测试加入 `regress.yml` 的定向步骤，或在全栈回归 job 中执行。

## Migration Plan

1. 合入本变更；`iboot.audit.enabled` 默认 `false`，所有服务行为不变。
2. 在 8 个服务中只增加配置项（不启用），验证配置占位符能解析主数据源 URL/账号。
3. M3b-2 执行 V21 迁移、创建分片表、切换 monitor/system 读路径，再统一打开开关。
4. 回滚：删除 `iboot.audit.enabled` 或设为 `false`，服务回到主数据源写入；本变更不涉及
   数据或结构，回滚不需要迁移。

## Open Questions

无。worker-id 的分配、分片数与读路径方案已在本设计确定；剩余问题属于 M3b-2 的数据迁移与
性能测量。
