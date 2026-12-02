# 29 Consumer-Driven Contract Testing

> Language: [English](./29-consumer-driven-contract-testing.md) · [中文](../zh/29-消费者驱动契约测试.md)

> Consumer-driven contracts (CDC) capture the fields a consumer actually relies on: providers verify the
> contracts at build time, and consumer tests run against stubs generated from them. Full OpenAPI snapshots,
> route coverage and runtime smoke tests remain the responsibility of the regression scripts described in
> [23 Microservice Foundation Guide](./23-microservice-foundation-guide.md).

## 1. Scope and Boundaries

- Only request headers, status codes and response fields that consumers actually use are asserted; new provider fields do not fail a contract.
- Contracts live in the same repository as the provider and are reviewed in the same change; breaking a contract fails the provider build instead of waiting for full-stack regression.
- `workflow → notify` is an outbox + RocketMQ event and does not use SCC; its message payload is covered by a shared-payload contract test (see §10.1).
- Full interface snapshots and runtime regression remain independent and are not replaced by this mechanism.
- The current stage covers quota, data-scope, AI tools, JWKS, PAT and gateway authentication routes; OIDC token/portal, remaining gateway routes, remote stub repositories and key rotation are explicit non-goals.

## 2. Service Edges and Contract Locations

| Consumer | Provider | Endpoint | Contract file |
|---|---|---|---|
| `workflow` | `system` | `POST /internal/leave/quota/deduct` | `iboot-system/src/test/resources/contracts/leave-quota/deduct.yml` |
| `workflow` | `system` | `GET /internal/leave/quota` | `iboot-system/src/test/resources/contracts/leave-quota/query.yml` |
| `workflow` | `system` | `POST /internal/leave/quota/transfer/try` | `iboot-system/src/test/resources/contracts/leave-quota/transfer-try.yml` |
| `ai` | `system` | `GET /api/user/list` | `iboot-system/src/test/resources/contracts/admin/user-list.yml` |
| `ai` | `system` | `GET /api/dept/list` | `iboot-system/src/test/resources/contracts/admin/dept-list.yml` |
| `ai` | `system` | `GET /api/menu/list` | `iboot-system/src/test/resources/contracts/admin/menu-list.yml` |
| `ai` | `system` | `GET /api/role/list` | `iboot-system/src/test/resources/contracts/admin/role-list.yml` |
| `ai` | `system` | `GET /api/role/{id}` | `iboot-system/src/test/resources/contracts/admin/role-detail.yml` |
| `ai` | `monitor` | `GET /api/log/login/list` | `iboot-monitor/src/test/resources/contracts/login-log/login-list.yml` |
| `ai` | `job` | `GET /api/monitor/backup/summary` | `iboot-job/src/test/resources/contracts/backup/summary.yml` |
| `ai` | `job` | `POST /api/monitor/backup/records` | `iboot-job/src/test/resources/contracts/backup/trigger.yml` |
| `gateway` | `system` | `GET /api/auth/scope` | `iboot-system/src/test/resources/contracts/auth/scope.yml` |
| `ai` / `monitor` / `file` / `job` | `system` | `GET /api/auth/scope` | `iboot-system/src/test/resources/contracts/auth/scope.yml` |
| `gateway` | `auth` | `POST /api/auth/logout` | `iboot-auth/src/test/resources/contracts/auth/logout.yml` |
| Resource servers (kernel) | `auth` | `GET /oauth2/jwks` | `iboot-auth/src/test/resources/contracts/oidc/jwks.yml` |
| CLI | `auth` | `POST /api/auth/tokens` | `iboot-auth/src/test/resources/contracts/tokens/create.yml` |
| CLI | `auth` | `GET /api/auth/tokens` | `iboot-auth/src/test/resources/contracts/tokens/list.yml` |
| CLI | `auth` | `DELETE /api/auth/tokens/{id}` | `iboot-auth/src/test/resources/contracts/tokens/revoke.yml` |

`AdminApiContractTest` in `ai` covers both the system user list and the monitor login log; login logs are served by monitor, matching the gateway `/api/log/**` route.

The JWKS contract uses a fixed test RSA key and asserts the fields resource servers rely on, such as `kid`, `n` and `e`; the kernel `JwkSetProvider` is the consumer. The CLI `GatewayClient` is the PAT consumer.

`auth/scope.yml` is shared by the gateway and the four internal consumers. The contract does not match the `Accept-Version` header because internal clients do not send it; the gateway consumer test still sends it, and extra request headers do not affect stub matching.

The provider base classes are `SystemContractBase`, `AuthContractBase`, `JwksContractBase`, `MonitorContractBase` and `JobContractBase`; controllers are wired with `@WebMvcTest` and application services are mocked. JWKS uses a minimal authorization-server configuration without a database or Redis.

## 3. Toolchain and Versions

- Spring Cloud Contract `5.0.3`: `spring-cloud-dependencies:2025.1.0` manages `5.0.0`, but its `convert` goal fails under Maven `3.9.16` because `nonFilteredFileExtensions` is null; the project pins `5.0.3` explicitly.
- RestAssured `7.0.0`: the default `5.5.6` shipped with SCC is binary-incompatible with Spring Framework 7 `MockMvc`; the root POM upgrades and locks it.
- Contracts use the YAML DSL, so no Groovy sources are added to the repository.

## 4. Provider Verification

The plugin generates provider tests into `target/generated-test-sources/contracts`. The plugin is loaded only under the `contract` profile so its Realm cannot affect other plugin resolution in the same Maven invocation; generated tests require `clean`:

```bash
mvn -Pcontract -pl iboot-system clean test -Dtest='Leave_quota*Test,AuthTest,AdminTest'
mvn -Pcontract -pl iboot-auth clean test -Dtest='AuthTest,OidcTest,TokensTest'
mvn -Pcontract -pl iboot-monitor clean test -Dtest=Login_logTest
mvn -Pcontract -pl iboot-job clean test -Dtest=BackupTest
```

## 5. Consumer Verification

Consumer tests load provider stubs from the Maven local repository, so first run `mvn -Pcontract -DskipTests install`. The gateway routes through `lb://`, and stub-runner registers instances via `StubRunnerReactiveDiscoveryClient`:

```bash
mvn -pl iboot-ai,iboot-monitor,iboot-file,iboot-job test -Dtest='PermissionScopeContractTest'
mvn -pl iboot-ai test -Dtest='AdminOrgSnapshotContractTest,AdminApiContractTest,JobApiContractTest'
mvn -pl iboot-kernel test -Dtest=JwkSetProviderContractTest
mvn -pl iboot-cli test -Dtest=PatContractTest
mvn -pl iboot-workflow test -Dtest='HttpLeaveQuotaContractTest,HttpLeaveQuotaTransferContractTest'
mvn -pl iboot-gateway test -Dtest='GatewayContractTest'
```

The scope consumers, AI tools, JWKS, CLI PAT and workflow all call stubs through real client code; each module asserts only the fields it parses and never copies a response body. The transfer and PAT contracts assert only success responses; error branches are covered by their unit tests.

## 6. Adding a Contract

1. Add a YAML contract under the provider module's `src/test/resources/contracts/<group>/`.
2. Controllers already wired into a base class need no changes; extend the base class when adding a controller.
3. Consumers call the generated stub through real client code; never hand-write a response body.

```yaml
name: Example contract
request:
  method: GET
  url: /internal/example
  headers:
    X-Internal-Token: test-internal-token
response:
  status: 200
  body:
    code: 200
```

## 7. Continuous Integration

- The PR job in `regress.yml` runs the default `mvn -DskipTests install`, warms the existing system/auth/monitor/job/kernel tests, then installs the four providers' stubs with `-Pcontract`.
- Provider tests cover system, auth (including JWKS and PAT), monitor and job; consumer tests cover scope, AI tools, JWKS, CLI PAT, workflow and gateway.
- Any contract failure blocks the merge.

## 8. Troubleshooting

- `No tests matching pattern`: provider tests must run with `clean`; incremental builds do not re-register the generated directory.
- `StubNotFoundException`: install the stubs first and confirm Surefire passes `maven.repo.local` to the test JVM.
- `NoSuchMethodError: MockHttpServletRequestBuilder.header`: RestAssured is still `5.x`; verify dependency management overrides it to `7.0.0`.
- After changing a contract, install stubs with `clean`: `mvn -Pcontract -pl <provider> clean install -DskipTests`. A non-clean `convert` can keep the old stub, so consumers keep matching the old response.
- `iboot-auth/src/test/resources/jwks/test-rsa-key.json` is a test-only private key and must never be reused in a deployment; if a security scan flags it, treat it as a test-key exception. The JWKS contract locks a single key; key rotation is outside its assertions.
- On a contract failure, inspect the differing field first: `Content-Type` may include `charset`, and `Result` fields `message` and `timestamp` are outside the asserted contract.

## 9. Maintenance Rules

- When a consumer starts relying on a new field, update the contract, the consumer test and the provider implementation in the same PR.
- Do not encode the full interface structure in contracts; structural snapshots remain with `api-contract-regression`.
- Contracts live in provider modules; consumers do not copy response bodies.
- After a contract change, run `clean install` in the provider module to refresh stubs before running consumer tests.
- Test private keys are for contract tests only; never commit production keys or real tokens.
- The current stage is closed; new edges or OIDC/portal contracts need a new change.
- Update the Micro Service Native status in [ROADMAP](../../ROADMAP.md) when the change is complete.

## 10. Stage Closeout and Known Gaps

**Conclusion**: SCC integration is closed for the current stage. Every planned edge has a provider contract and consumer test; `openspec list` has no active changes. New edges or OIDC/portal contracts need a new change.

### 10.1 Explicitly Uncovered Edges

| Edge | Status | Reason / recommendation |
|---|---|---|
| Portal/resource servers → auth OIDC token (`/oauth2/token`, `.well-known`) | Uncovered | The portal is a TypeScript consumer; provider tests need the full authorization-server context, so treat it as a separate change |
| Remaining gateway routes to file/notify/workflow/monitor/job/ai/push | Uncovered | Low value; `api-contract-regression` already covers routing |
| `auth` `/api/auth/register` | Uncovered | No known in-repository consumer; not needed under CDCT |
| CLI logout and portal OIDC flow | Not directly covered | Approximated by gateway routing tests and the auth logout contract; strict CDCT would add consumer tests |
| `workflow → notify` | Covered (shared payload) | Outbox + RocketMQ event, not HTTP; no SCC messaging DSL; producer and consumer share the `contracts/messaging/approval-todo.json` contract test |

### 10.2 Engineering Trade-offs and Maintenance

- Provider tests require `clean`: incremental builds do not re-register the generated test directory.
- After a contract change, install stubs with `clean install`; a non-clean `convert` can keep the old stub.
- SCC plugin Realm workaround: the `contract` profile plus CI pre-warming remains a workaround and is fragile on fresh repositories.
- Stubs live only in the local repository: `LOCAL` is enough in this monorepo; there is no remote stub repository or contract-version policy for independent releases.
- Only success paths are asserted: 401/403/400/409 branches are covered by unit tests; this is a deliberate boundary.
- The JWKS test private key is test-only; the contract locks a single key and does not assert key rotation.
- Contracts assert what consumers actually read; full structure is owned by `api-contract-regression`.

### 10.3 Recommendations

- To extend further, prioritize OIDC token/portal, then fix the clean/pre-warm trade-off.
- Do not invest in remaining gateway routes; do not introduce the SCC messaging DSL for the message contract, use a shared payload test instead.
- The M2 EventStorming boundary review is complete; see [30 Service Boundary Review](./30-service-boundary-review.md). Both boundary changes are implemented and archived.
