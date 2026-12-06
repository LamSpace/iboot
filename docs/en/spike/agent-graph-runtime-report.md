# Agent Graph Runtime Spike Report

> Language: [中文](../../zh/spike/agent-graph-runtime-report.md) · [English](./agent-graph-runtime-report.md)

> This report is the deliverable of the `spike-agent-graph-runtime` change. The conclusion only answers
> the A3 runtime selection and feasibility; it does not mean graph orchestration is in production code.
> The prototype was deleted after verification.

## 1. Conclusion

**Go (with conditions)**: AgentScope Java 2.0.1 has no graph / pipeline / workflow API; A3 should use a
lightweight graph executor. The spike prototype passed pause, persistence, cross-instance resume,
confirm/reject/expire, node retry, and deterministic replay for a 3-node graph. Conditions:

- The existing `AgentRunService.confirm` is a terminal path: it executes the pending tool and finishes the
  run; it does not resume the graph. The implementation change needs a graph-aware confirm/resume seam.
- Graph checkpoints must live in production storage (MySQL) with claim/lease; the spike used a JSON file
  only to verify serialization and cross-instance resume.
- Retry applies only to retryable, idempotent nodes; write side effects need an idempotency key or outbox.
- v1 is a sequential DAG with a single active node; no parallel branches, join, loops, or subgraphs.

## 2. Environment and Versions

| Component | Version / Notes |
|---|---|
| Spring Boot | 4.0.3 |
| JDK | 25 |
| AgentScope Java | 2.0.1 |
| iboot-ai | Current master workspace |
| Snapshot storage | JSON file (test only) |
| Test framework | JUnit 5 + Mockito + AssertJ |

## 3. Verification Architecture

```text
[read-users] --ok--> [write-backup: pending approval] --approved--> [summary]
                          |--rejected--> REJECTED
                          |--transient fail--> retry (max 3) --> FAILED
```

## 4. Gate Results

| Gate | Result | Evidence |
|---|---|---|
| G1 Graph API audit | Pass | BOM, jar and dependency tree have no graph/pipeline/workflow |
| G2 Three-node sequence | Pass | `AgentGraphRuntimeSpikeTest` 10 tests green |
| G3 Pause and cross-instance resume | Pass | New executor runs only `summary`; read node is not re-run |
| G4 Confirm/reject/expire | Pass | Confirm executes once; reject/expire make 0 write calls |
| G5 Failed node retry | Pass | One failure then success; 3 failures end in FAILED |
| G6 Deterministic replay | Pass | Two replays have identical outputs; writes `target/agent-graph-spike-report.json` |
| G7 Existing-chain integration | Pass (with conditions) | Permission and audit snapshot work; existing confirm does not resume the graph |
| G8 Complexity comparison | Pass | Lightweight executor is 302 lines; no new dependency |

The full `iboot-ai` suite passed with 329 tests; the test process needs `IBOOT_TLS_CERT_DIR` pointing to
the repository's `docker/certs`, otherwise the relative certificate path is resolved under the module
directory and fails.

## 5. AgentScope 2.0.1 Capability Audit

| Evidence | Conclusion |
|---|---|
| BOM module list | core, harness, extensions; no graph/pipeline/workflow |
| core package list | agent, state, interruption, tool, etc.; no graph package |
| `ReActAgent` | Single-agent ReAct loop; provides `streamEvents`, `interrupt`, `saveAgentState` |
| `AgentStateStore` / `MysqlAgentStateStore` | Session-scoped `AgentState` storage; not a graph-level checkpoint |
| `InterruptControl` | In-process interrupt; no guarantee of resume across restarts |
| `PlanModeContextState` | Plan mode flag; not graph scheduling |

The official documentation site was unreachable during this run; the conclusions above use the local
`agentscope-bom-2.0.1.pom`, `agentscope-core-2.0.1.jar`, `agentscope-harness-2.0.1.jar`,
`agentscope-extensions-mysql-2.0.1.jar` and `dependency:tree` as evidence.

## 6. Prototype and Complexity

The prototype lives in the `iboot-ai` test scope: 11 files, 1344 lines (including Javadoc and 10 tests);
the graph executor is 302 lines, the core model is about 580 lines, and the tests are about 460 lines.
No runtime dependency was added.

| Candidate | Custom work | Reuse | Conclusion |
|---|---|---|---|
| A. AgentScope 2.0.1 + custom graph shell | Scheduling, checkpoint and retry are still custom | ReActAgent, state store, interrupt | Use only as a node executor when a node needs a ReAct loop |
| B. Lightweight graph executor | 302-line executor + model | AgentTool, AgentToolRegistry, ApprovalGrant, AgentContext | **Recommended** |
| C. Single ReActAgent + plan mode | Cannot express node-level pause/resume/retry | ReActAgent | Excluded |

## 7. Key Finding: the Confirm Path Is Terminal

`AgentRunService.confirm` executes the pending tool and then calls `markFinished`; the run ends. It does
not know the graph snapshot and does not hand control back to the graph executor. The spike test
`existingConfirmExecutesOnceButDoesNotResumeGraph` proves that after the existing confirm executes once,
the graph snapshot is still `PENDING_APPROVAL`; the graph executor needs its own `approve` path
(reusing `ApprovalGrant`) to continue. The implementation change must choose one of two paths:

- A graph-aware confirm that calls graph resume after a successful confirmation;
- Or a confirmation gate owned by the graph executor, reusing `AgentTool` authorization and audit.

The graph snapshot already records node state, attempts and output digests, so it can be the data source
for audit and replay; production must write it to `ai_agent_run.steps_json` or a dedicated graph run table.

| Option | Pros | Cost | Recommendation |
|---|---|---|---|
| A. Reuse `ai_agent_run.steps_json` | No migration | Audit trail and graph state are mixed | Prototype only |
| B. Test-only storage | Isolated and deletable | Not a production implementation | Used by the spike |
| C. Dedicated `ai_agent_graph_run` / `ai_agent_graph_node` tables | Clear semantics and queryable | New migration and maintenance | Recommended for v1 evaluation |

## 8. Failure Modes and Risks

| Risk | Impact | Mitigation |
|---|---|---|
| Terminal confirm | Graph stays pending | Add a graph-aware resume seam |
| Non-transactional JSON file | Concurrency or crash loses state | Use MySQL with claim/lease in production |
| Retry duplicates side effects | Write runs twice | Idempotency key or outbox; retry only safe nodes |
| Single active node | No parallelism | Explicit v1 non-goal |
| Crash between claim and execute | Node stays in EXECUTING | Lease, timeout retry and idempotency |

## 9. Conclusion and Follow-up

- Go (with conditions): A3 uses a lightweight graph executor; AgentScope is only an optional node executor.
- Start a separate implementation change: graph definition, checkpoint table/column, graph-aware confirm,
  audit and metrics, retry classification, and a v1 sequential DAG.
- Do not introduce Spring AI Alibaba or add runtime dependencies; keep the existing replay approach.
- Re-evaluate A4 cross-service agentization after A3 implementation is complete.

## 10. Reproduction

```bash
mvn -s /home/lam/repo/settings.xml -pl iboot-ai -am test -Dtest=AgentGraphRuntimeSpikeTest -Dsurefire.failIfNoSpecifiedTests=false
mvn -s /home/lam/repo/settings.xml -pl iboot-ai -am test -Dtest=AgentEvaluationReplayTest,AgentRunServiceTest -Dsurefire.failIfNoSpecifiedTests=false
IBOOT_TLS_CERT_DIR="$PWD/docker/certs" mvn -s /home/lam/repo/settings.xml -pl iboot-ai -am test
```

The spike code was deleted after the report; reproduce the prototype from this report and the commands above.
