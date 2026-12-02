# ShardingSphere-JDBC 5.5.3 + Spring Boot 4 Compatibility Spike Report

> Language: [English](./sharding-boot4-report.md) · [中文](../../zh/spike/sharding-boot4-report.md)

> This report is the deliverable of the `spike-sharding-boot4` change. The conclusion answers Boot 4
> compatibility and sharding feasibility only; it does not mean `sys_operate_log` is sharded yet.

## 1. Conclusion

**Go (with conditions)**: ShardingSphere-JDBC 5.5.3 starts and completes 4-shard reads/writes on
Boot 4.0.3 / JDK 25; Boot-managed Groovy 5.0.4, SnakeYAML 2.5 and HikariCP 7.0.2 do not block it. Conditions:

- Add 6 explicit ShardingSphere modules (including the driver); do not rely on `shardingsphere-jdbc`'s transitive dependencies;
- `HASH_MOD` cannot be used with explicit `tables`; use an `INLINE` expression (or `autoTables`);
- Keep the audit data source separate from the Druid/Seata primary data source;
- This spike does not verify a full Seata AT global transaction.

## 2. Environment and Versions

| Component | Version / note |
|---|---|
| Spring Boot | 4.0.3 |
| JDK | 25.0.3 |
| ShardingSphere-JDBC | 5.5.3 |
| MySQL | 8.4.13, `require_secure_transport=ON` |
| Druid | 1.2.28, primary data source only |
| Seata | 2.5.0, `seata.enabled=false`; full AT is out of scope |
| MyBatis | 4.0.1, used for `useGeneratedKeys` verification |
| Groovy | 5.0.4, overridden by Boot dependency management |
| SnakeYAML | 2.5, overridden by Boot dependency management |
| HikariCP | 7.0.2, overridden by Boot dependency management |

## 3. Verification Architecture

```text
SpikeApplication
  +-- primaryDataSource (Druid)
  |     -> spike_business
  +-- auditDataSource (ShardingSphere-JDBC)
        -> spike_operate_log_0..3
        -> key: SNOWFLAKE
        -> table: INLINE id % 4
```

## 4. Gate Results

| Gate | Result | Evidence |
|---|---|---|
| G1 Startup and YAML | Pass | ShardingSphere-JDBC Standalone mode started successfully |
| G2 Shard routing | Pass | 20 inserts landed in 4 physical shards; physical row count is 20 |
| G3 Detail routing | Pass | After a MyBatis insert, `selectById` hits only one shard |
| G4 Query merging | Pass | Pagination, `COUNT`, `GROUP BY DATE()/HOUR()` and `LIKE` return expected results |
| G5 Key generation | Pass | Snowflake generates unique IDs; `useGeneratedKeys` populates the ID |
| G6 Dual data sources | Pass | Primary Druid transaction rolls back; audit write succeeds independently |
| G7 TLS and health | Pass | `Ssl_cipher` is non-empty; Actuator health is `UP` |
| G8 Dependency matrix | Pass | All tests pass with Groovy 5.0.4 / SnakeYAML 2.5 / HikariCP 7.0.2 / Jackson 2.20.2 |

Test result: `Tests run: 7, Failures: 0, Errors: 0, Skipped: 0`.

## 5. Required Modules and Key Configuration

Add these modules explicitly:

- `shardingsphere-jdbc`
- `shardingsphere-sharding-core`
- `shardingsphere-infra-data-source-pool-hikari`
- `shardingsphere-standalone-mode-repository-memory`
- `shardingsphere-authority-simple`
- `shardingsphere-parser-sql-engine-mysql`

Key configuration:

- Root `databaseName` + `dataSources.ds_0` + `rules: - !SHARDING`.
- `actualDataNodes: ds_0.spike_operate_log_${0..3}`.
- `HASH_MOD` is incompatible with explicit `tables`; use `INLINE`: `spike_operate_log_${id % 4}`.
- `keyGenerateStrategy` uses `SNOWFLAKE`; the physical `id` must not use `AUTO_INCREMENT`.
- The audit data source uses Hikari and does not require the Druid pool plugin; the primary data source keeps Druid.

## 6. Failure Modes

| Symptom | Root cause / handling |
|---|---|
| `Invalid tag: !SHARDING` | Missing `shardingsphere-sharding-core`; add it |
| `Map.get("url")` null pointer | Missing `shardingsphere-infra-data-source-pool-hikari` |
| `ContextManagerBuilder` SPI not found | Missing `shardingsphere-standalone-mode-repository-memory` |
| `PrivilegeProvider ALL_PERMITTED` SPI not found | Missing `shardingsphere-authority-simple` |
| `DialectSQLParserFacade` SPI not found | Missing `shardingsphere-parser-sql-engine-mysql` |
| `HASH_MOD ... can not use auto sharding algorithm` | Explicit `tables` must use `INLINE` or move to `autoTables` |
| Boot 4's Groovy 5.0.4 | Did not block; `INLINE` expressions execute correctly |

`Invalid tag: !SHARDING` matches community issue #39336 and disappears after adding
`shardingsphere-sharding-core`; it is a module/packaging issue, not a Boot 4-only defect.

## 7. Conclusion and Follow-up

- JDBC + a separate audit data source is viable; start with 4 fixed hash shards + Snowflake to avoid monthly tables.
- Do not replace the primary Druid/Seata data source; audit writes are side-channel and asynchronous.
- Each of the 8 services maintaining its own ShardingSphere configuration is the main cost; if unacceptable, M3b should use Proxy.
- Full Seata AT, data migration, deep-pagination performance and production `sys_operate_log` integration are out of scope.
- Future POMs must list the 6 modules above explicitly; do not rely on driver transitive dependencies.

## 8. Reproduction

```bash
docker compose --env-file .env -f docker/docker-compose.yml up -d mysql
# Create temporary database iboot_spike and the tables below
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

Cleanup: delete `spike/sharding-boot4/`, run `DROP DATABASE iboot_spike`, and stop the mysql container started for this spike.
