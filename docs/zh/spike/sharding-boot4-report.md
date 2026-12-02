# ShardingSphere-JDBC 5.5.3 + Spring Boot 4 兼容性 Spike 报告

> 语言：[中文](./sharding-boot4-report.md) · [English](../../en/spike/sharding-boot4-report.md)

> 本报告是 `spike-sharding-boot4` 变更的交付物。结论只回答 Boot 4 兼容性与分片可行性，
> 不代表 `sys_operate_log` 已接入分片。

## 1. 结论

**Go（有条件）**：ShardingSphere-JDBC 5.5.3 可以在 Boot 4.0.3 / JDK 25 上启动并完成 4 分片读写；
Boot 管理的 Groovy 5.0.4、SnakeYAML 2.5、HikariCP 7.0.2 没有导致阻塞。条件是：

- 必须显式引入 6 个 ShardingSphere 模块（含 driver），不能只依赖 `shardingsphere-jdbc` 的传递依赖；
- `HASH_MOD` 不能用于显式 `tables` 配置，首期改用 `INLINE` 表达式（或 `autoTables`）；
- 审计数据源必须独立于 Druid/Seata 主数据源；
- 本 Spike 未验证完整 Seata AT 全局事务。

## 2. 环境与版本

| 组件 | 版本 / 说明 |
|---|---|
| Spring Boot | 4.0.3 |
| JDK | 25.0.3 |
| ShardingSphere-JDBC | 5.5.3 |
| MySQL | 8.4.13，`require_secure_transport=ON` |
| Druid | 1.2.28，仅主数据源 |
| Seata | 2.5.0，`seata.enabled=false`；完整 AT 不在本 Spike 范围 |
| MyBatis | 4.0.1，用于 `useGeneratedKeys` 验证 |
| Groovy | 5.0.4，由 Boot 依赖管理覆盖 |
| SnakeYAML | 2.5，由 Boot 依赖管理覆盖 |
| HikariCP | 7.0.2，由 Boot 依赖管理覆盖 |

## 3. 验证架构

```text
SpikeApplication
  +-- primaryDataSource (Druid)
  |     -> spike_business
  +-- auditDataSource (ShardingSphere-JDBC)
        -> spike_operate_log_0..3
        -> key: SNOWFLAKE
        -> table: INLINE id % 4
```

## 4. 门禁结果

| 门禁 | 结果 | 证据 |
|---|---|---|
| G1 启动与 YAML | 通过 | ShardingSphere-JDBC Standalone mode started successfully |
| G2 分片路由 | 通过 | 20 条插入落在 4 个物理分片，物理行数合计 20 |
| G3 详情路由 | 通过 | MyBatis 插入后 `selectById` 只命中一个分片 |
| G4 查询合并 | 通过 | 分页、`COUNT`、`GROUP BY DATE()/HOUR()`、`LIKE` 均返回预期结果 |
| G5 主键生成 | 通过 | Snowflake 生成唯一 ID；`useGeneratedKeys` 回填成功 |
| G6 双数据源 | 通过 | 主 Druid 事务回滚正常；审计写入独立成功 |
| G7 TLS 与健康 | 通过 | `Ssl_cipher` 非空；Actuator health 为 `UP` |
| G8 依赖矩阵 | 通过 | Groovy 5.0.4 / SnakeYAML 2.5 / HikariCP 7.0.2 / Jackson 2.20.2 下测试全绿 |

测试结果：`Tests run: 7, Failures: 0, Errors: 0, Skipped: 0`。

## 5. 必需模块与关键配置

必须显式引入以下模块：

- `shardingsphere-jdbc`
- `shardingsphere-sharding-core`
- `shardingsphere-infra-data-source-pool-hikari`
- `shardingsphere-standalone-mode-repository-memory`
- `shardingsphere-authority-simple`
- `shardingsphere-parser-sql-engine-mysql`

关键配置：

- 根节点 `databaseName` + `dataSources.ds_0` + `rules: - !SHARDING`。
- `actualDataNodes: ds_0.spike_operate_log_${0..3}`。
- `HASH_MOD` 与显式 `tables` 不兼容，改用 `INLINE`：`spike_operate_log_${id % 4}`。
- `keyGenerateStrategy` 使用 `SNOWFLAKE`；物理表 `id` 不能再用 `AUTO_INCREMENT`。
- 审计数据源使用 Hikari，不要求 Druid 池插件；主数据源继续使用 Druid。

## 6. 失败模式

| 现象 | 根因 / 处理 |
|---|---|
| `Invalid tag: !SHARDING` | 缺少 `shardingsphere-sharding-core`；补模块后恢复 |
| `Map.get("url")` 空指针 | 缺少 `shardingsphere-infra-data-source-pool-hikari` |
| `ContextManagerBuilder` SPI 找不到 | 缺少 `shardingsphere-standalone-mode-repository-memory` |
| `PrivilegeProvider ALL_PERMITTED` SPI 找不到 | 缺少 `shardingsphere-authority-simple` |
| `DialectSQLParserFacade` SPI 找不到 | 缺少 `shardingsphere-parser-sql-engine-mysql` |
| `HASH_MOD ... can not use auto sharding algorithm` | 显式 `tables` 改用 `INLINE` 或迁移到 `autoTables` |
| Boot 4 的 Groovy 5.0.4 | 未阻塞；`INLINE` 表达式正常执行 |

`Invalid tag: !SHARDING` 与社区 issue #39336 的现象一致，补齐 `shardingsphere-sharding-core` 后消失；
它不是 Boot 4 独有缺陷，而是模块缺失/打包问题。

## 7. 结论与后续

- JDBC + 独立审计数据源可行；首期可用 4 个固定哈希分片 + Snowflake，避免按月建表。
- 不替换主 Druid/Seata 数据源；审计写入是旁路异步，适合独立连接池。
- 8 个服务各自维护一份 ShardingSphere 配置仍是主要成本；如果不可接受，M3b 改用 Proxy。
- 完整 Seata AT、数据迁移、深分页性能和 `sys_operate_log` 生产接入不在本 Spike 范围。
- 未来 POM 必须显式列出上述 6 个模块，不要依赖 driver 的传递依赖。

## 8. 复现步骤

```bash
docker compose --env-file .env -f docker/docker-compose.yml up -d mysql
# 创建临时库 iboot_spike 与下表
SPIKE_MYSQL_PASSWORD=<password> mvn -s /home/lam/repo/settings.xml -f spike/sharding-boot4/pom.xml test -Dtest=ShardingSpikeTest
```

```sql
CREATE DATABASE iboot_spike;
CREATE TABLE spike_business (id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, name VARCHAR(64) NOT NULL);
CREATE TABLE spike_operate_log_0 (id BIGINT NOT NULL PRIMARY KEY, title VARCHAR(50), operator_name VARCHAR(50), status TINYINT NOT NULL, operate_time DATETIME NOT NULL, deleted TINYINT NOT NULL DEFAULT 0);
CREATE TABLE spike_operate_log_1 LIKE spike_operate_log_0;
CREATE TABLE spike_operate_log_2 LIKE spike_operate_log_0;
CREATE TABLE spike_operate_log_3 LIKE spike_operate_log_0;
```

清理：删除 `spike/sharding-boot4/`，执行 `DROP DATABASE iboot_spike`，停止本次启动的 mysql 容器。
