# Seata TCC Spike Report

> Language: [English](./seata-tcc-spike-report.md) · [中文](../../zh/spike/seata-tcc-spike-report.md)

Date: 2026-11-10

## Conclusion

**GO.** Seata 2.5.0 TCC can land in this project: non-proxied data source, TCC over HTTP,
coordinator Confirm/Cancel callbacks, and global-transaction commit and rollback containing only a TCC
branch have all passed in testing.

```text
workflow (TM)                    system (RM)
@GlobalTransactional             @LocalTCC @TwoPhaseBusinessAction
  POST /api/approval/...           Try  freeze quota + write TRYING
    ── TX_XID ──────────────────>  Confirm  Release/CONFIRMED
                                   Cancel   Release/CANCELLED
```

## Environment

| Component | Version |
| --- | --- |
| Java | 25.0.3 |
| Spring Boot | 4.0.3 |
| Seata Server / Client | 2.5.0 (`org.apache.seata`) |
| Druid | 1.2.28 (`druid-spring-boot-4-starter`) |
| MySQL | 8.0.45 |

system and workflow run on the host, while MySQL / Seata / Nacos / Redis run in Docker; workflow starts
with the `seata-tcc-demo` profile to inject a failure after Try.

## Key Findings

### 1. `excludes-for-auto-proxying` Matches by Class Name, Not Bean Name

Initial configuration:

```yaml
seata:
  excludes-for-auto-proxying:
    - tccDataSource
```

The startup log still showed:

```text
Auto proxy data source 'tccDataSource' by 'AT' mode.
```

Decompilation confirmed that `SeataAutoDataSourceProxyCreator.shouldSkip` compares
`beanClass.getName()` with the exclusion set. The main and TCC data sources are both Druid connection
pools and cannot be distinguished by class name, so the TCC data source became a dedicated subclass,
`TccDruidDataSource`:

```yaml
seata:
  excludes-for-auto-proxying:
    - com.iboot.system.infrastructure.config.TccDruidDataSource
```

After the fix only the main data source remains in the log:

```text
Auto proxy data source 'dataSource' by 'AT' mode.
```

### 2. A Second DataSource Makes the Druid Starter Back Off

`DruidDataSourceAutoConfigure.dataSource()` carries
`@ConditionalOnMissingBean({DruidDataSourceWrapper, DruidDataSource, DataSource})`. Once a second
`DataSource` exists, the starter no longer creates the main data source, so the main data source is now
declared explicitly in `PrimaryDataSourceConfig` and kept `@Primary`.

### 3. TCC Actions Must Be Annotated with `@LocalTCC`

With only `@TwoPhaseBusinessAction`, `GlobalTransactionScanner` does not enhance the bean:

```text
The needed enhancement business beans are : []
```

The global transaction still commits, but there is **no branch**, so Confirm does not run. After adding
`@LocalTCC`:

```text
The needed enhancement business beans are : [leaveQuotaTransferTccAction]
Bean [...LeaveQuotaTransferTccAction] would use interceptor [...TccActionInterceptorHandler]
```

### 4. Branch Type and Context Are as Expected

```text
BranchRegisterRequest{xid='...', branchType=TCC, resourceId='leaveQuotaTransfer',
  applicationData='{"actionContext":{"sys::prepare":"tryTransfer","sys::commit":"confirm",
  "sys::rollback":"cancel","transferId":"...","fromUserId":1,"toUserId":2,
  "year":2026,"count":2,...}}'}
Register branch successfully, ... resourceId = leaveQuotaTransfer
```

`transferId`, both users, the year and the count are all registered with the branch; Confirm/Cancel depend
only on `BusinessActionContext`.

### 5. Commit and Rollback with Only a TCC Branch

Normal transfer:

```text
GlobalCommitRequest{xid='...'} -> Committed
Committing global transaction is successfully done
TCC Confirm 完成：xid=..., transferId=..., from=1, to=2, count=2
```

Rollback (`X-Seata-Demo-Fail: after-tcc-try`):

```text
GlobalRollbackRequest{xid='...'} -> Rollbacked
BranchRollbackResponse{... branchStatus=PhaseTwo_Rollbacked, resultCode=Success}
TCC Cancel 完成：xid=..., transferId=..., from=1, count=3
```

In both cases `undo_log` is empty, and the TC log contains no AT branch.

### 6. Insufficient Quota Triggers an Empty Rollback

When the sender's remaining quota is 0:

```text
HTTP 400 请假额度不足
TCC Cancel 空回滚，写入取消墓碑：xid=..., transferId=...
```

Try's local transaction rollback removed the `TRYING` record, and the coordinator then calls Cancel; Cancel
writes a `CANCELLED` tombstone and does not change quota. This is an empty rollback verified in a real path.

### 7. Reads Do Not Produce AT Branches

`ConnectionProxy.register()` registers a branch only when an undo log (DML) or lock key
(`SELECT ... FOR UPDATE`) exists. Reading the default quota configuration inside Try does not add an AT
branch to the global transaction; this is also confirmed by `undo_log = 0` and the TC log above.

### 8. A Second `JdbcTemplate` Makes Spring Boot Auto-Configuration Back Off Entirely

On the first AT regression run, normal approval had only workflow's branch; system's quota deduction did
not register an AT branch, and quota was not restored after a failure rollback. The cause was that
`tccJdbcTemplate` (type `JdbcTemplate`) already existed, so `JdbcTemplateAutoConfiguration`'s
`@ConditionalOnMissingBean(JdbcOperations)` backed off entirely, leaving no main `jdbcTemplate` in the
container; `LeaveQuotaRepositoryImpl` injected by type and got the template on the **TCC data source**, so
the deduction bypassed the AT proxy.

Fix: declare a `@Primary` main `jdbcTemplate` explicitly in `PrimaryDataSourceConfig` and add
`@Qualifier("jdbcTemplate")` to `LeaveQuotaRepositoryImpl`. After the fix, `/actuator/beans` shows the
repository depending on `jdbcTemplate`, and `scripts/regress/seata.sh` passes 24/24.

The lesson: **when adding a second `JdbcTemplate`, always confirm the main template still exists**,
otherwise all legacy code injecting by type silently switches to the new data source.

## Uncovered Items and Follow-Up Verification

- **Suspension**: manually creating "Cancel before Try" requires forging coordinator timing; covered by action-layer unit tests.
- **Repeated Confirm/Cancel**: covered by action-layer unit tests; the end-to-end script can repeatedly call the internal Try to verify idempotency.
- **Coordinator / system service unavailable**: left to `scripts/regress/seata-tcc.sh` and full regression.
- **Resource usage of the second pool**: pool size 1~5, to be observed with `docker stats` and long-running operation.

## Corrections to the Change

- `design.md` D3 now says "dedicated subclass + class-name exclusion", and records why the main data source is declared explicitly.
- The TCC action adds `@LocalTCC`; otherwise no branch is registered.
- The rest of the design (TM writes no local database, hand-written state machine, idempotency/empty rollback/suspension, fault hooks) is unchanged.
