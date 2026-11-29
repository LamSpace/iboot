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
| `gateway` | `system` | `GET /api/auth/scope` | `iboot-system/src/test/resources/contracts/auth/scope.yml` |
| `gateway` | `auth` | `POST /api/auth/logout` | `iboot-auth/src/test/resources/contracts/auth/logout.yml` |

The provider base classes are `SystemContractBase` and `AuthContractBase`; both use `@WebMvcTest` to wire controllers and mock application services.

## 3. Toolchain and Versions

- Spring Cloud Contract `5.0.3`: `spring-cloud-dependencies:2025.1.0` manages `5.0.0`, but its `convert` goal fails under Maven `3.9.16` because `nonFilteredFileExtensions` is null; the project pins `5.0.3` explicitly.
- Maven `3.9.16`: the plugin's Resolver dependencies conflict with Maven 3.10 `httpclient`, so CI and local builds use the same version.
- RestAssured `7.0.0`: the default `5.5.6` shipped with SCC is binary-incompatible with Spring Framework 7 `MockMvc`; the root POM upgrades and locks it.
- Contracts use the YAML DSL, so no Groovy sources are added to the repository.

## 4. Provider Verification

The plugin generates provider tests into `target/generated-test-sources/contracts`. Because the plugin does not re-register that directory on incremental builds that report "nothing to generate", the command must start with `clean`:

```bash
mvn -pl iboot-system clean test -Dtest='Leave_quotaTest,AuthTest'
mvn -pl iboot-auth clean test -Dtest='AuthTest'
```

## 5. Consumer Verification

Consumer tests load provider stubs from the Maven local repository, so modules must be installed first: `mvn -DskipTests install`. The gateway routes through `lb://`, and stub-runner registers instances via `StubRunnerReactiveDiscoveryClient`:

```bash
mvn -pl iboot-workflow test -Dtest='HttpLeaveQuotaContractTest'
mvn -pl iboot-gateway test -Dtest='GatewayContractTest'
```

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

- The PR job in `regress.yml` runs provider contract tests and the workflow consumer test after `mvn -DskipTests install`.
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
