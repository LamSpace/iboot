# 30 Service Boundary Review

> Language: [English](./30-service-boundary-review.md) · [中文](../zh/30-微服务边界复盘.md)

> This document is the M2 deliverable in ROADMAP: two core chains are reviewed with an
> EventStorming lens, producing events/commands/aggregates, a cross-service call inventory and
> hotspot judgements. The conclusions decide which boundaries need to change; the two remediation
> items `harden-graph-sync-authorization` and `align-notification-event-boundary` are implemented
> and archived.

## 1. Scope and Method

| Chain | Services | Why this chain |
|---|---|---|
| A. Leave approval, quota and notification | `workflow`, `system`, `notify` | Synchronous HTTP + Seata, TCC, outbox + RocketMQ and shared-database reads all appear together |
| B. AI agent tool chain | `ai`, `system`, `monitor`, `job`, Neo4j | AI aggregates data from several services as the caller and maintains a global organization graph read model |

- Evidence: source code, the `approval-workflow`, `knowledge-graph` and `notification` specs, docs [22](./22-ai-workbench-guide.md), [23](./23-microservice-foundation-guide.md), [29](./29-consumer-driven-contract-testing.md), and the Spring Cloud Contract files.
- Criteria: ownership of events/commands/aggregates, cross-service calls, data ownership, transaction consistency, explicit contracts, failure isolation and authorization boundaries.
- Conclusion grades: confirmed change / accepted and mitigated / explicit non-goal.

## 2. Chain A: Leave Approval, Quota and Notification

### 2.1 Current State

The submittal notification writes the outbox inside the approval transaction and the relay delivers it asynchronously after commit; approval and quota transfer use synchronous HTTP with Seata AT and TCC respectively.

```text
[Portal] --submit leave--> workflow
                        |
                        +-- local tx: ACT_* / biz_leave_application
                        +-- local tx: biz_notification_outbox (PENDING)
                                     |
                                     v
                             RocketMQ  iboot-notification
                                     |
                                     v
                             notify  NotificationMessageListener
                                     |
                                     +-- sys_message + SSE (Redis Pub/Sub)
                                     +-- email / DingTalk / SMS

[Portal] --approve--> workflow @GlobalTransactional
                        |
                        +-- HTTP /internal/leave/quota/deduct (TX_XID)
                        |      --> system: Seata AT + undo_log
                        +-- Flowable completeTask + update application
                        v
                    TC commit / rollback

[Portal] --transfer quota--> workflow @GlobalTransactional
                        |
                        +-- HTTP /internal/leave/quota/transfer/try (TX_XID)
                        |      --> system TCC Try: freeze quota
                        v
                    TC Confirm / Cancel --> system TccAction
```

### 2.2 Commands / Events / Aggregates

| Type | Name | Owner |
|---|---|---|
| Command | `SubmitLeave`, `ApproveLeave`, `RejectLeave`, `TransferQuota` | `workflow` |
| Event | `LeaveSubmitted` (implicit), `LeaveApproved`, `LeaveRejected`, `QuotaDeducted`, `QuotaTransferTried/Confirmed/Cancelled`, `NotificationQueued`, `NotificationDelivered`, `MessageSent/SSE` | Three services |
| Aggregate | `LeaveApplication` | `workflow` |
| Aggregate | `NotificationOutbox` | `workflow` |
| Aggregate | `LeaveQuota`, `LeaveQuotaTransfer` | `system` |
| Aggregate | `NotificationDelivery`, `Message` | `notify` |

### 2.3 Cross-Service Call Inventory

| Call | Style | Auth | Contract | Failure semantics |
|---|---|---|---|---|
| `workflow → system` `/internal/leave/quota/deduct` | Sync HTTP + Seata AT | `X-Internal-Token` + `TX_XID` | SCC `leave-quota/deduct` | 400 quota exhausted / 503 downstream unavailable; approval rolls back |
| `workflow → system` `GET /internal/leave/quota` | Sync HTTP | `X-Internal-Token` | SCC `leave-quota/query` | 503 fail-closed |
| `workflow → system` `/internal/leave/quota/transfer/try` | Sync HTTP + TCC | `X-Internal-Token` + `TX_XID` | SCC `leave-quota/transfer-try` | 503 fail-closed |
| `workflow → RocketMQ → notify` | Async event | broker ACL | No cross-module contract test | Retry / dead letter |
| `workflow → sys_user` | Same-database read | MySQL grants | docs 23 §11.12 read-only table contract | `DataAccessException` → fail-closed |
| `notify → sys_user/sys_config/sys_dict_data` | Same-database read | MySQL grants | docs 23 §11.12 | Fail-closed |

### 2.4 Hotspots

**H-A1 (confirmed): the notification event is an implicit contract with no cross-module test.**

- The producer has `NotificationCommand` + `NotificationEventType`; the consumer has `NotificationEventMessage` + another `NotificationEventType`. Field names agree only by convention.
- Both sides inline their own JSON in unit tests; a field rename or a new event type can leave both suites green until runtime consumption fails and retries into the dead-letter queue.
- [29](./29-consumer-driven-contract-testing.md) §10 marks `workflow → notify` as "uncovered", but this is a real distributed-monolith signal, not only a documentation gap.

**H-A2 (confirmed): HTTP notification assets were not cleaned up after the outbox migration.**

- `iboot-system` and `iboot-workflow` still carry `iboot.notification.base-url` / `internal-token` in `application.yml`, and nothing reads them.
- [10](./10-backend-configuration.md) §10.25 still says "the admin side adds two configuration items for calling the notification service"; [23](./23-microservice-foundation-guide.md) §8.8 still lists `workflow → notify approval notification registration`; the `ServiceClientConfig` Javadoc still uses notification registration as its example.
- These are not runtime defects, but they mislead operators and later boundary analysis about the real chain.

**Accepted patterns, not changed here:**

- `workflow` / `notify` read `sys_user` directly: [23](./23-microservice-foundation-guide.md) §11.12 registers this as a long-term read-only table contract, backed by MySQL write grants and structure tests.
- Approval calls `system` synchronously to deduct quota: this is a deliberate Seata AT choice for cross-service atomicity; the remote call precedes local writes, fails closed, and the notification path is already asynchronous, so a broker outage does not block approval.
- Quota transfer sits behind the `workflow` public API: `workflow` owns the approval product semantics, while `system` owns the quota data and the TCC branch; `workflow` writes no local data, so this is a facade rather than a data-ownership conflict.

### 2.5 Judgement

Chain A has no systemic distributed-monolith problem; shared-database reads and synchronous deduction are established trade-offs with compensating controls. What needs attention is the untested message contract and the expired boundary assets, both of which are notification-boundary closeout work.

## 3. Chain B: AI Agent Tool Chain

### 3.1 Current State

Tool calls reach downstream internal tool endpoints with a derived token for the caller; a full graph sync reads organization data with the caller token, then replaces the graph in one transaction. A4b adds the reverse link: after a successful user action, approval and job services trigger a read-only `iboot-ai` run with the operator's derived token, while job-failure analysis is triggered by `iboot-job` with a service-principal token when no user token exists.

```text
[Portal] /api/ai/chat (SSE)          [Portal] /api/approval/*, /api/job/*/analyze
   |                                     |
   v                                     v
ai ChatApplicationService          workflow/job AgentTriggerClient
   |                                     |
   |                                     | user token -> aud=iboot-ai derived token
   |                                     v
   +--------------------------> ai AgentTriggerService -> Agent runtime
   |
[Job failure] job JobFailureAnalysisService
   |  client_credentials service token -> aud=iboot-ai
   +--------------------------> ai AgentTriggerService
   |
   +-- AgentToolRegistry (allowlist)
   |     +-- QueryUsersTool --------> AdminApiClient -> system /internal/agent-tools/system/users
   |     +-- QueryLoginLogsTool ----> AdminApiClient -> monitor /internal/agent-tools/monitor/login-logs
   |     +-- QueryBackupSummaryTool / TriggerBackupTool -> JobApiClient -> job /internal/agent-tools/job/backups/*
   |     +-- approval and job tools -> WorkflowApiClient / JobApiClient -> workflow, job /internal/agent-tools/*
   |     +-- QueryOrgGraphTool / QueryDeptPathTool -> GraphQueryService -> Neo4j
   |              scope <- PermissionScopeClient -> system /api/auth/scope (60s cache)
   |     +-- write tool: PendingAction -> user confirmation -> argument digest -> downstream
   |
[Admin] POST /api/ai/graph/sync
   -> GraphSyncService (single-flight)
      -> AdminOrgSnapshotClient (caller token)
         -> system /api/dept/list, /api/user/list (filtered by data scope)
         -> system /api/role/list, /api/role/{id}
      -> Neo4j replace(snapshot) in one transaction
```

### 3.2 Commands / Events / Aggregates

| Type | Name | Owner |
|---|---|---|
| Command | `StartChat`, `InvokeTool`, `ConfirmAction`, `SyncGraph`, `QueryGraph` | `ai` |
| Event | `ToolInvoked`, `ToolDenied`, `PendingActionCreated`, `GraphSynced` | `ai` |
| Aggregate | `Conversation` / `AgentRun` | `ai` |
| Aggregate | `KnowledgeBase` / `Document`, `PendingAction` | `ai` |
| Read model | `GraphSnapshot` | `ai` (source is `system`) |

### 3.3 Cross-Service Call Inventory

| Call | Style | Auth | Contract | Failure semantics |
|---|---|---|---|---|
| `ai → system` `GET /api/auth/scope` | Sync HTTP | Caller Bearer | SCC `auth/scope` | 401/403/503 fail-closed; 60-second local cache |
| `ai → system` `GET /internal/agent-tools/system/users` | Sync HTTP | Derived token (`aud=iboot-system`) | Internal tool contract | 401/403/503 fail-closed |
| `ai → monitor` `GET /internal/agent-tools/monitor/login-logs` | Sync HTTP | Derived token (`aud=iboot-monitor`) | Internal tool contract | 401/403/503 fail-closed |
| `ai → job` backup and job tools | Sync HTTP | Derived token (`aud=iboot-job`) | Internal tool contract | Write tool requires confirmation |
| `ai → workflow` approval tools | Sync HTTP | Derived token (`aud=iboot-workflow`) | Internal tool contract | Write tool requires confirmation |
| `workflow → ai` `POST /internal/agent-triggers/runs` | Sync HTTP | Derived token (`aud=iboot-ai`, `act=iboot-workflow`) | Internal trigger contract | 401/403/409/429; failure does not affect approval |
| `job → ai` `POST /internal/agent-triggers/runs` | Sync HTTP | Derived token (`aud=iboot-ai`, `act=iboot-job`) | Internal trigger contract | 401/403/409/429; failure does not affect the job action |
| `job → ai` `POST /internal/agent-triggers/runs` (job-failure analysis) | Sync HTTP | Service token (`typ=service`, `client_id=iboot-job`) | Internal trigger contract | 401/403/409/503; failure does not affect the job result |
| `ai → Neo4j` | Private graph store | Local driver | No cross-service contract | Graph unavailable → 503 |
| `ai → LLM / Embedding` | External HTTP | Service credentials | External contract | Identifiable run failure |

The trigger chain uses chained token exchange: `workflow/job` exchanges the user token for
`aud=iboot-ai`, and `iboot-ai` exchanges again for `aud=iboot-workflow`/`iboot-job` to call read-only
tools. The original user token is never forwarded; `act` preserves the full chain and
`max-act-depth` bounds its length. Trigger runs allow read-only tools only, and a failure never rolls
back the approval or job action.

### 3.4 Hotspots

**H-B1 (confirmed): the full graph sync mixes authorization with data scope incorrectly.**

- `GraphController#sync` requires only `ai:graph:use`, the same permission used for read queries and status.
- `AdminOrgSnapshotClient` uses the caller token; `/api/dept/list` and `/api/user/list` are filtered by `DataScopeInterceptor`.
- `Neo4jGraphRepository#replace` replaces the whole graph with the current snapshot in one transaction and removes stale nodes.
- Result: a non-superadmin who holds `ai:graph:use` plus the relevant `*:list` permissions can overwrite the global graph with the partial snapshot visible to that user, so graph queries for every caller lose departments and users outside that user's scope.
- [22](./22-ai-workbench-guide.md) §13.1 already says "sync with a superadmin account", but the code does not enforce it. This is a boundary hole that "the docs know and the code does not".

**Accepted patterns, not changed here:**

- Tool calls reach downstream internal endpoints with a derived caller token and bypass the gateway: downstream enforces authorization and data scope, and a gateway route change cannot silently retarget a tool; [23](./23-microservice-foundation-guide.md) registers this policy.
- Tool endpoints are reachable only inside the cluster: they are not gateway routes, service authorization allows only the `iboot-ai` certificate, and owners keep JWT plus `@PreAuthorize`; the shared-secret whitelist no longer covers every `/internal/**` path.
- Write-tool confirmation plus argument digest binding: fully implemented, not a boundary problem.
- Graph query scope cache of 60 seconds: revocation may lag by up to 60 seconds, but the path fails closed; accepted for now.
- Stale graph after manual sync: [22](./22-ai-workbench-guide.md) states that scheduled refresh is not implemented; a known non-goal.
- Per-role detail fetch during sync (N+1): a low-frequency manual action, not optimized now.

### 3.5 Judgement

The tool-proxy pattern in chain B is clean: identity, permissions and data scope are all enforced downstream. The only change needed is the refresh entry point of the global read model, which must run as an identity that can see the complete organization.

## 4. Distributed-Monolith Signal Check

| Signal | Evidence | Disposition |
|---|---|---|
| Shared database / cross-service reads | docs 23 §11.12 read-only table contract, MySQL write grants, structure tests | Accepted and mitigated |
| Cross-service synchronous transaction | Seata AT for approval, TCC for transfer, fail-closed | Accepted |
| Implicit cross-service message contract | H-A1: two enum/DTO sets, no shared-payload test | Implemented (Proposal 2) |
| Global read model refreshed from a scoped snapshot | H-B1: a non-superadmin can replace the whole graph | Implemented (Proposal 1) |
| Expired boundary assets | H-A2: HTTP config, call inventory, Javadoc | Implemented (Proposal 2) |
| Service owns no data but orchestrates writes | The quota-transfer facade in `workflow` | Accepted |
| Internal calls bypass the gateway | AI tools call by service name | Accepted and registered |
| Chatty N+1 calls | Per-role detail fetch during sync | Accepted (manual, low frequency) |

## 5. Conclusion and Follow-up Changes

No systemic distributed monolith was found; the core boundaries of both chains hold. Both confirmed issues are fixed and archived, and the boundary assets are cleaned up.

1. **`harden-graph-sync-authorization` (implemented and archived)**: full sync is restricted to superadmins; a non-superadmin gets 403 before any admin read and the graph is unchanged; `ai:graph:use` stays for read queries, with no new permission code or migration. It modifies the `knowledge-graph` spec.
2. **`align-notification-event-boundary` (implemented and archived)**: add a canonical event payload in `iboot-kernel`, shared by the workflow producer test and the notify consumer test to lock field names and event types; delete the unread `iboot.notification.*` and `IBOOT_NOTIFY_BASE_URL`, and fix the Javadoc plus docs 10/23/29. This change does not alter spec behavior.

Observations accepted without a proposal, with triggers:

- Same-database reads: revisit when the database is split or a service gets its own schema.
- Synchronous quota deduction during approval: revisit if the approval availability SLO requires submittal while `system` is down.
- Manual graph sync: revisit consistency and authorization when scheduled sync is introduced.
- 60-second scope cache: shorten or remove it if the permission-revocation SLA tightens.
