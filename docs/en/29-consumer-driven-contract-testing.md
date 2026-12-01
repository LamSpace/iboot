# 29 Consumer-Driven Contract Testing

> Language: [English](./29-consumer-driven-contract-testing.md) · [中文](../zh/29-消费者驱动契约测试.md)

> Consumer-driven contracts (CDC) capture the fields a consumer actually relies on: providers verify the
> contracts at build time, and consumer tests run against stubs generated from them. Full OpenAPI snapshots,
> route coverage and runtime smoke tests remain the responsibility of the regression scripts described in
> [23 Microservice Foundation Guide](./23-microservice-foundation-guide.md).

## 1. Scope and Boundaries

- Only request headers, status codes and response fields that consumers actually use are asserted; new provider fields do not fail a contract.
- Contracts live in the same repository as the provider and are reviewed in the same change; breaking a contract fails the provider build instead of waiting for full-stack regression.
- `workflow → notify` is an outbox + RocketMQ event and is out of scope here; message contracts are not covered by this page.
- Full interface snapshots and runtime regression remain independent and are not replaced by this mechanism.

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

`AdminApiContractTest` in `ai` covers both the system user list and the monitor login log; login logs are served by monitor, matching the gateway `/api/log/**` route.
| `gateway` | `system` | `GET /api/auth/scope` | `iboot-system/src/test/resources/contracts/auth/scope.yml` |
| `ai` / `monitor` / `file` / `job` | `system` | `GET /api/auth/scope` | `iboot-system/src/test/resources/contracts/auth/scope.yml` |
| `gateway` | `auth` | `POST /api/auth/logout` | `iboot-auth/src/test/resources/contracts/auth/logout.yml` |
| Resource servers (kernel) | `auth` | `GET /oauth2/jwks` | `iboot-auth/src/test/resources/contracts/oidc/jwks.yml` |
| CLI | `auth` | `POST /api/auth/tokens` | `iboot-auth/src/test/resources/contracts/tokens/create.yml` |
| CLI | `auth` | `GET /api/auth/tokens` | `iboot-auth/src/test/resources/contracts/tokens/list.yml` |
| CLI | `auth` | `DELETE /api/auth/tokens/{id}` | `iboot-auth/src/test/resources/contracts/tokens/revoke.yml` |

The JWKS contract uses a fixed test RSA key and asserts the fields resource servers rely on, such as `kid`, `n` and `e`; the kernel `JwkSetProvider` is the consumer. The CLI `GatewayClient` is the PAT consumer.

`auth/scope.yml` is shared by the gateway and the four internal consumers. The contract does not match the `Accept-Version` header because internal clients do not send it; the gateway consumer test still sends it, and extra request headers do not affect stub matching.

The provider base classes are `SystemContractBase` and `AuthContractBase`; both use `@WebMvcTest` to wire controllers and mock application services.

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

The four scope consumers and workflow all call stubs through real client code; each module asserts only the fields it parses and never copies a response body. The transfer contract asserts only the success response; authentication failures, missing global transactions and insufficient quota are covered by `HttpLeaveQuotaTransferClientTest`.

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

- The PR job in `regress.yml` runs the default `mvn -DskipTests install`, warms Surefire/JUnit dependencies with two existing tests, then installs stubs with `-Pcontract` and runs provider contract tests, `PermissionScopeContractTest` (ai/monitor/file/job), and the workflow quota and transfer consumer tests.
- The gateway contract test is part of the existing `mvn -pl iboot-gateway test` step.
- Any contract failure blocks the merge.

## 8. Troubleshooting

- `No tests matching pattern`: provider tests must run with `clean`; incremental builds do not re-register the generated directory.
- `StubNotFoundException`: install the stubs first and confirm Surefire passes `maven.repo.local` to the test JVM.
- `NoSuchMethodError: MockHttpServletRequestBuilder.header`: RestAssured is still `5.x`; verify dependency management overrides it to `7.0.0`.
- On a contract failure, inspect the differing field first: `Content-Type` may include `charset`, and `Result` fields `message` and `timestamp` are outside the asserted contract.

## 9. Maintenance Rules

- When a consumer starts relying on a new field, update the contract, the consumer test and the provider implementation in the same PR.
- Do not encode the full interface structure in contracts; structural snapshots remain with `api-contract-regression`.
- Contracts live in provider modules; consumers do not copy response bodies.
- Update the Micro Service Native status in [ROADMAP](../../ROADMAP.md) when the change is complete.
