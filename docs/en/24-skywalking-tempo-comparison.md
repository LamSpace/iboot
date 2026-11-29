# 24 SkyWalking vs. Tempo Comparison Experiment

> Language: [English](./24-skywalking-tempo-comparison.md) · [中文](../zh/24-SkyWalking 与 Tempo 对比实验.md)

> An auxiliary experiment at the end of phase 2; it does not replace Tempo or change any existing tracing
> contract. Operational entry: [docs/zh/11 §11.13 SkyWalking auxiliary comparison stack](<./11-observability.md>);
> troubleshooting: [docs/zh/23 §9.7](<./23-microservice-foundation-guide.md>).

## 24.1 Experiment Goals

Run two tracing backends in parallel on the same services and traffic, comparing:

- **Zero-intrusion automatic agent bytecode instrumentation** (SkyWalking Java Agent) vs. **existing SDK instrumentation** (`spring-boot-starter-opentelemetry`);
- The actual impact on startup time, resident memory and throughput;
- Service topology discovery, method-level slow-call profiling and cross-service trace reconstruction;
- Compatibility with Spring Boot 4 / Spring Framework 7 / virtual threads.

## 24.2 Components and Versions

| Component | Version | Description |
|---|---|---|
| OAP | `apache/skywalking-oap-server:11.0.0` | Official matched version available on the mirror |
| Horizon UI | `apache/skywalking-ui:horizon-1.0.0` | Since 11.x the UI uses its own version number |
| BanyanDB | `apache/skywalking-banyandb:0.11.0` | OAP 11 accepts only server API `0.11` |
| Java Agent | `apache-skywalking-java-agent-9.8.0` | Only 9.8.0 fixes the Spring Framework 7 / Boot 4 entry-span issue |
| Tempo | `grafana/tempo:2.10.8` | Existing main path, unchanged |
| Application side | `spring-boot-starter-opentelemetry` | Existing SDK instrumentation, unchanged |

> The table records the experiment versions. The current `docker-compose.yml` has been upgraded to OAP
> 11.1.0 / Horizon UI 1.1.0 / BanyanDB 0.11.2 / Tempo 2.10.9; OAP and BanyanDB are still locked to server
> API `0.11`, so the conclusions are unchanged.

## 24.3 Startup and Acceptance

```bash
# 1. Images and agent
scripts/pull-docker-images.sh          # Already includes the three SkyWalking images
scripts/apm/fetch-agent.sh             # Download 9.8.0 and assemble the Spring 6/7 plugins

# 2. Auxiliary stack
docker compose -f docker/docker-compose.yml --profile apm up -d --wait

# 3. Nine application services (eight business services + gateway) with the agent
IBOOT_SKYWALKING_ENABLED=true scripts/dev-init.sh

# 4. Dual-backend trace acceptance
scripts/apm/verify.sh

# 5. Impact measurement (restarts iboot-system several times)
scripts/apm/measure.sh
```

## 24.4 Dual-Backend Acceptance Results

`scripts/apm/verify.sh` uses one request to `/api/user/profile` through the gateway as the sample:

- Tempo side: query by the `X-Trace-Id` response header; the trace contains `iboot-gateway` and `iboot-system`, 10 spans in total.
- SkyWalking side: query the same entry endpoint through OAP GraphQL `findService → findEndpoint → queryTraces`; the service set is also `iboot-gateway, iboot-system`.
- Both sides locate the concrete endpoint and per-segment durations; the script reports missing services with a non-zero exit code.

Conclusion: **the same request is reconstructed as a complete trace on both sides**, meeting the experiment
criterion.

## 24.5 Impact Measurement

### Method

- Sample: `iboot-system` (the service with the most dependencies and the slowest startup).
- Control group: no agent; experiment group: agent with full sampling (`sample_n_per_3_secs=-1`), representing the upper bound of overhead.
- Startup time: from `java` process start until `/actuator/health` returns 200, 3 runs per group, two rounds.
- Resident memory: after 10 seconds of stability following startup, record `ps` RSS and the used heap from `jcmd GC.heap_info`.
- Throughput: requests to `/api/user/profile` through the gateway, concurrency 8, 100 requests per concurrency (800 total), counting completed and successful requests.
- Environment: MySQL/Redis/Nacos/Seata/Tempo and OAP/BanyanDB running; other middleware and business services stopped to avoid memory contention affecting the numbers.

### Raw Data from Two Rounds

**Round 1**

| Group | Run | Startup (ms) | RSS (MB) | Heap used (MB) | Throughput (req/s) | Success/total |
|---|---|---|---|---|---|---|
| no-agent | 1 | 16020 | 688 | 215 | 68.6 | 794/800 |
| no-agent | 2 | 16204 | 666 | 192 | 72.2 | 792/800 |
| no-agent | 3 | 15461 | 676 | 137 | 53.2 | 782/800 |
| agent | 1 | 28953 | 1146 | 388 | 46.9 | 750/800 |
| agent | 2 | 29484 | 1157 | 145 | 50.7 | 731/800 |
| agent | 3 | 30370 | 1117 | 197 | 45.4 | 772/800 |

**Round 2**

| Group | Run | Startup (ms) | RSS (MB) | Heap used (MB) | Throughput (req/s) | Success/total |
|---|---|---|---|---|---|---|
| no-agent | 1 | 18696 | 676 | 123 | 61.9 | 788/800 |
| no-agent | 2 | 15041 | 665 | 168 | 57.1 | 792/800 |
| no-agent | 3 | 15532 | 687 | 189 | 60.4 | 795/800 |
| agent | 1 | 31170 | 1147 | 324 | 48.8 | 786/800 |
| agent | 2 | 31750 | 1161 | 368 | 51.7 | 766/800 |
| agent | 3 | 29002 | 1150 | 374 | 56.0 | 764/800 |

### Summary (median of 6 samples across two rounds)

| Metric | No agent | Agent | Change |
|---|---|---|---|
| Startup to healthy | 15.8 s | 29.9 s | **+14.2 s (+90%)** |
| Resident RSS | 676 MB | 1 149 MB | **+473 MB (+70%)** |
| Throughput (median) | 61.2 req/s | 49.8 req/s | **−18.6%** |
| Request success rate | 98.8% | 95.2% | −3.6 percentage points |

Notes:

- Heap usage fluctuates widely between groups and runs (123–388 MB) and is unsuitable as a conclusion basis; RSS is much more stable and includes the agent's own class loading, buffers and thread overhead.
- Throughput varies noticeably between runs (53.2–72.2 without the agent, 45.4–56.0 with it), so only the median is used as an order-of-magnitude reference, not for conclusions about single numbers.
- The load contained a few non-200 responses (mostly 401, not 5xx); the success-rate difference between groups under concurrency is real, but this experiment did not further attribute it to session concurrency or agent queuing; it does not affect the judgment that "the agent has measurable overhead".
- Across nine application services (eight business services + gateway), RSS alone adds about **4.3 GB**; adding the three long-running OAP/UI/BanyanDB containers (OAP already capped at 1 GB) makes this the main cost of keeping SkyWalking locally.

## 24.6 Compatibility and Observations

This is the most valuable output of the experiment, ordered by severity:

1. **Spring 6/7 server plugins are not loaded by default**. 9.8.0 puts `apm-springmvc-annotation-6.x`, `apm-spring-webflux-6.x` and `apm-spring-cloud-gateway-4.x` under `optional-plugins/`; without assembling them, only the agent's own exporter calls to Tempo appear as spans, with no business entry trace. `fetch-agent.sh` enables these three plugins for the project's stack.
2. **The Lettuce plugin is incompatible with the current Reactor**. Current Lettuce/Reactor removed `Mono#subscriberContext`, so `RedisReactiveCommandsInstrumentationV5`'s witness does not hold, yet `TracedCommand`'s complete/cancel interceptors are still called, continuously throwing `NullPointerException` (about 2MB of agent logs within 5 minutes in testing). `apm-lettuce-*` was moved to `expired-plugins/`, at the cost of losing Redis client spans.
3. **The exporter's own requests are instrumented**. The agent also records the OTel exporter's POST to Tempo as spans (`/v1/traces`, `Async/v1/traces`, `Callback/onResponse`). This is noise from two instrumentation systems coexisting, not a business trace; the acceptance script filters it by `endpointId`.
4. **BanyanDB's query model differs from ES**. `queryBasicTracesByName` errors directly on BanyanDB; `queryTraces(serviceId, endpointId)` must be used; the time-window format is `yyyy-MM-dd HHmm` (minute precision).
5. **Method-level profiling boundary**. The agent automatically covers the framework layer (WebFlux/MVC, JDBC, HTTP Client and more); business Service methods are outside default instrumentation and need `apm-toolkit-trace` + `@Trace` for method-level spans. The SDK side can instrument business code explicitly with Micrometer Observation. The two "method-level" capabilities are not at the same level.

## 24.7 Selection Conclusion

**Tempo is not replaced; SkyWalking remains an optional auxiliary comparison stack.** The reasons have
three layers:

1. **Functionally, both can reconstruct cross-service traces**. The same request is reconstructed as the full `iboot-gateway → iboot-system` trace on both Tempo and SkyWalking, and the acceptance script is repeatable. This is SkyWalking's main value: zero intrusion by the agent and automatic service topology discovery without writing instrumentation into every service.
2. **Compatibility cost is higher than expected and concentrated on Spring Boot 4 / Spring 7**. Spring 6/7 server plugins are not loaded by default and must be assembled manually from `optional-plugins`; the Lettuce plugin is incompatible with the current Reactor and continuously throws NPE; the OTel exporter's own outbound requests are instrumented by the agent, creating noise. These are not configuration errors but the agent's adaptation to the latest frameworks lagging behind; every Spring upgrade requires re-validating the plugin matrix.
3. **The existing Tempo + OTel SDK already covers current needs**, and lives on the same observation surface as Grafana, Prometheus and ELK; replacing it requires proving net benefit, and the confirmed benefits here (zero intrusion, topology) do not offset three extra long-running components, plugin-compatibility maintenance and dual-instrumentation noise.

**When each fits:**

| Scenario | Better fit |
|---|---|
| No code changes, quick onboarding of an legacy system, automatic topology | SkyWalking agent |
| Business method-level instrumentation on the same observation model as existing Micrometer metrics | OTel SDK (current approach) |
| Comparing agent and SDK instrumentation and validating framework compatibility | Both in parallel (this experiment) |
| Tight local resources, fewer stateful components to maintain | Tempo (single container) |
| Production APM needing topology, alerting and a unified service list | Managed cloud options such as ARMS (re-evaluate in phase 3) |

**The quantitative conclusion supports this judgment**: with `iboot-system` as the sample, the agent
increased startup-to-healthy from 15.8 s to 29.9 s (+90%), resident RSS from 676 MB to 1 149 MB (+70%),
median throughput from 61.2 to 49.8 req/s (−18.6%), and success rate from 98.8% to 95.2%. Across nine
application services (eight business services + gateway), RSS alone adds about 4.3 GB, not counting the
three OAP/UI/BanyanDB containers. For a local development machine with 30 GB of memory, this cost does not
match the current value of "Tempo is already enough".

The final conclusion: **Tempo remains the main path; SkyWalking stays as an optional comparison stack that
can be removed as a whole and is not promoted.** If a clear "zero-intrusion topology discovery"
requirement appears later, re-evaluate with this experiment's data; at that point prefer phase-3 managed
cloud APM (ARMS and similar) rather than maintaining OAP + BanyanDB locally long-term.

## 24.8 Removal and Retention

This experiment does not automatically replace Tempo. Regardless of the conclusion:

- After turning off `IBOOT_SKYWALKING_ENABLED` and restarting services, the system returns to pure Tempo; in testing, the full ten-service stack started without the agent and all were healthy in 119 seconds, with no `-javaagent` in process commands and no SkyWalking connection attempts;
- `docker compose -f docker/docker-compose.yml --profile apm down -v` removes the auxiliary stack and storage volumes;
- If a decision is made to keep SkyWalking long-term, start a separate change to promote the auxiliary stack and update the capability index; this experiment does not expand scope automatically.
