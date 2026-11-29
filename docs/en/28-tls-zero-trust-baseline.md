# 28 TLS and Zero Trust Current Baseline and Exceptions

> Language: [English](./28-tls-zero-trust-baseline.md) · [中文](../zh/28-TLS 与零信任当前基线与例外.md)

> Baseline date: 2026-11-24 | Review date: 2027-02-28 | Owner: iBoot Team
>
> This page is the **single inventory** of the current TLS/zero-trust scope. Only "action items" count
> as incomplete; "registered exceptions" are accepted risks, external dependencies or later phases and
> are not counted again as outstanding work.

## 1. Phase Scope (Frozen)

Current phase = **local host development + full Compose mode**, excluding:

- Kubernetes/ACK service mesh (phase 4);
- Upstream component changes (Seata, RocketMQ, Nacos HTTP, Tempo, Neo4j, Sentinel);
- Cross-host centralized orchestration platforms.

Closed within scope: MySQL/Redis/Silo/Nacos gRPC client certificates, Nacos configuration namespace
isolation, OPA resilience/local HA, three-phase CA rotation + Docker rolling restart, backup command
client certificates, host and full Compose mode SPIRE SVIDs, rotation scheduling installation (local
systemd user timer), SVID expiry check and refresh scheduling (A1, `svid-refresh-schedule.sh`),
`tls-rotate` aligned with the Compose SVID restart path (A2), CA rotation rollback entry (A3,
`tls-ca-rotate.sh --rollback`), SPIRE/SVID monitoring and alerting (A4, `spire-svid-monitor.sh`),
cross-host scheduling inspection and CA phase orchestration (A5, `tls-ca-orchestrate.sh`).

Final full-stack regression: GitHub full-regress `45427875943` (success); local full regression
(including 7a, 12c–12k) passed.

## 2. Action Items (0)

A1–A5 are all closed; there are currently no incomplete action items. New items must be registered per
the rules in §4 first.

| # | Action item | Acceptance criterion | Verification |
|---|---|---|---|
| — | None | — | — |

## 3. Registered Exceptions (Not Counted as Outstanding Work)

| # | Item | Type | Trigger condition / review |
|---|---|---|---|
| E1 | Nacos HTTP API uses token only, no client-certificate mTLS | Upstream limitation | Upstream supports per-workload certificates or a mesh is introduced; review 2027-02-28 |
| E2 | Seata has no native TLS/authentication | Upstream limitation | Upstream provides native TLS/authentication; currently the `tx` network + internal token |
| E3 | RocketMQ client-certificate mTLS / NameServer authentication / compatibility layer | Upstream limitation | Remove the compatibility layer once client and NameServer capabilities exist |
| E4 | Tempo 9095 in-process plaintext | Accepted | Container-internal loopback only; enabling `grpc_tls_config` breaks internal calls |
| E5 | Neo4j Community single account | Accepted | Per-service accounts after migrating to Enterprise or introducing a mesh |
| E6 | Sentinel 8719 command port default binding | Upstream limitation | Upstream supports binding addresses, or add a loopback proxy |
| E7 | SVID has no IP SAN; host discovery uses `localhost` | Conditional | Re-evaluate when discovery by IP or multiple hosts is needed |
| E8 | Multi-trust-domain / multi-validity certificate probes | Conditional | Extend when multiple trust domains or validity periods appear |
| E9 | OPA production Helm/ACK high availability | Phase item | After K8s migration: timeout budget, replicas and failure drills |
| E10 | SPIRE production upstream CA/node attestation/HA/backup | Phase item | At production deployment: enterprise PKI, platform attestation and backup drills |
| E11 | Kubernetes sidecar mesh | Phase item | Optional in phase 4; not introduced now |

## 4. Change Rules

1. Current action items are 0; E1–E11 are no longer repeatedly inventoried as outstanding work.
2. New items must first be classified as an "action item" or a "registered exception", with Owner, trigger condition and review date.
3. Completed action items are removed from this table, with verification results recorded in the corresponding section of `docs/zh/27`.
4. When the phase scope changes (for example, a K8s migration), re-baseline this page.

## 5. Related Documentation

- Operations and troubleshooting: [docs/zh/27 TLS and Zero Trust Guide](./27-tls-zero-trust-guide.md)
- Regression scripts: `scripts/regress/regress.sh` 7a, 12c–12k
- OpenSpec archive: `openspec/changes/archive/`
