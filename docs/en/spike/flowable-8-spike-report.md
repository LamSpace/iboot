# Flowable 8 Spike Report

> Language: [English](./flowable-8-spike-report.md) · [中文](../../zh/spike/flowable-8-spike-report.md)

> Related change: `openspec/changes/flowable-workflow-spike`
> Execution date: 2026-10-21
> Branch: `spike/flowable-workflow` (one-off verification branch, deleted after the conclusion)

## 1. Conclusion

**Go (with conditions).**

Flowable 8.0.0 runs on Spring Boot 4.0.3 + JDK 25 + the existing stack: engine startup inside the
application context, automatic BPMN deployment, both leave-process paths, transaction-synchronized
rollback and full regression (83 tests) all pass. All four hard gates are met.

These conditions must be satisfied before adoption:

1. `AsyncConfig.taskExecutor()` keeps the `AsyncTaskExecutor` return type (adapted in this spike, 1 line + wrapping).
2. Continue excluding the `HikariCP` pulled in transitively by Flowable, keeping Druid as the only pool.
3. In production, Flyway takes over the `ACT_*` tables and `flowable.database-schema-update=false` is set.
4. Initially keep `flowable.async-executor-activate=false` and `flowable.idm.enabled=false`, and expose workflow only through `domain`-layer interfaces.

## 2. Version Facts

| Fact | Conclusion |
|---|---|
| Flowable 7 × Boot 4 | **Not usable**: Flowable 7 does not support Spring Boot 4 |
| Flowable 8.0.0 | Released 2026-02-27, based on Spring Framework 7 / Boot 4, defaults to Jackson 3, no longer supports Boot 3 |
| Spring Statemachine | Moved to the `spring-attic` archive, no official Boot 4 baseline, no longer the preferred fallback |

## 3. Verification Environment

- Spring Boot 4.0.3, JDK 25.0.3, Maven 3.9.16
- MySQL 8.0.45 (verified once with Testcontainers and once with compose)
- Druid connection pool, custom `SqlSessionFactory` + `DataScopeInterceptor`, Quartz, virtual threads
- Jackson 3 (`tools.jackson.*`)
- Testcontainers 2.0.5, Ryuk fixed to the locally available `testcontainers/ryuk:0.12.0`

## 4. Hard Gate Results

| # | Gate | Result | Evidence |
|---|---|---|---|
| H1 | `ProcessEngine` starts in the Boot application context | **Passed** | `engineStartsAndCreatesSchema`; the full application starts and `/actuator/health` returns 200 |
| H2 | BPMN deploys from the classpath | **Passed** | `leaveProcessDefinitionIsDeployed`; the startup log shows `SpringBootAutoDeployment` deploying `processes/leave.bpmn20.xml` |
| H3 | Both leave-process paths pass unit tests | **Passed** | `approvePathArchivesProcess` (3 historic tasks), `rejectPathEndsProcess` (2 historic tasks, no archived task) |
| H4 | Runs automatically in CI | **Passed** | `mvn clean verify`: 83 tests, 0 failures, 0 skipped |
| — | Apache 2.0 license | **Passed** | Flowable OSS uses Apache 2.0 |
| — | Engine types do not leak above `domain` | **Design fixed, implementation pending** | Target shape: `domain/workflow/WorkflowService` + `infrastructure/workflow/FlowableWorkflowAdapter` |

Additional verification: business writes and process advancement share one transaction, and after a forced
exception the business table and `ACT_RU_*` roll back together
(`businessWriteAndWorkflowAdvanceRollBackTogether`).

## 5. Dependencies and Conflicts

| Item | Finding | Handling |
|---|---|---|
| Dependency count | Pulls in 46 `org.flowable` artifacts | Acceptable; only `starter-process` is used, no App/CMMN/DMN |
| Connection pool | `spring-boot-starter-jdbc` brings back HikariCP | Excluded in `iboot-system/pom.xml`; Druid remains the only pool |
| Jackson 2/3 | Jackson 2 comes only from the existing `io.minio:minio:8.5.7` and springdoc; Flowable does not bring Jackson 2 | No action; variable mapping measured as `Jackson3VariableJsonMapper` |
| Duplicate `taskExecutor` | The project `AsyncConfig` returned `Executor`, while Flowable's `@ConditionalOnMissingBean` checks by `AsyncTaskExecutor`, causing a same-name registration conflict and application startup failure | Return type changed to `AsyncTaskExecutor` (`TaskExecutorAdapter` wrapping the virtual thread executor), behavior unchanged |
| MyBatis interceptor | Flowable builds its own `SqlSessionFactory` without `DataScopeInterceptor`; the interceptor only rewrites queries with `@DataScope` | No action; tests assert the Flowable factory does not contain it |
| Quartz | Coexists with Flowable in the full application; the minimal test context needs `QuartzAutoConfiguration` excluded | Test-configuration only, no production impact |
| IDM | With `flowable.idm.enabled=false`, no `ACT_ID_*` tables are created | Keep disabled; approvers use existing `sys_user` ids |
| Async executor | With `flowable.async-executor-activate=false`, no `flowable-async` threads | Keep disabled; async/scheduling duties remain with Quartz for now |

## 6. Measured Metrics

| Metric | Baseline (no Flowable) | Flowable 8 cold start | Flowable 8 warm start |
|---|---|---|---|
| Startup time | 17.3 s (including first Flyway table creation) | 22.4 s (including Flowable creating 30 tables) | **13.7 s** |
| RSS | 586 MB | 696 MB | 660 MB |
| Thread count | 86 | 85 | 80 |
| Application JAR | 128.8 MB | — | 136.0 MB |
| `ACT_*` tables | 0 | 30 | 30 |
| Flyway migrations | 16 | 16 (unchanged) | 16 (unchanged) |

`ACT_*` table distribution: `ACT_HI_*` 10, `ACT_RU_*` 13, `ACT_RE_*` 3, `ACT_GE_*` 2,
`ACT_PROCDEF_INFO` 1, `ACT_EVT_LOG` 1.

Notes: the +5.1 s cold start is mainly one-off table creation; warm start is 13.7 s. RSS increases by
+74–110 MB (affected by GC timing). The baseline warm start was not measured separately, which is a data
gap in this report.

## 7. Production Open Items

1. **DDL ownership**: Flowable's table-creation scripts are inside the JAR (`org/flowable/common/db/create/flowable.mysql.create.common.sql`, `org/flowable/db/create/flowable.mysql.create.engine.sql` and others). Convert them to Flyway migrations and disable automatic table creation in production.
2. **Async executor**: currently off. The 0.5 implementation must decide the boundary between Flowable async jobs and Quartz.
3. **History level**: currently the `audit` default. If full variable auditing is needed, evaluate `full`.
4. **Event registry**: `ACT_EVT_LOG` is still created even when only the process engine is used. Confirm whether the event registry can be disabled to further reduce the table count.
5. **Schema isolation**: currently the same database and schema as business tables; phase 2 should use an independent schema.
6. **Cluster**: this spike did not verify job acquisition and locking across multiple instances; left to phase 2.

## 8. Weighted Score

| Dimension | Weight | Score (1–5) | Notes |
|---|---|---|---|
| Integration cost | 25% | 3 | One bean adaptation + Hikari exclusion; no Jackson/MyBatis conflicts |
| Production readiness | 25% | 5 | BPMN, history, gateways, multi-instance, compensation work out of the box |
| Delivery speed | 20% | 4 | Engine startup and both process paths done within half a day |
| Operational footprint | 15% | 3 | +74–110 MB RSS, +7 MB JAR, 30 tables, 46 artifacts |
| Evolution path | 10% | 4 | Through domain interfaces it can move to `iboot-workflow` in phase 2 |
| Learning value | 5% | 5 | Directly matches the roadmap's BPMN/workflow learning goal |
| **Weighted total** | | **3.9 / 5** | |

Because Spring Statemachine is archived and a custom engine lacks production capabilities, Flowable 8 is
effectively the only candidate that can meet the 0.5 goal; the score calibrates confidence rather than
comparing alternatives.

## 9. Risks and Mitigations

| Risk | Mitigation |
|---|---|
| Flowable 8 has been released for only about 8 months; production maturity is still being observed | Pin 8.0.0; watch 8.0.x patches; the business side depends only on the `WorkflowService` interface, keeping room to replace it |
| `ACT_*` tables share the business schema and are not managed by Flyway | Convert to Flyway migrations in 0.5; split to an independent schema in phase 2 |
| If the `taskExecutor` adaptation is reverted, the application cannot start | Add an application-context startup check to the 0.5 acceptance tests |
| Async executor and Quartz responsibilities overlap | Keep it off and decide separately during 0.5 design |
| Single-instance verification, no cluster coverage | Add multi-instance verification during the phase-2 split |

## 10. Reproduction Steps

```bash
# Dependency resolution and conflict check
mvn -pl iboot-system dependency:tree

# Level A: minimal context + both process paths + transaction rollback
TESTCONTAINERS_RYUK_CONTAINER_IMAGE=testcontainers/ryuk:0.12.0 \
  mvn -pl iboot-system test -Dtest='Flowable*Test'

# Level B: full application startup
docker compose -f docker/docker-compose.yml up -d mysql redis minio
java -jar iboot-system/target/iboot-system-1.0.0.jar \
  --flowable.async-executor-activate=false --flowable.idm.enabled=false

# Full regression
TESTCONTAINERS_RYUK_CONTAINER_IMAGE=testcontainers/ryuk:0.12.0 \
  mvn clean verify
```

## 11. Evidence Locations

- Tests: `iboot-system/src/test/java/com/iboot/system/infrastructure/workflow/FlowableWorkflowSpikeTest.java`
- Process definition: `iboot-system/src/main/resources/processes/leave.bpmn20.xml`
- Dependency declarations: `pom.xml`, `iboot-system/pom.xml`
- Startup logs: `/tmp/iboot-flowable.log` (cold start), `/tmp/iboot-flowable2.log` (warm start)
