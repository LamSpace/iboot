# Seata 2.5.0 Compatibility Spike Report

> Language: [English](./seata-2.5-spike-report.md) · [中文](../../zh/spike/seata-2.5-spike-report.md)

> Date: 2026-11-09
> Scope: spike gate for phase-2 wrap-up of `add-seata-at-leave-quota`
> Conclusion: **GO**. AT cross-service commit and rollback work on Java 25 + Boot 4 + Druid + virtual threads; resourceId reuse in the shared database must be recorded, and must be made unique when databases are split.

## 1. Environment

| Item | Version |
|---|---|
| JDK | 25.0.3 LTS |
| Spring Boot | 4.0.3 |
| Spring Cloud Alibaba | 2025.1.0.0 |
| Seata client | 2.5.0 (`org.apache.seata`) |
| Seata Server | `apache/seata-server:2.5.0` |
| Database | MySQL 8.0.45, single database `iboot` |
| Connection pool | Druid 1.2.28 (system / workflow) |
| Participants | `iboot-system` (RM), `iboot-workflow` (TM + RM) |

## 2. Measured Results

### 2.1 Startup and Proxying

- Both services start normally with `seata.enabled=true`, and TM and RM both register with `127.0.0.1:8091`.
- The Druid data source is auto-proxied by Seata; the log shows:
  `Auto proxy data source 'dataSource' by 'AT' mode.`
- `@GlobalTransactional` is woven into `ApprovalApplicationService`; the log shows:
  `Bean [approvalApplicationService] would use interceptor [GlobalTransactionalInterceptorHandler]`.
- Virtual threads do not affect the XID in the request thread: the global transaction completes on the synchronous call chain.

### 2.2 XID Propagation

- workflow's `ClientHttpRequestInterceptor` writes `TX_XID` when `RootContext.getXID()` is non-empty.
- system's `JakartaSeataWebMvcConfigurer` binds the XID before the controller.
- Evidence: system logs register a branch under workflow's XID:
  `branch register success, xid:172.18.0.2:8091:..., branchId:..., lockKeys:sys_leave_quota_log:...;sys_user_leave_quota:...`

### 2.3 Successful Commit

One approval creates two AT branches:

| Branch | Owner | Lock keys |
|---|---|---|
| quota | `iboot-system` | `sys_leave_quota_log`, `sys_user_leave_quota` |
| approval | `iboot-workflow` | `biz_leave_application`, `ACT_*` / `ACT_HI_*` |

TC logs show `GlobalCommitRequest` → two `BranchCommitResponse(PhaseTwo_Committed)` →
`Committing global transaction is successfully done`. After success, `undo_log` first has 2 rows and is
asynchronously cleaned to 0 after about 3 seconds.

### 2.4 Rollback (Key Scenario)

Through a fault aspect activated only by the `seata-demo` profile, an exception is thrown after the remote
quota deduction succeeds:

- The remote quota branch has committed, and `used_count` changes from 0 to 1;
- workflow's local write has not executed, so only the quota branch exists;
- TC receives `GlobalRollbackRequest`, and system executes `BranchRollbackResponse(PhaseTwo_Rollbacked)`;
- Finally `used_count=0`, the application remains `PENDING`, and `undo_log` is empty.

Conclusion: **AT can undo an already-committed remote branch**, meeting the phase-2 criterion.

### 2.5 Fail-Closed

| Scenario | Result |
|---|---|
| seata-server stopped | Approval fails (`FrameworkException: can not register RM`), application `PENDING`, quota unchanged |
| system paused | Quota call times out after 5 seconds; approval returns 503 「额度服务不可用，审批未完成」, application `PENDING`, quota unchanged |
| Insufficient quota | Approval returns 400 「请假额度不足」, application `PENDING`, `used_count` unchanged |
| Concurrency (1 remaining, two approvals) | One `APPROVED`, one `PENDING`, `used_count` increases by only 1 |

The original exception when TC is unavailable is `org.apache.seata.common.exception.FrameworkException`.
`SeataExceptionHandler` now maps it to 503 「分布式事务协调器不可用，审批未完成」 instead of returning a
technical 500 response.

### 2.6 Shared-Database resourceId

Both services use the same JDBC URL, so auto-proxying yields the same `resourceId`:

```
resourceId = jdbc:mysql://localhost:3306/iboot
```

TC still registers and commits by `branchId`; on rollback, the RM holding the channel reads the shared
`undo_log` and executes. **This works in a single database** because undo_log and business tables are in the
same database, so either RM can roll back.

Risks and follow-up:

- After services are split into independent schemas, resourceId must be unique, otherwise TC's channel mapping may be overwritten;
- To make it unique, declare `new DataSourceProxy(dataSource, "<service-name>")` manually and disable automatic data-source proxying;
- Manual proxying is not applied on the main line this time: the Druid starter's `@ConditionalOnMissingBean` is coupled to custom proxies in startup order, and no rollback failure occurred in the single-database scenario. This is handled in the database-split change.

### 2.7 Seata Server Image

- TC listens on `8091`;
- The `apache/seata-server:2.5.0` image **does not provide** a 7091 console (`curl localhost:7091` fails); troubleshoot with logs and the database;
- file store session directory: `/seata-server/sessionStore`, mounted by compose as a named volume;
- The default heap is 2g; `JVM_XMS` / `JVM_XMX` / `JVM_MaxDirectMemorySize` override it to 256m / 512m / 256m;
- The image has no HTTP health endpoint, so compose probes TCP `/dev/tcp/127.0.0.1/8091`.

## 3. Go / No-Go

**GO**. Constraints to carry into the main line:

1. The approval path depends strongly on TC and stays fail-closed, with no silent degradation.
2. Only pure DB writes go in the global transaction; notifications continue through the outbox.
3. Participants must enable Seata together; an RM that receives `TX_XID` but is not enabled rejects the request.
4. When databases are split, each service must have a unique resourceId.
5. Do not use the 7091 console for acceptance; use TC logs, `undo_log` and business-table assertions.
