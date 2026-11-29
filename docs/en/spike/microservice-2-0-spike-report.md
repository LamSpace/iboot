# Phase 2.0 Gate Spike Report

> Language: [English](./microservice-2-0-spike-report.md) · [中文](../../zh/spike/microservice-2-0-spike-report.md)

> Related change: `openspec/changes/add-microservice-foundation`, task group 2 (2.0-A) and task group 3 (2.0-B)
>
> If the gate does not pass, do not enter 2.1 until it does. This report records measured conclusions only; implementation details are in tasks.md.

## 1. Purpose

Before changing any business code, answer three questions:

1. Does Spring Cloud Alibaba `2025.1.0.0` actually run on Boot `4.0.3` (not merely resolve dependencies)?
2. Are Nacos 3.x registration/discovery, configuration hot reload and Sentinel rate limiting all usable?
3. Does a cross-process TraceID propagate?

## 2. Environment and Versions (Measured)

| Component | Version | Source |
|---|---|---|
| JDK | 25.0.3 | This machine |
| Spring Boot | 4.0.3 | Parent POM |
| Spring Cloud | 2025.1.0 (`spring-cloud-commons 5.0.0`) | Dependency tree |
| Spring Cloud Alibaba | 2025.1.0.0 | Dependency tree |
| nacos-client | 3.1.1 | Dependency tree |
| Nacos Server | 3.1.1 | `nacos/nacos-server:v3.1.1` |
| sentinel-core | 1.8.9 | Dependency tree |

Conclusion: client and server versions are strictly aligned, with no cross-major-version combination.

## 3. Gate Items and Results (2.0-A)

### S1 The Two Services Discover Each Other ✅

- `spike-b` registers after startup: `nacos registry, DEFAULT_GROUP spike-b 192.168.0.107:18081 register finished`
- `spike-a` registers successfully and calls B by service name:

  ```
  GET http://localhost:18080/call-b
  → {"service":"spike-b","message":"local-default","startedAt":...}
  ```

- **Pitfall**: a `@LoadBalanced` `RestClient` requires an explicit `spring-cloud-starter-loadbalancer`. The Nacos discovery starter no longer brings in a load-balancer implementation transitively; without it the error is `UnknownHostException: spike-b` (the service name is treated as a hostname).

### S2 Configuration Hot Reload ✅

- Configuration is imported with `spring.config.import: optional:nacos:spike-b.yml`; `bootstrap.yml` is not used (R9).
- Before publishing: `message=hello-from-nacos`; after publishing: `message=hot-reload-v2`.
- **The JVM start time stays the same** (`1793371432948`), proving a hot reload, not a restart.
- **Pitfall**: do not put the observation point on a `@RefreshScope` bean's instance field — refresh recreates the bean and resets instance fields, looking like a restart. Use `ManagementFactory.getRuntimeMXBean().getStartTime()`.

### S3 Sentinel Rate Limiting ✅

- Load a QPS=2 rule for the `/call-b` resource.
- 20 consecutive requests: `200` twice, `429` 18 times, response body `Blocked by Sentinel (flow limiting)`.
- Note: loading rules in code is enough at the gate stage; **persisting rules to Nacos is 2.4 work and was not verified here**.

### S4 Degradation When the Configuration Center Is Unavailable ⚠️ Partially Verified

- `spring.config.import` uses the `optional:` prefix, so the service starts normally when configuration is absent (the first startup completed in this state).
- Startup behavior with Nacos fully stopped is left to 2.1 when real services are connected; it is not repeated at the gate stage.

## 4. Gate Items and Results (2.0-B)

### S5 One TraceID Across Two Hops ✅

- Tempo runs as a single node; applications export directly over OTLP HTTP (4318) with 100% sampling.
- One `GET /call-b` yields three spans in Tempo with correct parent-child relationships:

  ```
  [spike-a] http get /call-b   SERVER   (root)
    └─ [spike-a] http get      CLIENT
         └─ [spike-b] http get /hello   SERVER
  ```

- Services involved: `spike-a`, `spike-b`; the TraceID is unique.

### Pitfalls (in Discovery Order)

| Symptom | Cause | Handling |
|---|---|---|
| The application has no tracing logs at all | Boot 4 split tracing auto-configuration into `spring-boot-starter-opentelemetry`; adding only `micrometer-tracing-bridge-otel` is not enough | Use the official starter |
| Configuration is written but has no effect | Property names changed in Boot 4: `management.opentelemetry.tracing.export.otlp.endpoint` (the old `management.otlp.tracing.endpoint` is no longer recognized) | Fix per `spring-boot-opentelemetry` configuration metadata |
| Downstream starts a separate trace with no client span | Boot 4 also split `RestClient` auto-configuration into `spring-boot-starter-restclient`; without it there is either no Builder or an instance without observation | Add the starter and use the auto-configured Builder |
| A hand-written `RestClient.builder()` does not propagate context | Manual construction bypasses Boot's observation customization | Use the auto-configured Builder + `DiscoveryClient` to resolve the instance explicitly |

## 5. Environment-Level Findings (Unrelated to Business but Affecting Follow-Up)

| Finding | Impact | Handling |
|---|---|---|
| The Nacos 3.x console is separate from the main port, and the path no longer has the `/nacos` prefix | Copying 2.x documentation leads to an unreachable page | Map console container `8080` to host `8849`, avoiding admin's `8080` |
| Nacos 3.x removed `/nacos/v1/console/health/readiness` | Health checks always fail and the container stays at `health: starting` | Use the console's `/v3/console/health/readiness` |
| The Nacos 3.x image **requires `NACOS_AUTH_TOKEN` even when authentication is disabled** | The container exits with 255 when unset | Provide a development token in compose |
| The configuration-write API `/nacos/v1/cs/configs` still works; `/v3/admin/cs/config` requires a login | Choosing for automation scripts | Regression/gate scripts use v1 to write configuration |
| **2026-11-13 update**: Nacos 3.3.0 removed `/nacos/v1/cs/configs` | Old scripts write and get 404 | `scripts/sentinel-init.sh` now uses `/nacos/v3/admin/cs/config` (`groupName`/`namespaceId`), local compose sets `NACOS_AUTH_ADMIN_ENABLE=false`; read-back uses `/nacos/v3/client/cs/config` |

## 6. Conclusion

**2.0-A passed**: registration/discovery, configuration hot reload and Sentinel rate limiting are all
verified on this machine, and the version matrix holds.

**2.0-B passed**: the TraceID propagates across two hops with correct parent-child relationships.

**Cleared to enter 2.1 now**.

### Conclusions That Must Be Carried into 2.1

1. Use `spring-boot-starter-opentelemetry` for tracing; do not add only the bridge.
2. Use the `RestClient` auto-configured by `spring-boot-starter-restclient` for outbound HTTP; do not hand-write `RestClient.builder()`, otherwise context is not propagated.
3. The OTLP endpoint property is `management.opentelemetry.tracing.export.otlp.endpoint`.
4. Persisting Sentinel rules to Nacos was not verified here and is in 2.4 scope.
   > 2026-11-08 update: verified and delivered by `add-sentinel-governance`; rules load through the Nacos Datasource, and the gateway uses standard `flow` rules (reason in that change's design D3); operation is in `docs/zh/23` §13.

## 7. Reproduction Steps

> 2026-11-06 cleanup: the gate spike projects were deleted. The commands below are kept as historical
> reproduction records; locate the commit with `git log --all -- spike` first, then retrieve the directory.

```bash
# 1. Start Nacos
docker compose -f docker/docker-compose.yml up -d nacos

# 2. Build and start the gate services (separate aggregation, not in the root build; retrieve the directory from git history first)
cd <retrieved spike directory>/microservice-gate && mvn -DskipTests package
java -jar gate-b/target/gate-b-1.0.0.jar &
java -jar gate-a/target/gate-a-1.0.0.jar &

# 3. Verify discovery and calls
curl http://localhost:18080/call-b

# 4. Verify configuration hot reload
curl -X POST "http://localhost:8848/nacos/v1/cs/configs" \
  --data-urlencode "dataId=spike-b.yml" --data-urlencode "group=DEFAULT_GROUP" \
  --data-urlencode "content=spike:
  message: hot-reload-v2" --data-urlencode "type=yaml"
curl http://localhost:18081/hello

# 5. Verify rate limiting
for i in $(seq 1 20); do curl -s -o /dev/null -w "%{http_code}\n" http://localhost:18080/call-b; done | sort | uniq -c
```
