# 11 Observability Design

> Language: [English](./11-observability.md) · [中文](../zh/11-可观测性设计.md)

## Table of Contents

1. [Overview](#overview)
2. [Monitoring Architecture](#monitoring-architecture)
3. [Metrics](#metrics)
4. [Logging](#logging)
5. [Distributed Tracing](#distributed-tracing)
6. [Alerting](#alerting)
7. [Grafana Dashboards](#grafana-dashboards)
8. [Long-Term Storage (Thanos)](#long-term-storage-thanos)
9. [Metric Details](#metric-details)
10. [Operations Guide](#operations-guide)
11. [SLO Baseline](#slo-baseline)

---

## Overview

### 11.1 The Three Pillars of Observability

iBoot uses a modern observability stack for complete system visibility:

| Pillar | Stack | Purpose | Data retention |
|------|--------|------|----------|
| **Metrics** | Prometheus + Thanos + Grafana | Numeric monitoring data with aggregation and trend analysis | Raw 30 days, 5-minute aggregates 90 days, 1-hour aggregates 1 year |
| **Logging** | ELK Stack (Elasticsearch + Logstash + Kibana) | Structured log collection, storage and search | 30 days by default, configurable |
| **Tracing** | OpenTelemetry + Grafana Tempo | Distributed tracing and request-path analysis | Tempo local disk, no retention configured |

### 11.2 Monitoring Coverage

```
┌─────────────────────────────────────────────────────────┐
│                    Business layer                       │
│  Login success/failure, online users, business success rate, cache hit rate │
├─────────────────────────────────────────────────────────┤
│                    Application layer                    │
│  JVM memory, GC count, thread count, HTTP latency, error rate │
├─────────────────────────────────────────────────────────┤
│                    Middleware layer                     │
│  MySQL connections/slow queries, Redis connections/hit rate, Druid pool │
├─────────────────────────────────────────────────────────┤
│                    Infrastructure layer                 │
│  CPU usage, memory usage, disk usage, network I/O       │
└─────────────────────────────────────────────────────────┘
```

### 11.3 Technology Components

| Component | Version | Responsibility |
|------|------|------|
| Spring Boot Actuator | 4.0.3 | Application health checks and metrics endpoints |
| Micrometer | 1.16.x | Metrics facade supporting multiple monitoring systems |
| Prometheus | 3.16.0 | Time-series database for collecting and storing metrics |
| Thanos | 0.42.5 | Prometheus HA extension with long-term storage and global queries |
| Grafana | 13.2.6 | Dashboards with PromQL queries and data presentation |
| Alertmanager | 0.35.0 | Alert routing, deduplication, silencing and notifications |
| Spring Boot OpenTelemetry | 4.0.3 | Application instrumentation and OTLP reporting |
| Grafana Tempo | 2.10.9 | Distributed tracing backend, a Grafana data source |
| Elasticsearch | 9.5.5 | Distributed search engine storing logs |
| Kafka | 4.4.0 | Log buffer decoupling services from Logstash; KRaft, single node, 24-hour retention |
| Logstash | 9.5.5 | Log collection and processing pipeline |
| Kibana | 9.5.5 | Log visualization and exploration UI |
| Node Exporter | 1.12.1 | Host system metrics |
| MySQL Exporter | 0.21.0 | MySQL database metrics |
| Redis Exporter | 1.97.0 | Redis cache metrics |
| ES Exporter | 1.11.0 | Elasticsearch cluster metrics |

> These components are the collection and presentation foundation for SRE Native; SLI/SLO, burn-rate
> alerts, trace-log correlation and cost visibility are still roadmap items. See
> [ROADMAP §8 SRE Native](../../ROADMAP.md) (Chinese).

---

## Monitoring Architecture

### 11.4 Overall Architecture

```
                              ┌──────────────────┐
                              │    Grafana       │
                              │  (Dashboards)    │
                              │   :3000          │
                              └────────┬─────────┘
                                       │
                    ┌──────────────────┼──────────────────┐
                    │                  │                  │
              ┌─────▼─────┐    ┌──────▼──────┐   ┌──────▼──────┐
              │ Thanos    │    │ Alertmanager│   │   Kibana    │
              │ Query     │    │  (Alerting) │   │ (Log explore)│
              │ :19192    │    │   :9093     │   │   :5601     │
              └─────┬─────┘    └─────────────┘   └──────┬──────┘
                    │                                   │
        ┌───────────┼───────────┐              ┌───────▼───────┐
        │           │           │              │ Elasticsearch │
  ┌─────▼─────┐ ┌──▼───────┐ ┌─▼──────────┐  │    :9200      │
  │ Prometheus│ │ Thanos   │ │  Thanos    │  │               │
  │   :9090   │ │ Sidecar  │ │  Compact   │  │               │
  └─────┬─────┘ │ :19191   │ │ :19194     │  └───────────────┘
        │       └───────────┘ └────────────┘         ▲
        │                                             │
  ┌─────▼─────────────────────────────────────────────┘
  │             Logstash
  │          (kafka input)
  │                 ▲
  │                 │ group: iboot-logstash
  │    ┌────────────┴────────────┐
  │    │   Kafka :9092           │
  │    │   topic: iboot-logs     │
  │    │   6 partitions / 24h retention │
  │    └────────────▲────────────┘
  │                 │
  │    ┌────────────┴────────────┐
  │    │  Application logs (JSON)│
  │    └─────────────────────────┘
  │
  │    Exporters
  │    ┌─────────┐ ┌─────────┐ ┌──────────┐ ┌──────────┐
  └───►│ Node    │ │ MySQL   │ │  Redis   │ │    ES    │
       │ :9100   │ │ :9104   │ │  :9121   │ │  :9114   │
       └─────────┘ └─────────┘ └──────────┘ └──────────┘
                          │
        ┌─────────────────┼─────────────────┐
        │                 │                 │
  ┌─────▼─────┐   ┌───────▼───────┐  ┌──────▼──────┐
  │   MySQL   │   │    Redis      │  │iboot-system │
  │  database │   │    cache      │  │  :8080      │
  └───────────┘   └───────────────┘  │ (Metrics)   │
                                     └─────────────┘
```

Tracing is a parallel third data flow:

```
Applications (each iboot-* service, OpenTelemetry)
        │ OTLP/HTTP :4318 (TLS)
        ▼
     Tempo :3200 (TLS)
        │ query (HTTPS)
        ▼
    Grafana :3000
```

- Applications produce spans through `spring-boot-starter-opentelemetry`, with `management.opentelemetry.tracing.export.otlp.endpoint` pointing at Tempo.
- Tempo stores traces on local disk; Grafana's `Tempo` data source points at `https://tempo:3200` and verifies the server certificate with the local CA.
- 9095 is Tempo's in-process frontend↔querier gRPC port and is not published to the host; external receive and query ports provide TLS only.
- Logs and traces are correlated by `traceId`; see the "Distributed Tracing" chapter.

### 11.5 Data Flows

**Metrics pipeline:**

1. **Collection**
   - iboot-system exposes `/actuator/prometheus` through Micrometer
   - Exporters collect infrastructure metrics (MySQL, Redis, Node, Elasticsearch)
   - Scrape intervals: 10s for application metrics, 15s for infrastructure metrics

2. **Transport**
   - Prometheus pulls target endpoints periodically
   - Static configuration, file service discovery and DNS service discovery are supported

3. **Storage**
   - Prometheus TSDB stores recent data (24h locally)
   - Thanos Sidecar uploads blocks to Silo object storage in real time
   - Thanos Store loads historical data from object storage
   - Thanos Compact compacts and downsamples (30d raw → 90d 5m → 1y 1h)

4. **Query**
   - Thanos Query provides a unified query entry
   - PromQL is supported
   - Real-time and historical data are merged automatically

5. **Presentation**
   - Grafana uses Thanos Query as its data source
   - Preconfigured dashboards
   - Custom PromQL queries are supported

**Logging pipeline:**

1. **Collection**
   - All deployable services (including `iboot-ops`) use the same Logback template to write `logs/<app>.log` and `logs/<app>-error.log`
   - Structured JSON logs are also delivered to the Kafka `iboot-logs` topic; the `app` field comes from `spring.application.name`
   - Delivery is a side channel: when the bounded ring buffer is exhausted, events are dropped instead of blocking business threads; Kafka unavailability does not affect requests or startup

2. **Transport**
   - Kafka runs as a single KRaft node; all three listeners use SASL_SSL: `kafka:9092` (in containers), `localhost:29092` (host processes and tools), controller `9093` (not published)
   - SASL accounts are separated by purpose: `iboot_log` writes logs, `iboot_logstash` reads logs and the consumer group, `iboot_tools` is for operations; ACLs deny by default
   - Logstash consumes `iboot-logs` as consumer group `iboot-logstash`; offsets are committed in Kafka `__consumer_offsets`
   - The topic retains 24 hours as a buffer only; logs outside the window cannot be replayed, and long-term records are held by Elasticsearch

3. **Storage**
   - Logstash writes to Elasticsearch after processing
   - Indices are created daily (`iboot-logs-YYYY.MM.dd`) and the `app` field distinguishes source services
   - Index names and fields (`app`, `traceId`) stay unchanged across the tracing change, so `iboot-monitor` log queries need no modification

4. **Presentation**
   - Kibana connects to Elasticsearch over HTTPS as `kibana_system`; the portal entry page explains that UI login uses an ES user; Grafana and exporters also use HTTPS and the local CA
   - Full-text search, field filtering and visualizations are supported

---

### 11.5.1 "Per-Service Self-Monitoring Instrumentation" vs. "Monitoring Service Read Side"

These two concepts are easy to confuse after the split, and confusing them results in **dashboards
silently going empty** with no error.

| | Self-monitoring instrumentation | Monitoring service read side |
|---|---|---|
| Owner | In-process components of each service | `iboot-monitor` (port 8087) |
| Examples | `MonitorFilter`, `MonitoringInterceptor`, `BusinessMetricsService`, `DruidMetricsBinder`, `CustomHealthIndicator` | `/api/log/**`, `/api/online/**`, `/api/monitor/{server,redis,silo}` |
| Role | Expose this process's HTTP latency, business metrics and pool metrics to Prometheus | Read audit tables, shared Redis, Elasticsearch and middleware state for page queries |
| Consequence if missing | The service's Grafana panels have no data | Log and session pages are unavailable |

Test: ask "whose data does it read?" If the answer is "my own process", it is instrumentation and stays
in the service (it may move into the kernel later); if the answer is "tables written by others or shared
middleware", it belongs to the monitoring service.

For this reason, only read-side components should appear in
`com.iboot.monitor.infrastructure.config`; moving something like `DruidMetricsBinder` into the monitoring
service would make the admin side and other services lose their own pool metrics.

### 11.5.2 Operations Console: Per-Instance Inspection and Runtime Control

`iboot-ops` (port 8089) is a fourth observation surface, independent of metrics, logs and traces. It
pulls all `iboot-*` instances through Nacos `DiscoveryClient` and aggregates their Actuator pages; it
**does not** store metrics, search logs or analyze traces.

| Tool | Question it answers |
|---|---|
| Prometheus + Grafana | Error rate, P95 and capacity trends over time |
| ELK | Log and exception context for a TraceId |
| Tempo | Which services a request crossed |
| `iboot-ops` | How this instance's heap looks now, where threads are stuck, setting a logger to DEBUG, viewing env/config/beans/caches/scheduled jobs |

Business services do not need an SBA client; the console limits discovery with
`spring.boot.admin.discovery.services=iboot-*` and ignores itself. In development it opens from the
portal's "Server Monitoring" page as a same-origin proxy link in a new tab; in production it allows
intranet access only, and the public gateway does not provide a `/sba` route. Console unavailability does
not affect any business endpoint.

---

## Metrics

### 11.6 Spring Boot Actuator Configuration

**Core application.yml configuration:**

```yaml
management:
  # Exposed endpoints
  endpoints:
    web:
      exposure:
        include: health,info,metrics,beans,env,configprops,mappings,logfile,threaddump,caches,scheduledtasks,conditions,prometheus
      base-path: /actuator

  # Endpoint details
  endpoint:
    health:
      show-details: always  # Show detailed health information
      roles: ADMIN          # Only the ADMIN role can access
    logfile:
      external-file: logs/iboot-system.log  # External log file path

  # Application information
  info:
    git:
      mode: full    # Show full Git information
    build:
      enabled: true
    env:
      enabled: true

  # Metrics configuration
  metrics:
    distribution:
      percentiles-histogram:
        http.server.requests: true   # HTTP request latency histogram
        jdbc.connections.usage: true # Database connection usage histogram
        cache.requests: true         # Cache request latency histogram
      percentiles:
        http.server.requests: 0.5, 0.95, 0.99  # P50/P95/P99

    enable:
      jvm: true           # JVM metrics
      system: true        # System metrics
      logback: true       # Logback metrics
      tomcat: true        # Tomcat metrics
      spring-data: true   # Spring Data metrics

    tags:
      application: iboot-system  # Common tags
      namespace: default
```

**Contract across microservices:** every deployable module must include
`micrometer-registry-prometheus` and declare `application` (equal to `spring.application.name`) and
`namespace` in `management.metrics.tags`. Grafana's backend overview, Spring Boot and JVM dashboards use
the `application` tag to distinguish modules; without the tag or the registry dependency, the module does
not appear on dashboards and `/actuator/prometheus` may return 404/500 for that module. When adding a module, add these
two items before onboarding it to dashboards.

### 11.7 Custom Business Metrics

**BusinessMetricsService implementation:**

```java
@Service
@Slf4j
public class BusinessMetricsService {

    @Autowired
    private MeterRegistry meterRegistry;

    // User login metrics
    private Counter userLoginSuccessCounter;
    private Counter userLoginFailedCounter;
    private AtomicInteger onlineUserCount;

    // Business process metrics
    private Timer businessProcessTimer;
    private Counter businessProcessSuccessCounter;
    private Counter businessProcessFailedCounter;

    // Cache metrics
    private Gauge cacheHitRateGauge;
    private AtomicInteger cacheHitCount;
    private AtomicInteger cacheTotalCount;

    // File operation metrics
    private Counter fileUploadCounter;
    private Counter fileDownloadCounter;
    private DistributionSummary fileUploadSizeSummary;

    @PostConstruct
    public void init() {
        // Successful logins
        userLoginSuccessCounter = Counter.builder("user_login_success")
                .description("Successful user logins")
                .tag("application", "iboot-system")
                .register(meterRegistry);

        // Failed logins
        userLoginFailedCounter = Counter.builder("user_login_failed")
                .description("Failed user logins")
                .tag("application", "iboot-system")
                .register(meterRegistry);

        // Online users (real-time Gauge value)
        onlineUserCount = new AtomicInteger(0);
        Gauge.builder("user_online_count", onlineUserCount, AtomicInteger::get)
                .description("Online user count")
                .tag("application", "iboot-system")
                .register(meterRegistry);

        // Business process duration (Timer)
        businessProcessTimer = Timer.builder("business_process_duration")
                .description("Business process duration")
                .tag("application", "iboot-system")
                .register(meterRegistry);

        // Cache hit rate (Gauge percentage)
        cacheHitRateGauge = Gauge.builder("cache_hit_rate_percent", this, this::calculateCacheHitRate)
                .description("Cache hit rate")
                .tag("application", "iboot-system")
                .baseUnit(BaseUnits.PERCENT)
                .register(meterRegistry);
    }

    // Record a successful login
    public void recordUserLoginSuccess() {
        userLoginSuccessCounter.increment();
        onlineUserCount.incrementAndGet();
    }

    // Record a failed login
    public void recordUserLoginFailed() {
        userLoginFailedCounter.increment();
    }

    // Record a cache hit
    public void recordCacheHit() {
        cacheHitCount.incrementAndGet();
        cacheTotalCount.incrementAndGet();
    }

    // Record a cache miss
    public void recordCacheMiss() {
        cacheTotalCount.incrementAndGet();
    }

    private double calculateCacheHitRate() {
        int total = cacheTotalCount.get();
        if (total == 0) return 0.0;
        return (double) cacheHitCount.get() / total * 100;
    }
}
```

**Usage example:**

```java
@Service
public class AuthService {

    @Autowired
    private BusinessMetricsService metricsService;

    public LoginResult login(String username, String password) {
        try {
            // Authentication logic
            User user = authenticate(username, password);

            // Record a successful login
            metricsService.recordUserLoginSuccess();

            return LoginResult.success(user);

        } catch (AuthenticationException e) {
            // Record a failed login
            metricsService.recordUserLoginFailed();
            throw e;
        }
    }

    public <T> T executeBusinessProcess(String processType, Supplier<T> process) {
        // Start timing
        Timer.Sample sample = metricsService.startBusinessProcess();

        try {
            T result = process.get();

            // Record success
            metricsService.recordBusinessProcessSuccess(sample, processType);

            return result;

        } catch (Exception e) {
            // Record failure
            metricsService.recordBusinessProcessFailed(sample, processType);
            throw e;
        }
    }
}
```

### 11.7.1 AI Service Metrics and Alerts

`iboot-ai` exposes these metrics through Micrometer; Prometheus adds an `iboot-ai` job that scrapes
`host.docker.internal:8081/actuator/prometheus`:

| Metric | Type | Description |
|------|------|------|
| `iboot_ai_chat_requests_total` | Counter | Request volume, with `outcome` distinguishing success/failure |
| `iboot_ai_tokens_total` | Counter | Token usage, by `type=prompt/completion` |
| `iboot_ai_first_token_seconds` | Timer | First-token latency, including p50/p95 |
| `iboot_ai_chat_duration_seconds` | Timer | Full conversation duration |
| `iboot_ai_errors_total` | Counter | Failure count, by `reason` |
| `iboot_ai_quota_rejected_total` | Counter | Quota rejections, by `scope=global/user` |
| `iboot_ai_rag_requests_total` | Counter | Knowledge-base Q&A requests, by `outcome` and `degraded` |
| `iboot_ai_rag_empty_results_total` | Counter | Knowledge-base retrievals with empty results |
| `iboot_ai_rag_embedding_tokens_total` | Counter | Embedding tokens, by `stage=document/query` |
| `iboot_ai_rag_ocr_pages_total` | Counter | OCR pages, by `outcome` |
| `iboot_ai_rag_ocr_tokens_total` | Counter | Estimated OCR tokens |
| `iboot_ai_rag_ocr_duration_seconds` | Timer | OCR per-page duration |
| `iboot_ai_rag_ocr_quota_rejected_total` | Counter | OCR daily-page quota rejections |
| `iboot_ai_agent_runs_total` | Counter | Agent runs, by `outcome=completed/pending/error` |
| `iboot_ai_agent_tool_calls_total` | Counter | Tool calls, by `tool` and `outcome` |
| `iboot_ai_agent_tool_duration_seconds` | Timer | Tool execution duration, by `tool` |
| `iboot_ai_agent_approvals_total` | Counter | Confirmation decisions, by `decision=approved/rejected` |
| `iboot_ai_agent_approval_bypass_blocked_total` | Counter | Blocked unauthorized execution attempts (should be 0 in production) |
| `iboot_ai_agent_steps` | Counter | Cumulative model invocation steps |
| `iboot_ai_agent_trigger_total` | Counter | Trigger intake results, by `source`, `event`, and `result=accepted/no_definition/duplicate/rejected/failed` |
| `iboot_ai_agent_trigger_runs_total` | Counter | Trigger run results, by `source`, `event`, and `status` |
| `iboot_agent_trigger_client_total` | Counter | Business-service trigger client results, by `event` and `result=success/auth_failed/rejected/unavailable/suppressed` |
| `iboot_ai_agent_graph_runs_total` | Counter | Graph runs, by `outcome=completed/pending/rejected/expired/failed` |
| `iboot_ai_agent_graph_node_duration_seconds` | Timer | Graph node duration, by `type` and `status` |
| `iboot_ai_agent_graph_retries_total` | Counter | Graph node retries, by `node` |
| `iboot_ai_agent_graph_approvals_total` | Counter | Graph-level confirmation decisions, by `decision=approved/rejected/expired` |
| `iboot_ai_agent_graph_failures_total` | Counter | Graph run failures, by `code` |
| `iboot_ai_graph_sync_total` | Counter | Graph sync count, by `outcome=success/failure` |
| `iboot_ai_graph_sync_duration_seconds` | Timer | Sync duration, by `outcome` |
| `iboot_ai_graph_queries_total` | Counter | Graph query count, by `template` and `outcome` |
| `iboot_ai_graph_query_duration_seconds` | Timer | Graph query duration, by `template` |
| `iboot_ai_wiki_compile_jobs_total` | Counter | Wiki compile job results, by `outcome=completed/failed` |
| `iboot_ai_wiki_compile_duration_seconds` | Timer | Wiki compile duration, by `outcome` |
| `iboot_ai_wiki_pages` | Gauge | Wiki page count, by `state=DRAFT/PUBLISHED/STALE` |
| `iboot_ai_wiki_query_total` | Counter | Wiki page query results, by `outcome=success/error/no_hit` |
| `iboot_ai_wiki_claims_broken_total` | Counter | Broken Wiki claims (should be 0) |

Alert rules are in `docker/scripts/prometheus/alerts/ai-alerts.yml`: service unavailable, 24-hour token
over threshold, high chat error rate, first-token p95 over 3 seconds, and a surge in quota rejections;
RAG adds high error rate, too many empty results, OCR daily pages approaching quota and OCR quota
rejections; agents add "unconfirmed write attempt" (critical) and high tool failure rate. The Grafana
dashboard is "iBoot AI Metrics" (uid `iboot-ai-metrics`), covering RAG requests, embedding tokens, empty
results, OCR pages and quota rejections, plus agent runs, tool calls, confirmation decisions and bypass
blocking; Wiki adds high compile failure rate and broken-claim alerts, and Grafana adds Wiki compile job, compile duration, page state, query and broken-claim panels. The 1.4 graph metrics (`iboot_ai_graph_*`) are scraped by the same Prometheus job and are not
yet on a preset dashboard; query them in Grafana by template dimension as needed.
A3 adds three prebuilt panels: graph runs, graph node p95 duration, and graph retries/confirmations.
A4a adds no new metrics: cross-service tools reuse the existing tool-call, confirmation and run-outcome
metrics. The approval and job internal write endpoints record operation logs with an "智能体工具-*"
title so agent-originated writes stay distinguishable from manual operations.

A4b adds trigger intake and run-result metrics: `iboot_ai_agent_trigger_total` by source, event and
result, and `iboot_ai_agent_trigger_runs_total` by run status. Alert on the ratio of `result=rejected`,
`result=failed`, and runs with `status=failed`; the first version adds no preset Grafana panel and can
be queried ad hoc by `source`/`event`.

Automatic job-failure analysis (A4b-2b) records client outcomes in
`iboot_agent_trigger_client_total{event=JOB_FAILED}`: `success`, `auth_failed`, `rejected`,
`unavailable` and `suppressed`. Alert on a surge in `suppressed`, and on `auth_failed` /
`unavailable`; `suppressed` only means cooldown or the daily limit took effect, not a failure. The AI
side keeps using the `source=job,event=JOB_FAILED` intake and run metrics.

### 11.7.2 Sentinel Governance Metrics

`iboot-sentinel` writes governance metrics into Micrometer through Sentinel's `MetricExtension` extension
point. All metrics carry the `application` tag (value `spring.application.name`), and resource metrics also
carry a `resource` tag:

| Metric | Type | Description |
|------|------|------|
| `sentinel_pass_total` | Counter | Pass count, by `resource` |
| `sentinel_success_total` | Counter | Success count, by `resource` |
| `sentinel_block_total` | Counter | Block count, by `resource` and `rule` (flow/degrade/system/authority/param) |
| `sentinel_exception_total` | Counter | Business exception count, by `resource` |
| `sentinel_rt_seconds` | Timer | Response time, by `resource`; p95 is computable |
| `sentinel_threads` | Gauge | Current concurrent threads for the resource, by `resource` |

Common PromQL:

```promql
# Flow-control block rate by resource
sum by (resource) (rate(sentinel_block_total{rule="flow"}[1m]))

# Circuit-breaking/degradation blocks aggregated by service
sum by (application) (rate(sentinel_block_total{rule="degrade"}[5m]))

# RT p95 by resource
histogram_quantile(0.95, sum by (le, resource) (rate(sentinel_rt_seconds_bucket[5m])))
```

Responsibility boundary: **Sentinel Dashboard shows real-time curves and rule state for a single resource**
and does not provide long-term storage or alerting; **Prometheus/Grafana handles cross-instance aggregation,
alerting and co-display with HTTP/JVM metrics**. Stopping the Dashboard does not affect `sentinel_*`
collection.

### 11.8 Method-Level Performance Monitoring (@Timed)

**Configuration:**

```java
@Configuration
public class MetricsConfig {

    @Bean
    public TimedAspect timedAspect(MeterRegistry registry) {
        return new TimedAspect(registry);
    }
}
```

**Usage:**

```java
@Service
public class UserService {

    @Autowired
    private UserRepository userRepository;

    @Timed(value = "user.get", description = "User lookup duration", percentiles = {0.5, 0.95, 0.99})
    public User getUserById(Long id) {
        return userRepository.findById(id);
    }

    @Timed(value = "user.create", description = "User creation duration")
    public User createUser(CreateUserRequest request) {
        // Creation logic
    }
}
```

### 11.9 Druid Connection Pool Monitoring

**DruidMetricsBinder implementation:**

```java
@Component
public class DruidMetricsBinder {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private MeterRegistry meterRegistry;

    @PostConstruct
    public void bindMetrics() {
        if (dataSource instanceof DruidDataSource) {
            DruidDataSource druidDataSource = (DruidDataSource) dataSource;

            // Active connections
            Gauge.builder("db.connection.active", druidDataSource, DruidDataSource::getActiveCount)
                    .description("Active database connections")
                    .tag("pool", "druid")
                    .register(meterRegistry);

            // Idle connections
            Gauge.builder("db.connection.idle", druidDataSource, DruidDataSource::getPoolConnectionCount)
                    .description("Idle database connections")
                    .tag("pool", "druid")
                    .register(meterRegistry);

            // Threads waiting for a connection
            Gauge.builder("db.connection.wait", druidDataSource, DruidDataSource::getWaitThreadCount)
                    .description("Threads waiting for a connection")
                    .tag("pool", "druid")
                    .register(meterRegistry);
        }
    }
}
```

### 11.10 HTTP Request Monitoring Filter

**MonitorFilter implementation:**

```java
@Component
@Order(1)
public class MonitorFilter implements Filter {

    @Autowired
    private MonitorUtils monitorUtils;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;

        String method = httpRequest.getMethod();
        String uri = httpRequest.getRequestURI();

        long startTime = System.currentTimeMillis();

        try {
            chain.doFilter(request, response);
        } finally {
            long duration = System.currentTimeMillis() - startTime;
            String outcome = String.valueOf(httpResponse.getStatus()).startsWith("2") ? "SUCCESS" : "FAILURE";

            // Record request count and duration
            monitorUtils.incrementRequest(uri, method, outcome);

            Timer.Sample sample = Timer.start(monitorUtils.getMeterRegistry());
            sample.stop(Timer.builder("http.server.requests")
                    .tag("method", method)
                    .tag("uri", uri)
                    .tag("status", String.valueOf(httpResponse.getStatus()))
                    .tag("outcome", outcome)
                    .register(monitorUtils.getMeterRegistry()));
        }
    }
}
```

---

## Logging

### 11.11 Logback Configuration

**logback-spring.xml:**

> The file lives at `iboot-kernel/src/main/resources/logback-spring.xml` and is shared by the eight
> business services that depend on the kernel; the gateway and operations console do not depend on the
> kernel and each keep an equivalent configuration. The appender itself comes from the `iboot-logging`
> module, and all three configurations reference the same class. The application name comes from
> `spring.application.name` through `<springProperty>`, so new services need no logging changes.

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration>
    <springProperty scope="context" name="APP_NAME" source="spring.application.name" defaultValue="iboot"/>
    <springProperty scope="context" name="LOG_HOME" source="iboot.logging.dir" defaultValue="logs"/>
    <springProperty scope="context" name="KAFKA_LOGGING_ENABLED" source="iboot.logging.kafka.enabled" defaultValue="false"/>
    <springProperty scope="context" name="KAFKA_BOOTSTRAP_SERVERS" source="iboot.logging.kafka.bootstrap-servers" defaultValue="localhost:29092"/>
    <springProperty scope="context" name="KAFKA_SECURITY_PROTOCOL" source="iboot.logging.kafka.security-protocol" defaultValue="SASL_SSL"/>
    <springProperty scope="context" name="KAFKA_SASL_MECHANISM" source="iboot.logging.kafka.sasl-mechanism" defaultValue="PLAIN"/>
    <springProperty scope="context" name="KAFKA_SASL_USERNAME" source="iboot.logging.kafka.sasl-username" defaultValue="iboot_log"/>
    <springProperty scope="context" name="KAFKA_SASL_PASSWORD" source="iboot.logging.kafka.sasl-password" defaultValue=""/>
    <springProperty scope="context" name="KAFKA_TRUSTSTORE_LOCATION" source="iboot.logging.kafka.truststore-location" defaultValue="docker/certs/truststore.p12"/>
    <springProperty scope="context" name="KAFKA_TRUSTSTORE_PASSWORD" source="iboot.logging.kafka.truststore-password" defaultValue="changeit"/>
    <springProperty scope="context" name="KAFKA_TRUSTSTORE_TYPE" source="iboot.logging.kafka.truststore-type" defaultValue="PKCS12"/>

    <!-- Console output -->
    <appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
        <encoder>
            <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{50} - %msg%n</pattern>
            <charset>UTF-8</charset>
        </encoder>
    </appender>

    <!-- File output (rolling policy: daily + size) -->
    <appender name="FILE" class="ch.qos.logback.core.rolling.RollingFileAppender">
        <file>${LOG_HOME}/${APP_NAME}.log</file>
        <encoder>
            <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{50} - %msg%n</pattern>
            <charset>UTF-8</charset>
        </encoder>
        <rollingPolicy class="ch.qos.logback.core.rolling.TimeBasedRollingPolicy">
            <fileNamePattern>${LOG_HOME}/${APP_NAME}-%d{yyyy-MM-dd}.%i.log</fileNamePattern>
            <timeBasedFileNamingAndTriggeringPolicy class="ch.qos.logback.core.rolling.SizeAndTimeBasedFNATP">
                <maxFileSize>100MB</maxFileSize>
            </timeBasedFileNamingAndTriggeringPolicy>
            <maxHistory>30</maxHistory>
        </rollingPolicy>
    </appender>

    <!-- Separate error log file -->
    <appender name="ERROR" class="ch.qos.logback.core.rolling.RollingFileAppender">
        <file>${LOG_HOME}/${APP_NAME}-error.log</file>
        <encoder>
            <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{50} - %msg%n</pattern>
            <charset>UTF-8</charset>
        </encoder>
        <filter class="ch.qos.logback.classic.filter.LevelFilter">
            <level>ERROR</level>
            <onMatch>ACCEPT</onMatch>
            <onMismatch>DENY</onMismatch>
        </filter>
        <rollingPolicy class="ch.qos.logback.core.rolling.TimeBasedRollingPolicy">
            <fileNamePattern>${LOG_HOME}/${APP_NAME}-error-%d{yyyy-MM-dd}.%i.log</fileNamePattern>
            <maxFileSize>100MB</maxFileSize>
            <maxHistory>30</maxHistory>
        </rollingPolicy>
    </appender>

    <!-- Kafka structured delivery: drop when the buffer is full, never block business threads -->
    <appender name="KAFKA" class="com.iboot.logging.KafkaAppender">
        <enabled>${KAFKA_LOGGING_ENABLED}</enabled>
        <bootstrapServers>${KAFKA_BOOTSTRAP_SERVERS}</bootstrapServers>
        <topic>iboot-logs</topic>
        <clientId>${APP_NAME}</clientId>
        <ringBufferSize>8192</ringBufferSize>
        <encoder class="net.logstash.logback.encoder.LogstashEncoder">
            <customFields>{"app":"${APP_NAME}"}</customFields>
            <timestampPattern>yyyy-MM-dd'T'HH:mm:ss.SSSXXX</timestampPattern>
        </encoder>
    </appender>

    <root level="INFO">
        <appender-ref ref="CONSOLE"/>
        <appender-ref ref="FILE"/>
        <appender-ref ref="ERROR"/>
        <appender-ref ref="KAFKA"/>
    </root>

    <!-- Per-service business package levels are configured in application.yml logging.level -->

</configuration>
```

### 11.11.1 Log Delivery Switches

Centralized log delivery is controlled by two properties, both read through `<springProperty>`:

| Property | Environment variable | Default | Description |
|---|---|---|---|
| `iboot.logging.kafka.enabled` | `IBOOT_LOGGING_KAFKA_ENABLED` | `false` | Whether to create the Kafka producer and deliver |
| `iboot.logging.kafka.bootstrap-servers` | `IBOOT_LOGGING_KAFKA_BOOTSTRAP_SERVERS` | `localhost:29092` | Host default points at the mapped port |
| `iboot.logging.kafka.security-protocol` | `IBOOT_LOGGING_KAFKA_SECURITY_PROTOCOL` | `SASL_SSL` | Kafka accepts SASL_SSL only |
| `iboot.logging.kafka.sasl-mechanism` | `IBOOT_LOGGING_KAFKA_SASL_MECHANISM` | `PLAIN` | Password protected by TLS |
| `iboot.logging.kafka.sasl-username` | `IBOOT_LOGGING_KAFKA_SASL_USERNAME` | `iboot_log` | Log-topic write permission only |
| `iboot.logging.kafka.sasl-password` | `IBOOT_LOGGING_KAFKA_SASL_PASSWORD` | empty | Injected from `KAFKA_LOG_PASSWORD` |
| `iboot.logging.kafka.truststore-location` | `IBOOT_LOGGING_KAFKA_TRUSTSTORE_LOCATION` | `docker/certs/truststore.p12` | Host trust store; `/certs/truststore.p12` in containers |
| `iboot.logging.kafka.truststore-password` | `IBOOT_LOGGING_KAFKA_TRUSTSTORE_PASSWORD` | `changeit` | Local-development default only |
| `iboot.logging.kafka.truststore-type` | `IBOOT_LOGGING_KAFKA_TRUSTSTORE_TYPE` | `PKCS12` | Generated by `tls-init.sh` |

Precedence: explicit configuration (`-D` or environment variables) > defaults. Defaults exist so that
"not configured" and "disabled" are equivalent and create no connection.

| Scenario | Configuration | Expected behavior |
|---|---|---|
| Full Compose | `x-app-env` provides `true` and `kafka:9092`; no manual setup | Logs → Kafka → Logstash → ES |
| `dev-init.sh` (host JARs) | Starts kafka/kafka-init/logstash by default and injects `true` and `localhost:29092` | Logs → Kafka → Logstash → ES; runtime log page queryable |
| `dev-init.sh` + centralized logging off | Set `IBOOT_LOGGING_KAFKA_ENABLED=false` in `.env` | Console and local files only; no producer, no reconnect noise |
| Unit/integration tests | Unset, falls back to `false` | Tests do not connect to Kafka and are not slowed; tests needing real verification enable it explicitly |

> `timestampPattern` must include the timezone offset (`XXX`). Without it, Logstash treats local wall time
> as UTC, and the runtime log page then shifts by 8 hours when converting to the browser timezone.

When disabled, the appender still starts (for lifecycle consistency) but `append()` returns immediately:
no producer, no delivery, no network connection.

Delivery semantics and troubleshooting:

- **At least once**: retries after send timeouts may produce duplicate documents; ES has no unique key; the policy is "duplicates allowed, blocking not allowed".
- **Drop warning**: when the ring buffer is full, events are dropped and the base class writes throttled Logback status; shutdown has another warning for residual events. Print Logback status during troubleshooting to see them.
- **Indirect signals**: a sudden drop in Kibana logs filtered by `app`, or consumer lag shown by `kafka-consumer-groups.sh --describe`.

### 11.12 Structured Logging Conventions

**Log fields:**

| Field | Type | Description | Example |
|------|------|------|------|
| @timestamp | String | ISO8601 timestamp | 2026-03-11T10:30:00.123 |
| level | String | Log level | INFO, ERROR, WARN, DEBUG |
| message | String | Log message | User login successful |
| logger_name | String | Logger | com.iboot.system.application.service.AuthApplicationService |
| thread_name | String | Thread name | http-nio-8080-exec-1 |
| app | String | Application name | iboot-system |
| traceId | String | Trace ID (optional) | abc123def456 |
| spanId | String | Span ID (optional) | 789xyz |
| tags | Object | Structured arguments/tags (optional) | {"userId":"1001"} |
| event | Object | Original event (optional) | {"duration_ms":150} |

The centralized log JSON emits only the fields in the table above; `LogstashEncoder` disables logger context, so `KAFKA_*`, `LOG_HOME` and other configuration or connection credentials MUST NOT enter logs. Historical context-field cleanup and leaked-credential rotation are covered by [32 Log Sanitization and Credential Rotation](./32-log-sanitization-and-credential-rotation.md).

**Logging code example:**

```java
@Slf4j
@Service
public class AuthService {

    public LoginResult login(String username, String password) {
        log.info("User login request: username={}", username);

        try {
            User user = authenticate(username, password);

            log.info("User login successful: username={}, userId={}", username, user.getId());

            return LoginResult.success(user);

        } catch (BadCredentialsException e) {
            log.warn("User login failed (wrong password): username={}, ip={}",
                    username, getClientIp());
            throw e;

        } catch (AuthenticationException e) {
            log.error("User login failed: username={}, reason={}",
                    username, e.getMessage(), e);
            throw e;
        }
    }

    @Timed(value = "user.query", extraTags = {"type", "database"})
    public User getUserById(Long id) {
        log.debug("Query user: id={}", id);
        return userRepository.findById(id);
    }
}
```

### 11.13 Logstash Configuration

Logstash no longer listens on any TCP port: services deliver through Kafka only, and the old `5000`
(TCP JSON) and `5044` (Beats) inputs have been removed.

**logstash.conf:**

```conf
input {
  # Kafka buffer: services deliver to iboot-logs through Logback, and Logstash consumes into ES.
  kafka {
    bootstrap_servers => "kafka:9092"
    topics => ["iboot-logs"]
    group_id => "iboot-logstash"
    codec => json
    auto_offset_reset => "latest"
    consumer_threads => 2
    security_protocol => "SASL_SSL"
    sasl_mechanism => "PLAIN"
    sasl_jaas_config => "org.apache.kafka.common.security.plain.PlainLoginModule required username=iboot_logstash password=${KAFKA_LOGSTASH_PASSWORD};"
    ssl_truststore_location => "/certs/truststore.p12"
    ssl_truststore_password => "changeit"
    ssl_truststore_type => "PKCS12"
    ssl_endpoint_identification_algorithm => "https"
  }
}

filter {
  # Ensure the timestamp field exists
  if [timestamp] {
    date {
      match => ["timestamp", "ISO8601"]
      target => "@timestamp"
      remove_field => ["timestamp"]
    }
  }

  # Remove unnecessary fields
  mutate {
    remove_field => ["@version", "host", "port"]
  }
}

output {
  elasticsearch {
    hosts => ["https://elasticsearch:9200"]
    index => "iboot-logs-%{+YYYY.MM.dd}"
    ssl_enabled => true
    ssl_certificate_authorities => "/certs/rootCA.pem"
    user => "elastic"
    password => "${ELASTIC_PASSWORD}"
  }
}
```

The `iboot-logs` topic is created once by `kafka-init` (6 partitions, replica 1,
`retention.ms=86400000`); repeated runs are idempotent.

**Verify the pipeline:** inject a probe log into the topic, then search ES by `app` and `traceId`.

```bash
printf '%s\n' '{"@timestamp":"2026-11-09T20:58:00.000","app":"iboot-probe","traceId":"probe-trace-1","message":"probe"}' \
  | docker exec -i iboot-kafka /opt/kafka/bin/kafka-console-producer.sh \
      --bootstrap-server localhost:9092 --topic iboot-logs \
      --command-property security.protocol=SASL_SSL \
      --command-property sasl.mechanism=PLAIN \
      --command-property "sasl.jaas.config=org.apache.kafka.common.security.plain.PlainLoginModule required username=\"iboot_log\" password=\"${KAFKA_LOG_PASSWORD}\";" \
      --command-property ssl.truststore.location=/etc/kafka/secrets/truststore.p12 \
      --command-property ssl.truststore.password=changeit \
      --command-property ssl.truststore.type=PKCS12

curl -s --cacert docker/certs/ca/rootCA.pem -u elastic:"$ELASTIC_PASSWORD" \
  'https://localhost:9200/iboot-logs-*/_search?q=app:iboot-probe%20AND%20traceId:probe-trace-1&pretty'
```

---

## Distributed Tracing

Tracing records the full path of a request across services and middleware. Applications use Boot 4's
`spring-boot-starter-opentelemetry` to produce spans and report them over OTLP/HTTP to Grafana Tempo;
Grafana queries traces with Tempo as the data source and correlates them with ELK logs through `traceId`.

**Components and data flow:**

1. **Application side**: each service includes `spring-boot-starter-opentelemetry`, with `management.opentelemetry.tracing.export.otlp.endpoint` pointing at Tempo (`https://tempo:4318/v1/traces` in containers, `https://localhost:4318/v1/traces` by default on the host).
2. **Transport and storage**: Tempo receives OTLP/HTTP on 4318 (gRPC on 4317); both receive ports and the query port require TLS; traces are stored on local disk, configured in `docker/tempo/tempo.yaml`.
3. **Query**: the Grafana `Tempo` data source (uid fixed to `tempo`) points at `https://tempo:3200`, verifies certificates with the local CA, and links the service graph to Prometheus.
4. **Correlation**: `traceId` in logs matches Tempo traces, so Kibana can search the log context of the same request by `traceId`.

### Trace-Log Correlation

- **Trace → Logs**: the Tempo data source's `tracesToLogsV2` targets `iboot-elasticsearch`, queries `iboot-logs-*` by `traceId`, with a `5m` time shift in both directions.
- **Logs → Trace**: the Elasticsearch data source's `dataLinks` links the `traceId` log field to Tempo; a traceId in the logs panel opens the corresponding trace directly.
- **Alert → Trace**: the six SLO burn-rate alerts carry `trace_url`, opening the `iboot-trace-log` dashboard filtered by `application`. Prometheus alerts do not carry a concrete `traceId`, so the entry lands on trace search results and the operator selects a trace.
- **Provisioning constraint**: internal Grafana variables in data-source files must be written as `$${...}` (for example `$${__span.traceId}`, `$${__value.raw}`); otherwise provisioning expands the single `$` as an environment variable.
- **Regression**: `scripts/regress/trace-log.sh` checks the data-source links, dashboard and alert annotations, and uses one real request to verify that the same `traceId` appears in both Tempo and Elasticsearch; when `IBOOT_TRACING_ENABLED=false` it runs only the static checks and skips the runtime round-trip (the CI uses this mode).

**Portal entry:** "Observability Platform → Tempo Tracing" (permission code `monitor:tempo`) embeds
Grafana Explore in kiosk mode with the Tempo data source and `traceqlSearch` query type preselected. Tempo's
own 3200 port provides only the query API and status page, not a separate browser query UI; trace search,
TraceQL and the service graph are all presented by Grafana Explore.

**Switches and sampling:**

- `IBOOT_TRACING_ENABLED` (default `true`) controls whether spans are produced.
- `IBOOT_TRACING_SAMPLE` (default `1.0`) is the sampling probability; lower it for load tests or production as needed.
- `TEMPO_OTLP` overrides the OTLP report address.

> Metrics still use Prometheus (`management.otlp.metrics.export.enabled=false`) to avoid duplicate
> collection with existing dashboards.

### 11.13 SkyWalking Auxiliary Comparison Stack (Phase-2 Wrap-Up Experiment)

> This is an auxiliary comparison experiment, not the main path: Tempo remains the only official tracing
> backend, and SkyWalking is only for comparing agent instrumentation with SDK instrumentation; the whole
> stack can be removed after the experiment. Selection conclusions and raw data are in [docs/zh/24](<./24-skywalking-tempo-comparison.md>).

**Components and ports (`apm` profile):**

| Component | Image | Host port | Description |
|---|---|---|---|
| BanyanDB | `apache/skywalking-banyandb:0.11.2` | 17913 | Storage; server API must be 0.11 |
| OAP | `apache/skywalking-oap-server:11.1.0` | 11800 / 12800 / 17128 | gRPC reporting / GraphQL query / admin |
| Horizon UI | `apache/skywalking-ui:horizon-1.1.0` | 18082 | Query UI, account `skywalking/skywalking`, local machine only |

OAP and BanyanDB are an exact matched pair and cannot be upgraded independently; the current combination
is OAP 11.1.0 + BanyanDB 0.11.2 as a matched pair.

**Start, stop and remove:**

```bash
# Start the auxiliary stack (returns after all three containers are healthy)
docker compose -f docker/docker-compose.yml --profile apm up -d --wait

# Stop only the auxiliary stack, keeping storage volumes
docker compose -f docker/docker-compose.yml --profile apm stop skywalking-banyandb skywalking-oap skywalking-ui

# Remove entirely: delete containers and volumes without affecting business data or Tempo
docker compose -f docker/docker-compose.yml --profile apm down -v
```

**Agent download and injection:**

```bash
# Download 9.8.0 (only 9.8.0 fixes the missing entry span on Spring Framework 7 / Boot 4)
scripts/apm/fetch-agent.sh

# Start all services with the switch on; without the variable, behavior is identical to before the experiment
IBOOT_SKYWALKING_ENABLED=true scripts/dev-init.sh
```

When debugging a single service with Maven, append the same JVM arguments manually:

```bash
set -a; . ./.env; set +a
mvn -s /home/lam/repo/settings.xml -pl iboot-system -am spring-boot:run \
  -Dspring-boot.run.jvmArguments="-javaagent:$PWD/docker/skywalking/agent/skywalking-agent.jar -Dskywalking.agent.service_name=iboot-system -Dskywalking.collector.backend_service=127.0.0.1:11800 -Dskywalking.agent.sample_n_per_3_secs=-1"
```

**Acceptance and measurement:**

```bash
# The same request is reconstructed as a complete trace on both Tempo and SkyWalking
scripts/apm/verify.sh

# Agent impact on startup time, resident memory and throughput (restarts iboot-system)
scripts/apm/measure.sh
```

`verify.sh` reuses `scripts/regress/trace-chain.sh` on the Tempo side to query by `X-Trace-Id`; on the
SkyWalking side it fetches the latest traces within a fixed time window generated by the script through
OAP GraphQL, then validates the service set with `queryTrace`.

**Relationship with other components:**

- The auxiliary stack is not a startup dependency of any business service; stopping it affects neither business nor Tempo.
- No `apm-toolkit` and no `@Trace` on business methods; only the agent's automatic framework instrumentation.
- Full sampling by default (`sample_n_per_3_secs=-1`), representing the upper bound of agent overhead.

---

## Alerting

### 11.14 Prometheus Alert Rules

**alerts/iboot-alerts.yml (excerpt; the file is authoritative):**

```yaml
groups:
  - name: iboot-application
    interval: 30s
    rules:
      # Application down
      - alert: ApplicationDown
        expr: up{job="iboot-system"} == 0
        for: 1m
        labels:
          severity: critical
        annotations:
          summary: "Application {{ $labels.instance }} is down"
          description: "Application {{ $labels.instance }} is unreachable for {{ $value }} seconds"

      # HTTP error rate
      - alert: HighHttpErrorRate
        expr: |
          sum(rate(http_server_requests_seconds_count{outcome="SERVER_ERROR"}[5m]))
          / sum(rate(http_server_requests_seconds_count[5m])) > 0.05
        for: 5m
        labels:
          severity: warning
        annotations:
          summary: "HTTP error rate is too high"
          description: "HTTP error rate of {{ $labels.instance }} is {{ $value | humanizePercentage }} (threshold: 5%)"

      # HTTP latency (P99)
      - alert: HighHttpLatency
        expr: |
          histogram_quantile(0.99, sum(rate(http_server_requests_seconds_bucket[5m])) by (le)) > 2
        for: 5m
        labels:
          severity: warning
        annotations:
          summary: "HTTP request latency is too high"
          description: "P99 latency is {{ $value | humanizeDuration }} (threshold: 2 seconds)"

      # JVM memory
      - alert: JvmMemoryHigh
        expr: |
          jvm_memory_used_bytes{area="heap"} / jvm_memory_max_bytes{area="heap"} > 0.85
        for: 10m
        labels:
          severity: warning
        annotations:
          summary: "JVM heap usage is too high"
          description: "JVM heap usage is {{ $value | humanizePercentage }} (threshold: 85%)"

      # Frequent GC
      - alert: HighGcFrequency
        expr: |
          rate(jvm_gc_pause_seconds_count{action="end of minor GC"}[5m]) > 1
        for: 5m
        labels:
          severity: warning
        annotations:
          summary: "Minor GC is too frequent"
          description: "Minor GC frequency is {{ $value | humanize }}/s"

      # Database pool exhaustion
      - alert: DbConnectionPoolExhausted
        expr: |
          db_connection_active{datasource="primary"} / (db_connection_active{datasource="primary"} + db_connection_idle{datasource="primary"}) > 0.8
        for: 5m
        labels:
          severity: warning
        annotations:
          summary: "Database connection pool usage is too high"
          description: "Pool usage is {{ $value | humanizePercentage }} (threshold: 80%)"

      # Low cache hit rate
      - alert: LowCacheHitRate
        expr: cache_hit_rate_percent < 60
        for: 10m
        labels:
          severity: warning
        annotations:
          summary: "Cache hit rate is too low"
          description: "Cache hit rate is {{ $value | humanize }}% (threshold: 60%)"

      # Login failure rate
      - alert: HighLoginFailedRate
        expr: |
          rate(user_login_failed_total[5m]) / rate(user_login_success_total[5m]) > 0.5
        for: 5m
        labels:
          severity: warning
        annotations:
          summary: "Login failure rate is too high"
          description: "The login failure-to-success ratio is {{ $value | humanize }}"

  - name: iboot-infrastructure
    interval: 30s
    rules:
      # MySQL down
      - alert: MySqlDown
        expr: mysql_up == 0
        for: 1m
        labels:
          severity: critical
        annotations:
          summary: "MySQL is down"
          description: "MySQL {{ $labels.instance }} is unreachable"

      # MySQL slow queries
      - alert: MySqlSlowQueries
        expr: rate(mysql_global_status_slow_queries[5m]) > 0.1
        for: 5m
        labels:
          severity: warning
        annotations:
          summary: "Too many MySQL slow queries"
          description: "Slow query rate is {{ $value }}/s"

      # Redis down
      - alert: RedisDown
        expr: redis_up == 0
        for: 1m
        labels:
          severity: critical
        annotations:
          summary: "Redis is down"
          description: "Redis {{ $labels.instance }} is unreachable"

      # Redis memory usage
      - alert: RedisMemoryHigh
        expr: redis_memory_used_bytes / redis_memory_max_bytes > 0.9
        for: 5m
        labels:
          severity: warning
        annotations:
          summary: "Redis memory usage is too high"
          description: "Redis memory usage is {{ $value | humanizePercentage }}"

      # Disk space
      - alert: DiskSpaceLow
        expr: |
          (node_filesystem_avail_bytes / node_filesystem_size_bytes) < 0.1
        for: 10m
        labels:
          severity: warning
        annotations:
          summary: "Disk space is low"
          description: "Mount point {{ $labels.mountpoint }} has {{ $value | humanizePercentage }} available"

      # CPU usage
      - alert: CpuHigh
        expr: 100 - (avg by(instance) (rate(node_cpu_seconds_total{mode="idle"}[5m])) * 100) > 80
        for: 10m
        labels:
          severity: warning
        annotations:
          summary: "CPU usage is too high"
          description: "CPU usage is {{ $value | humanizePercentage }}"
```

### 11.15 Alertmanager Configuration

**alertmanager.yml:**

```yaml
global:
  resolve_timeout: 5m
  smtp_smarthost: 'smtp.example.com:587'
  smtp_from: 'alertmanager@example.com'
  smtp_auth_username: 'alertmanager@example.com'
  smtp_auth_password: 'your-password'

# Template files
templates:
  - '/etc/alertmanager/templates/*.tmpl'

# Alert routing
route:
  group_by: ['alertname', 'severity']
  group_wait: 30s
  group_interval: 5m
  repeat_interval: 4h
  receiver: 'default-receiver'

  routes:
    # Critical alerts - notify immediately
    - match:
        severity: critical
      receiver: 'critical-receiver'
      group_wait: 10s
      repeat_interval: 1h

    # Warning level - notify during working hours
    - match:
        severity: warning
      receiver: 'warning-receiver'
      continue: true

# Receiver configuration
receivers:
  - name: 'default-receiver'
    email_configs:
      - to: 'team@example.com'
        send_resolved: true

  - name: 'critical-receiver'
    email_configs:
      - to: 'oncall@example.com'
        send_resolved: true
        html: |
          <!DOCTYPE html>
          <html>
          <head><style>
            .critical { color: red; font-weight: bold; }
            .info { color: blue; }
          </style></head>
          <body>
            <h1 class="critical">🚨 Critical alert</h1>
            <p><strong>Alert:</strong> {{ .GroupLabels.alertname }}</p>
            <p><strong>Description:</strong> {{ .CommonAnnotations.description }}</p>
            <p><strong>Time:</strong> {{ .StartsAt.Format "2006-01-02 15:04:05" }}</p>
          </body>
          </html>

  - name: 'warning-receiver'
    email_configs:
      - to: 'team@example.com'
        send_resolved: true

# Inhibition rules
inhibit_rules:
  # If an application is down, silence its other alerts
  - source_match:
      severity: 'critical'
      alertname: 'ApplicationDown'
    target_match:
      severity: 'warning'
    equal: ['instance']
```

---

### 11.15 TLS Certificate Expiry Alerts

`alerts/tls-alerts.yml` is based on `blackbox_exporter`'s `probe_ssl_earliest_cert_expiry` metric:

| Alert | Condition | Severity |
|---|---|---|
| `TlsCertificateExpiringSoon` | Remaining validity < 30 days | warning |
| `TlsCertificateExpiringCritical` | Remaining validity < 7 days | critical |
| `TlsCertificateProbeFailed` | `probe_success == 0` | warning |

- Probe target: `https://iboot-system:8080/actuator/health` in Docker mode, through `host.docker.internal` on the host; the local CA is mounted at `/certs/rootCA.pem`.
- Service certificates are split per service, but certificates generated in the same batch share an expiry, so one target reflects the whole batch; if services are rotated independently later, probe targets must be added per certificate.
- Regression: `scripts/regress/tls-cert-monitor.sh`.

### 11.16 SPIRE / SVID Monitoring

The `svid-alerts` group in `alerts/tls-alerts.yml` covers the SPIRE control plane and SVID refresh:

| Alert | Condition | Severity |
|---|---|---|
| `SpireServerUnhealthy` | server target fails in `probe_success{job="spire-health"}` | critical |
| `SpireAgentUnhealthy` | agent target fails in the same job | critical |
| `SvidRefreshFailed` | `iboot_svid_refresh_last_exit_code != 0` | warning |
| `SvidRefreshStale` | last success older than 3 days | warning |
| `SvidCertificateExpiringSoon` | minimum remaining validity < 7 days | critical |

- The `spire-health` job probes `spire-server:8080/ready` and `spire-agent:8080/ready` with blackbox's `http_2xx` module; SPIRE containers join the `obs` network to allow probing.
- `svid-refresh-schedule.sh` writes `docker/certs/runtime/svid-refresh.prom`; node-exporter exposes it as `iboot_svid_refresh_*` and `iboot_svid_cert_min_remaining_seconds` through `--collector.textfile.directory=/certs`.
- All TLS/SVID/SPIRE alerts carry `team="security"` and Alertmanager routes them to `security-webhook`; local defaults reuse the portal webhook, and production replaces that URL.
- Regression: `scripts/regress/spire-svid-monitor.sh` (rule validation, health probes, metrics, fault injection and routing).

---

## Grafana Dashboards

### 11.16 Data Source Configuration

**Provisioning files:** `docker/scripts/grafana/provisioning/datasources/`

| File | Data source | uid | Purpose |
|------|--------|-----|------|
| `prometheus.yaml` | Prometheus | `PBFA97CFB590B2093` | Dashboard metric queries; the uid is explicit so references survive reprovisioning |
| `prometheus.yaml` | Thanos | auto-generated | Long-term storage queries, the default data source |
| `tempo.yaml` | Tempo | `tempo` | Trace queries; the service map points at Prometheus |
| `elasticsearch.yaml` | Elasticsearch | `iboot-elasticsearch` | Log panel queries on `iboot-logs-*` |

```yaml
# prometheus.yaml (excerpt)
- name: Prometheus
  uid: PBFA97CFB590B2093
  type: prometheus
  access: proxy
  url: https://prometheus:9090
  secureJsonData:
    tlsCACert: $__file{/certs/rootCA.pem}
  jsonData:
    tlsAuthWithCACert: true

# elasticsearch.yaml (excerpt)
- name: Elasticsearch
  uid: iboot-elasticsearch
  type: elasticsearch
  access: proxy
  url: https://elasticsearch:9200
  basicAuth: true
  basicAuthUser: elastic
  secureJsonData:
    basicAuthPassword: ${ELASTIC_PASSWORD}
    tlsCACert: $__file{/certs/rootCA.pem}
  jsonData:
    tlsAuthWithCACert: true
    index: iboot-logs-*
    timeField: "@timestamp"
    logMessageField: message
    logLevelField: level
```

### 11.16.1 Metric Scraping and Two Runtime Modes

`docker/scripts/prometheus/prometheus.yml` configures one job per each of the 10 backend modules, all targeting
`host.docker.internal:<port>` at `/actuator/prometheus`:

- When the backend runs as host processes (`scripts/dev-init.sh`), targets hit host ports directly;
- When the backend runs in containers (`docker compose`), compose publishes the same host ports, so targets still work;
- Both modes share one configuration, so targets do not end up half DOWN or a service scraped twice.

The prerequisite is `extra_hosts: host.docker.internal:host-gateway` on the Prometheus container (already
configured in compose; requires Docker 20.10+). A missing target shows as `up == 0` for that module rather
than silently empty data.

When adding a backend module, add a job in the same pattern to `prometheus.yml` and keep the job name
consistent with the `application` tag.

Verification:

```bash
curl -s --cacert docker/certs/ca/rootCA.pem https://localhost:9090/api/v1/targets \
  | jq -r '.data.activeTargets[] | select(.labels.job|startswith("iboot-")) | "\(.labels.job) \(.health)"'
```

### 11.17 Core Dashboards

Dashboard files are in `docker/scripts/grafana/provisioning/dashboards/`: `vendor/` holds community
dashboards and `custom/` holds iBoot dashboards. Grafana reloads every 30 seconds; dashboard changes must
be made in JSON files, and UI edits are overwritten.

**iBoot dashboards:**

| Dashboard | uid | Description |
|------|-----|------|
| iBoot Backend Services Overview | `iboot-backend-services` | All backend modules by `application` tag: liveness, requests, errors, latency, JVM, CPU, threads, logs and Druid pool |
| iBoot AI Metrics | `iboot-ai-metrics` | Chat requests, tokens, first-token latency, RAG/OCR, agent tool calls |
| iBoot Business Metrics | `iboot-business-metrics` | Logins, online users, cache hit rate, business processes, file uploads/downloads |
| iBoot Two-Level Cache Monitoring | `iboot-cache-metrics` | Cache hits/misses and hit rate |
| iBoot Druid Pool Monitoring | `iboot-druid-metrics` | Pool active/idle/waiting threads and usage |

**Retained community dashboards:** JVM (Micrometer), Spring Boot Observability (log panels use Elasticsearch),
Spring Boot Executors, MySQL, Redis, Elasticsearch and Node Exporter.

**Removed dashboards:**

- Spring Boot 3.x Statistics (`19004`): all panels reference nonexistent data source uids and overlap JVM (Micrometer)/Spring Boot Observability;
- Spring Boot Cache 3.x (`21303`): depends on `cache_gets_total`, which is never reported, so it has no usable data source.

**Key conventions of the backend overview:**

- The `service` variable queries `label_values(jvm_info, application)`, multi-select with select-all, showing all modules by default;
- Service filtering relies on the uniform `application` tag, so a new module satisfying the metric contract appears in the variable and panels automatically without editing dashboard JSON;
- Request rate, error rate, P95/P99, JVM and log panels are split by `application`;
- Panels such as "request rate per module" carry data links: clicking a module's curve opens JVM (Micrometer) details with that module's `application`;
- The Druid pool panel has data only for `iboot-system`; its title states the scope.

**Onboarding a new backend module:**

1. Add `micrometer-registry-prometheus` to the module `pom.xml`;
2. Declare `application: <module>` and `namespace: default` in `management.metrics.tags` in `application.yml`;
3. Add a same-named job to `docker/scripts/prometheus/prometheus.yml` targeting `host.docker.internal:<port>`;
4. Restart the module and confirm `/actuator/prometheus` returns 200 and `jvm_info` carries the `application` tag;
5. Open the overview dashboard; the new module should appear in the `service` variable automatically.

### 11.18 MySQL Monitoring Dashboard

| Panel | Query |
|------|------|
| QPS | `rate(mysql_global_status_queries_total[5m])` |
| Slow queries | `rate(mysql_global_status_slow_queries_total[5m])` |
| Connections | `mysql_global_status_threads_connected` |
| Lock waits | `rate(mysql_perf_schema_locks_time_seconds_total[5m])` |
| Buffer pool hit rate | `1 - (rate(mysql_global_status_innodb_buffer_pool_reads_total[5m]) / rate(mysql_global_status_innodb_buffer_pool_read_requests_total[5m]))` |

### 11.19 Redis Monitoring Dashboard

| Panel | Query |
|------|------|
| Hit rate | `redis_keyspace_hits_total / (redis_keyspace_hits_total + redis_keyspace_misses_total) * 100` |
| Memory usage | `redis_memory_used_bytes` |
| Connections | `redis_connected_clients` |
| Command rate | `rate(redis_commands_processed_total[5m])` |
| Key expiration rate | `rate(redis_expired_keys_total[5m])` |

---

## Long-Term Storage (Thanos)

### 11.20 Thanos Architecture

```
┌─────────────────────────────────────────────────────────────┐
│                     Thanos Query                            │
│                 (unified query entry)                       │
│                    Port: 19192                              │
└─────────────────────────┬───────────────────────────────────┘
                          │
        ┌─────────────────┴─────────────────┐
        │                                   │
  ┌─────▼─────┐                    ┌────────▼────────┐
  │Thanos Store│                    │Thanos Sidecar │
  │(historical)│                    │(upload real-time)│
  │ Port:19193 │                    │  Port:19191   │
  └─────┬─────┘                    └────┬─────┬─────┘
        │                               │     │
  ┌─────▼───────────────────────────────▼─┐   │
  │            Silo (S3)                 │   │
  │      object storage - long-term data │   │
  │         Bucket: thanos                │   │
  │         Port: 9000                    │   │
  └───────────────────────────────────────┘   │
                                              │
                                      ┌───────▼───────┐
                                      │  Prometheus   │
                                      │    TSDB       │
                                      │  Port: 9090   │
                                      └───────────────┘
```

### 11.21 Thanos Component Configuration

**bucket.yml (object storage configuration):**

```yaml
type: s3
config:
  bucket: thanos
  endpoint: silo:9000
  # Credentials come from the container environment variables AWS_ACCESS_KEY_ID / AWS_SECRET_ACCESS_KEY
  # Silo provides HTTPS only; insecure=true forces HTTP and causes "HTTP request to an HTTPS server"
  insecure: false
  signature_version2: false
```

**docker-compose.yml Thanos configuration:**

```yaml
services:
  # Thanos Sidecar - uploads data to object storage
  thanos-sidecar:
    image: thanosio/thanos:v0.42.5
    # Not published to the host; Grafana reaches thanos-query through the Compose obs network
    volumes:
      - ./scripts/thanos/bucket.yml:/etc/thanos/bucket.yml
      - prometheus_data:/prometheus
    command:
      - sidecar
      - '--tsdb.path=/prometheus'
      - '--prometheus.url=https://prometheus:9090'
      - '--prometheus.http-client-file=/etc/thanos/prometheus-http-client.yml'
      - '--objstore.config-file=/etc/thanos/bucket.yml'
      - '--grpc-address=0.0.0.0:19191'
      - '--http-address=0.0.0.0:19192'

  # Thanos Store - reads historical data from object storage
  thanos-store:
    image: thanosio/thanos:v0.42.5
    volumes:
      - ./scripts/thanos/bucket.yml:/etc/thanos/bucket.yml
    command:
      - store
      - '--objstore.config-file=/etc/thanos/bucket.yml'
      - '--data-dir=/var/thanos/store'
      - '--grpc-address=0.0.0.0:19191'
      - '--http-address=0.0.0.0:19192'
      - '--index-cache-size=500MB'
      - '--chunk-pool-size=2GB'

  # Thanos Query - unified query entry
  thanos-query:
    image: thanosio/thanos:v0.42.5
    command:
      - query
      - '--grpc-address=0.0.0.0:19191'
      - '--http-address=0.0.0.0:19192'
      - '--store=thanos-sidecar:19191'
      - '--store=thanos-store:19191'

  # Thanos Compact - compaction and downsampling
  thanos-compact:
    image: thanosio/thanos:v0.42.5
    volumes:
      - ./scripts/thanos/bucket.yml:/etc/thanos/bucket.yml
    command:
      - compact
      - '--objstore.config-file=/etc/thanos/bucket.yml'
      - '--data-dir=/var/thanos/compact'
      - '--wait'
      - '--retention.resolution-raw=30d'
      - '--retention.resolution-5m=90d'
      - '--retention.resolution-1h=1y'
```

### 11.22 Data Retention Strategy

| Resolution | Retention | Description |
|--------|----------|------|
| Raw | 30 days | Raw metrics at a 15s sample interval |
| 5-minute aggregates | 90 days | Aggregated every 5 minutes, about 20× less storage |
| 1-hour aggregates | 1 year | Aggregated hourly, about 240× less storage |

**Compact performs downsampling automatically:**

```bash
# Raw blocks (15s sampling) -> deleted after 30 days
--retention.resolution-raw=30d

# 5-minute resolution blocks -> deleted after 90 days
--retention.resolution-5m=90d

# 1-hour resolution blocks -> deleted after 1 year
--retention.resolution-1h=1y
```

---

## Metric Details

### 11.23 Metric Types

| Type | Description | Use case | Example |
|------|------|----------|------|
| Counter | Monotonic counter, resets on restart | Request count, error count | `user_login_success_total` |
| Gauge | Instantaneous value that can go up or down | Memory usage, online users | `user_online_count` |
| Histogram | Histogram supporting quantile calculation | Request latency, response size | `http_server_requests_seconds` |
| Summary | Server-computed quantiles | Scenarios needing high quantile precision | - |
| Timer | Micrometer wrapper over Histogram | Method duration | `@Timed` annotation |

### 11.24 Core Business Metrics

| Metric name | Type | Description | Tags |
|----------|------|------|------|
| `user_login_success_total` | Counter | Successful user logins | application, namespace |
| `user_login_failed_total` | Counter | Failed user logins | application, namespace |
| `user_online_count` | Gauge | Current online users | application, namespace |
| `business_process_duration_seconds` | Histogram | Business process duration | application, process_type, result |
| `business_process_success_total` | Counter | Successful business processes | application |
| `business_process_failed_total` | Counter | Failed business processes | application |
| `cache_hit_rate_percent` | Gauge | Cache hit rate (%) | application |
| `cache_hits_total` | Counter | Cache hits | application, namespace |
| `cache_misses_total` | Counter | Cache misses | application, namespace |
| `file_upload_count_total` | Counter | File uploads | application |
| `file_download_count_total` | Counter | File downloads | application |
| `file_upload_size_bytes` | DistributionSummary | File upload size distribution | application |
| **`push_connection_active`** | **Gauge** | **Current active SSE push connections** | **application** |
| **`push_event_sent_total`** | **Counter** | **Successful push event sends** | **application** |
| **`push_event_failed_total`** | **Counter** | **Failed push event sends** | **application** |

**SSE push metric notes:**

- `push_connection_active`: real-time count of users with an SSE connection, useful for load assessment
- `push_event_sent_total`: cumulative successful pushes, useful for calculating push rate
- `push_event_failed_total`: cumulative failed pushes; combined with successes, gives the push success rate

**Push success rate:**
```promql
# Push success rate (5-minute sliding window)
rate(push_event_sent_total[5m]) / (rate(push_event_sent_total[5m]) + rate(push_event_failed_total[5m])) * 100
```

**Grafana panel example:**
```json
{
  "panels": [
    {
      "title": "SSE push connections",
      "type": "stat",
      "targets": [
        {
          "expr": "push_connection_active",
          "legendFormat": "Active connections"
        }
      ],
      "fieldConfig": {
        "defaults": {
          "color": {"mode": "palette-classic"},
          "thresholds": {
            "mode": "absolute",
            "steps": [
              {"color": "green", "value": null},
              {"color": "yellow", "value": 100},
              {"color": "red", "value": 500}
            ]
          }
        }
      }
    },
    {
      "title": "Push success rate",
      "type": "gauge",
      "targets": [
        {
          "expr": "rate(push_event_sent_total[5m]) / (rate(push_event_sent_total[5m]) + rate(push_event_failed_total[5m])) * 100",
          "legendFormat": "Success rate %"
        }
      ],
      "fieldConfig": {
        "defaults": {
          "unit": "percent",
          "min": 0,
          "max": 100,
          "thresholds": {
            "mode": "absolute",
            "steps": [
              {"color": "red", "value": null},
              {"color": "yellow", "value": 90},
              {"color": "green", "value": 95}
            ]
          }
        }
      }
    },
    {
      "title": "Push event rate",
      "type": "timeseries",
      "targets": [
        {
          "expr": "rate(push_event_sent_total[1m])",
          "legendFormat": "Success/s"
        },
        {
          "expr": "rate(push_event_failed_total[1m])",
          "legendFormat": "Failure/s"
        }
      ]
    }
  ]
}
```

**Backend metric registration code:**
```java
@Component
public class BusinessMetricsService {

    private AtomicInteger pushConnectionCount;
    private Counter pushEventSentCounter;
    private Counter pushEventFailedCounter;

    @PostConstruct
    public void init() {
        // Push connection count (Gauge)
        pushConnectionCount = new AtomicInteger(0);
        Gauge.builder("push_connection_active", pushConnectionCount, AtomicInteger::get)
                .description("Current active SSE push connections")
                .tag("application", "iboot-system")
                .register(meterRegistry);

        // Successful pushes (Counter)
        pushEventSentCounter = Counter.builder("push_event_sent_total")
                .description("Successful push event sends")
                .tag("application", "iboot-system")
                .register(meterRegistry);

        // Failed pushes (Counter)
        pushEventFailedCounter = Counter.builder("push_event_failed_total")
                .description("Failed push event sends")
                .tag("application", "iboot-system")
                .register(meterRegistry);
    }

    public void updatePushConnectionCount(int count) {
        pushConnectionCount.set(count);
    }

    public void recordPushEventSent() {
        pushEventSentCounter.increment();
    }

    public void recordPushEventFailed() {
        pushEventFailedCounter.increment();
    }
}
```

### 11.25 System Metrics

**JVM metrics:**

| Metric name | Description |
|----------|------|
| `jvm_memory_used_bytes` | JVM memory usage by area |
| `jvm_memory_max_bytes` | Maximum available JVM memory |
| `jvm_gc_pause_seconds` | GC pause time |
| `jvm_threads_live_threads` | Live thread count |
| `jvm_threads_daemon_threads` | Daemon thread count |

**HTTP metrics:**

| Metric name | Description |
|----------|------|
| `http_server_requests_seconds` | HTTP request latency and count |
| `http_server_requests_seconds_count` | Total requests |
| `http_server_requests_seconds_sum` | Total request duration |
| `http_server_requests_seconds_bucket` | Latency histogram buckets |

**Database connection pool metrics:**

| Metric name | Description |
|----------|------|
| `db.connection.active` | Active connections |
| `db.connection.idle` | Idle connections |
| `db.connection.wait` | Threads waiting for a connection |

---

## Operations Guide

### 11.26 Quick Start

```bash
# Start all monitoring components
cd docker
docker-compose up -d prometheus grafana alertmanager kafka kafka-init elasticsearch logstash kibana

# Start exporters
docker-compose up -d mysql-exporter redis-exporter node-exporter elasticsearch-exporter

# Start Thanos components
docker-compose up -d thanos-sidecar thanos-store thanos-query thanos-compact

# Check component status
docker-compose ps

# View component logs
docker-compose logs -f prometheus
docker-compose logs -f grafana
```

### 11.27 Access Addresses

| Component | Address | Default account |
|------|------|----------|
| Grafana | https://localhost:3000 | Anonymous read-only; admin `admin` / `GRAFANA_ADMIN_PASSWORD` from `.env` |
| Prometheus | https://localhost:9090 | - |
| Thanos Query | https://localhost:19192 | Loopback publishing only |
| Alertmanager | https://localhost:9093 | - |
| Kibana | https://localhost:5601 | UI uses an Elasticsearch user, usually `elastic` / `ELASTIC_PASSWORD` from `.env`; `kibana_system` is for server-side connections only |
| Elasticsearch | https://localhost:9200 | elastic / `ELASTIC_PASSWORD` from `.env` |
| Kafka (host listener) | localhost:29092 (SSL) | truststore `docker/certs/truststore.p12` |
| Silo Console | https://localhost:9001 | `SILO_ROOT_USER` / `SILO_ROOT_PASSWORD` from `.env` |

> Grafana is served over HTTPS, so `docker/scripts/grafana/grafana.ini` must set both
> `cookie_samesite = none` and `cookie_secure = true`. Without `Secure`, browsers discard the session
> cookie and login appears as `Unauthorized`.

### 11.28 Prometheus Query Examples

**QPS over the last 5 minutes:**
```promql
sum(rate(http_server_requests_seconds_count{application="iboot-system"}[5m]))
```

**P99 latency:**
```promql
histogram_quantile(0.99, sum(rate(http_server_requests_seconds_bucket[5m])) by (le))
```

**Login success rate:**
```promql
rate(user_login_success_total[5m]) / (rate(user_login_success_total[5m]) + rate(user_login_failed_total[5m])) * 100
```

**JVM memory usage:**
```promql
jvm_memory_used_bytes{area="heap"} / jvm_memory_max_bytes{area="heap"} * 100
```

### 11.29 Alert Testing

**Manually trigger a test alert (Prometheus rules):**
```bash
# Insert a test alert through the API
curl -X POST --cacert docker/certs/ca/rootCA.pem https://localhost:9090/api/v1/alerts \
  -H "Content-Type: application/json" \
  -d '[{
    "labels": {
      "alertname": "TestAlert",
      "severity": "warning"
    },
    "annotations": {
      "summary": "Test alert",
      "description": "This is a test alert"
    },
    "startsAt": "'"$(date -Iseconds)"'",
    "endsAt": "'"$(date -d '+10 minutes' -Iseconds)"'"
  }]'
```

### 11.30 Log Queries (Kibana)

**ERROR logs from the last hour:**
```
level: ERROR AND @timestamp > now-1h
```

**Logs for a specific user:**
```
user_id: 1001 AND @timestamp > now-24h
```

**Error logs for a specific endpoint:**
```
uri: "/api/user/*" AND level: ERROR
```

### 11.31 Troubleshooting Flow

```
1. Receive the alert notification
   │
   ▼
2. Open the Grafana dashboard and confirm the alert metric trend
   │
   ▼
3. Locate the problem by alert type:
   ├─ Application down → check application logs and JVM state
   ├─ High HTTP error rate → inspect error logs and stack traces
   ├─ High latency → analyze slow queries and GC logs
   └─ Resource shortage → check CPU, memory and disk usage
   │
   ▼
4. Search related logs in Kibana
   │
   ▼
5. Analyze the root cause from logs and metrics
   │
   ▼
6. Take action to fix the problem
   │
   ▼
7. Verify the fix and close the alert
```

### 11.32 Performance Tuning Recommendations

**Prometheus tuning:**

| Item | Recommended | Description |
|--------|--------|------|
| Scrape interval | 15s | Balance data precision and storage cost |
| Data retention | 24h local + Thanos long-term | Reduce local storage pressure |
| Scrape timeout | 10s | Prevent slow targets from affecting collection |
| Maximum samples | 100000 | Prevent memory exhaustion |

**Elasticsearch tuning:**

| Item | Recommended | Description |
|--------|--------|------|
| JVM heap | 512MB-1GB | For moderate log volume |
| Shards | 1-3 per index | Adjust by data volume |
| Replicas | 0-1 | 0 for single-node |
| Index retention | 30 days | Delete old indices regularly |

**Grafana tuning:**

| Item | Recommended | Description |
|--------|--------|------|
| Query timeout | 60s | Prevent long queries from blocking |
| Maximum data points | 1000 | Limit chart rendering data |
| Refresh interval | 30s | Balance real-time behavior and load |

---

## SLO Baseline

### 11.23 SLI and SLO Definitions

SLOs cover only the current critical entries `iboot-gateway` and `iboot-system`, over a rolling 28-day
window.

| Capability | SLI | Target |
|---|---|---|
| Availability | Non-5xx requests / total requests | 99.9% |
| Latency | Requests ≤ 1s / total requests | 99% (equivalent to p99 ≤ 1s) |

Measurement constraints:

- 4xx counts as a good request: it is a client error, not a server availability failure.
- Exclude self-monitoring scrapes with `uri=~".*actuator.*"` so that a Prometheus scrape every 15s does not dilute the business signal.
- Metrics come from `http_server_requests_seconds_count` and `http_server_requests_seconds_bucket`; the gateway enables the HTTP latency histogram, and both services set `management.metrics.distribution.slo.http.server.requests=1s` so the `le="1.0"` bucket exists; queries use `le=~"1([.]0)?"` to accept both `1` and `1.0`.
- Runtime labels: `application`, `method`, `uri`, `status`, `outcome`, `error`, `exception` and others; gateway business requests often have `uri` `UNKNOWN`, so SLO aggregates only by `application` and does not depend on `uri` to distinguish routes; actuator scrapes still appear as `/actuator/**` in `uri` and are excluded.
- `iboot-system`'s `MonitorFilter` once registered a same-named `http.server.requests` Timer manually, whose tag set differed from standard WebMvc observation, causing standard metric registration to fail; the manual Timer has been removed, leaving only standard metrics and the `api.requests.total` business counter.

```promql
# Availability (window W)
1 - sum by (application) (rate(http_server_requests_seconds_count{application=~"iboot-(gateway|system)", uri!~".*actuator.*", status=~"5.."}[W]))
  / sum by (application) (rate(http_server_requests_seconds_count{application=~"iboot-(gateway|system)", uri!~".*actuator.*"}[W]))

# Latency attainment (window W)
sum by (application) (rate(http_server_requests_seconds_bucket{application=~"iboot-(gateway|system)", uri!~".*actuator.*", le=~"1([.]0)?"}[W]))
  / sum by (application) (rate(http_server_requests_seconds_count{application=~"iboot-(gateway|system)", uri!~".*actuator.*"}[W]))
```

Error budget:

- Allowed bad ratio = `1 - SLO` (0.1% availability, 1% latency).
- Remaining budget ratio = `1 - actual bad ratio / allowed bad ratio`, which may be negative.
- Burn rate = `actual bad ratio / allowed bad ratio`; 1× means spending at the budgeted rate.

### 11.24 Recording Rules and Data Tiering

`docker/scripts/prometheus/rules/slo.yml` records 13 short-window rules:

| Rule | Window |
|---|---|
| `slo:availability:ratio1h` / `ratio6h` / `ratio1d` | 1h / 6h / 1d |
| `slo:availability:ratio5m` / `ratio30m` | 5m / 30m (burn-rate short-window confirmation) |
| `slo:latency:ratio1h` / `ratio6h` / `ratio1d` | 1h / 6h / 1d |
| `slo:latency:ratio5m` / `ratio30m` | 5m / 30m (burn-rate short-window confirmation) |
| `slo:requests:count1h` / `count6h` / `count1d` | 1h / 6h / 1d (low-traffic guard) |

Both Prometheus configurations load `rules/*.yml` in `rule_files`. Rules produce empty values or NaN
without traffic and do not fake 100%.

Data tiering:

- Prometheus keeps only 24h locally for short-window recording and alert evaluation.
- The 28-day window is queried by Grafana from Thanos raw series (`thanos-compact` retains raw data for 30 days).
- Prometheus local retention is not enlarged for the 28-day window.

### 11.25 Low Traffic and Incomplete Windows

Low-traffic threshold: 10,000 requests / 28 days. At the 99.9% target this corresponds to about 10
allowed errors; below that volume, a single 5xx moves availability by more than 0.1%, making SLO and burn
rate statistically meaningless. The dashboard shows "low traffic, SLO conclusion for reference only".

Coverage-days estimate:

```promql
max by (application) (count_over_time(http_server_requests_seconds_count{application=~"iboot-(gateway|system)", uri!~".*actuator.*"}[28d])) * 15 / 86400
```

This converts sample count to days at a 15s scrape interval; below 28 it shows "window not full". The value
is approximate: scrape-interval changes and series gaps introduce error.

### 11.26 Dashboard and Regression

- Dashboard: Grafana `iBoot SLO Overview` (uid `iboot-slo`), provisioned declaratively by the `iBoot Custom` provider; the data source variable offers Thanos only, avoiding treating Prometheus's local 24h data as a 28-day window.
- Measurement notes: a Markdown panel at the bottom lists metric names, exclusions, targets, thresholds and a link to this document.
- Regression: `scripts/regress/slo.sh` checks rule files, dashboard JSON, and the `slo:availability:ratio1h` and `slo:latency:ratio1h` series for both services; when `GRAFANA_ADMIN_PASSWORD` is provided it also queries the Grafana API.
- Rule unit tests: `promtool test rules docker/scripts/prometheus/tests/slo_test.yml`.

Limitations:

- The 28-day window depends on Thanos's 30-day raw retention; a new environment under 28 days shows only the actual window.
- The current measurement includes long-lived SSE and similar requests, which raise p99; the 1s latency threshold is therefore only an initial value, and after 28 days the real distribution decides whether to exclude streaming routes or adjust the threshold.
- The 1s latency threshold is an initial calibration value; after 28 days a separate change will evaluate it against the real p99 distribution.
- Only gateway and system are covered; other services can be added with the same measurement.

Rollback: remove `rules/slo.yml` and `rules/*.yml` from both configurations and hot-reload Prometheus; remove
the dashboard JSON. No data migration.

### 11.27 Burn-Rate Alerts and Runbook

Above the SLO baseline, three multi-window burn-rate tiers consume the `slo:*` recording series directly; no new data source is added.

| Tier | Long window | Short window | Threshold | severity | Action |
|---|---|---|---|---|---|
| Fast | 1h | 5m | 14.4x | critical | Act immediately |
| Medium | 6h | 30m | 6x | warning | Act this shift |
| Slow | 1d | 6h | 1x | warning | Schedule work |

- Availability budget 0.1%, latency budget 1%; both the long and short windows must exceed the threshold.
- The long window must contain at least 1000 requests; below that volume no alert fires, avoiding low-traffic noise.
- `team="sre"` routes to the existing webhook; critical inhibits warning for the same application and SLI; resolved notifications are sent on recovery.
- Local retention is 24h, so the longest window is 1d; 3d requires larger retention or Thanos Ruler and is not enabled yet.
- Full criteria, diagnosis and recovery steps are in [31 SLO Burn-Rate Alerts and Runbook](./31-slo-burn-rate-alerts-runbook.md).

Rollback: remove `alerts/slo-alerts.yml`, the new rules in `rules/slo.yml`, and the SRE route/inhibition in Alertmanager, then hot-reload.

---

## Appendix

### A. Related Configuration Files

| File path | Purpose |
|----------|------|
| `iboot-system/src/main/resources/application.yml` | Spring Boot application configuration |
| `iboot-kernel/src/main/resources/logback-spring.xml` | Logback configuration (gateway and operations console keep equivalent copies) |
| `docker/docker-compose.yml` | Docker component orchestration |
| `docker/scripts/prometheus/prometheus.yml` | Prometheus scrape configuration |
| `docker/scripts/prometheus/alerts/iboot-alerts.yml` | Prometheus alert rules |
| `docker/scripts/prometheus/alerts/slo-alerts.yml` | SLO burn-rate alert rules |
| `docker/scripts/prometheus/rules/slo.yml` | SLO short-window recording rules |
| `docker/scripts/prometheus/tests/slo_test.yml` | SLO recording-rule unit tests |
| `docker/scripts/prometheus/tests/slo_alerts_test.yml` | Burn-rate alert unit tests |
| `docker/scripts/grafana/provisioning/` | Grafana data sources and dashboards |
| `docker/scripts/grafana/provisioning/dashboards/custom/iboot-slo-dashboard.json` | SLO overview dashboard |
| `docker/scripts/elk/logstash.conf` | Logstash log processing |
| `docker/scripts/thanos/bucket.yml` | Thanos object storage configuration |

### B. Metric Naming Conventions

Follow Micrometer naming:

```
<domain>_<operation>_<unit>_<statistic>

Examples:
- user_login_success_total      # Counter
- business_process_duration_seconds  # Timer/Histogram
- cache_hit_rate_percent        # Gauge
- file_upload_size_bytes        # DistributionSummary
```

### C. Log Level Conventions

| Level | Use case |
|------|----------|
| ERROR | System error requiring human intervention |
| WARN | Abnormal condition, but the system can continue |
| INFO | Important business process milestones |
| DEBUG | Development debugging information |
| TRACE | Detailed tracing (disabled in production) |
