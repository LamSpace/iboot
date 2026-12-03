# 31 SLO Burn-Rate Alerts and Runbook

> Language: [English](./31-slo-burn-rate-alerts-runbook.md) · [中文](<../zh/31-SLO 燃烧率告警与 Runbook.md>)

> Applies to the availability and latency SLOs of `iboot-gateway` and `iboot-system`. Alert rules live in
> [slo-alerts.yml](../../docker/scripts/prometheus/alerts/slo-alerts.yml); definitions and dashboards live in
> [11 Observability](./11-observability.md#slo-baseline).

## 1. Alert Summary

| Alert | SLI | Tier | Long window | Short window | Threshold | severity | Action |
|---|---|---|---|---|---|---|---|
| `SloAvailabilityFastBurn` | Availability | Fast | 1h | 5m | 14.4x | critical | Act immediately |
| `SloAvailabilityMediumBurn` | Availability | Medium | 6h | 30m | 6x | warning | Act this shift |
| `SloAvailabilitySlowBurn` | Availability | Slow | 1d | 6h | 1x | warning | Schedule work |
| `SloLatencyFastBurn` | Latency | Fast | 1h | 5m | 14.4x | critical | Act immediately |
| `SloLatencyMediumBurn` | Latency | Medium | 6h | 30m | 6x | warning | Act this shift |
| `SloLatencySlowBurn` | Latency | Slow | 1d | 6h | 1x | warning | Schedule work |

## 2. Definition and Calculation

### 2.1 Error Budget and Burn Rate

- Availability SLO 99.9%, allowed bad ratio `0.001`; latency SLO 99%, allowed bad ratio `0.01`.
- Burn rate = actual bad ratio / allowed bad ratio; `14.4x` exhausts the 28-day budget in about 2 days, `6x` in about 4.7 days, and `1x` is the sustainable rate.
- Every alert checks both the long and the short window, and fires only when both exceed the threshold.

```promql
rate(bad requests[window]) / rate(total requests[window]) / allowed bad ratio
```

### 2.2 Dual Window and Low-Traffic Guard

- The long window smooths noise and the short window confirms the error is happening now; a single-window spike never fires an alert alone.
- The long window must contain at least `1000` business requests; below that volume a single 5xx inflates the burn rate beyond statistical meaning, so the alert is suppressed.
- With no traffic the recording series are empty or NaN, and no alert fires.

### 2.3 Why the Longest Window Is 1d

Local Prometheus retains only `24h`, so a `3d` window can only extrapolate from the last 24h of samples and is not a real window. The slow tier therefore uses `1d + 6h`; once Prometheus retention reaches `3d` or a rule runtime that can evaluate 3d is introduced, a separate change adds 3d instead of expanding local retention.

## 3. Common Response Loop

1. In Alertmanager, confirm the `severity`, `team="sre"`, `application` and `slo` labels.
2. Open the Grafana `iBoot SLO Overview` dashboard, confirm attainment, remaining budget and burn-rate trend, and rule out load tests and low traffic.
3. Open the alert's `trace_url` to query traces filtered by `application`, select a trace, jump to the logs of the same request, and use `traceId` to return to the trace.
4. Locate by application and SLI: first the 5xx status distribution or slow-request distribution, then logs, traces and recent deployments.
5. Apply the smallest mitigation: roll back, restart the unhealthy instance, rate-limit or circuit-break, scale out, or degrade.
6. Confirm the burn rate has fallen below the threshold, the alert is inactive, and one short window passes without recurrence.
7. Record the timeline, root cause, budget consumption and follow-up improvements.

## 4. Alert Response

### SloAvailabilityFastBurn

- Meaning: availability burn rate over both 1h and 5m exceeds 14.4x and the error budget is being consumed quickly.
- Confirm first: the long window has at least 1000 requests; the 5xx are real business requests, not load tests, health checks or low-traffic jitter.
- Locate: for gateway, start with downstream routes and instances; for system, start with ERROR logs, database connections and recent deployments; distinguish 502/503/504 from 500 responses.
- Mitigate: roll back the recent deployment, restart the unhealthy instance, rate-limit or circuit-break the failing downstream, and scale out if needed.
- Recover: 5xx falls back within budget, the alert becomes inactive, and 30 minutes pass without recurrence.

### SloAvailabilityMediumBurn

- Meaning: availability burn rate over both 6h and 30m exceeds 6x and the budget will be exhausted within days.
- Confirm first: whether errors concentrate on one route, instance or time range; rule out incidental low-traffic windows.
- Locate: compare gateway routes with downstream service logs; check connection pools, dependency timeouts and retry amplification.
- Mitigate: fix the persistent error source, tune timeouts/retries/circuit breaking, and scale out or remove unhealthy instances if needed.
- Recover: both 6h and 30m burn rates fall below 6x, the alert closes, and the budget consumption is recorded.

### SloAvailabilitySlowBurn

- Meaning: availability burn rate over both 1d and 6h exceeds 1x and the budget is being consumed faster than sustainable.
- Confirm first: whether a long-term small error ratio, rather than a single spike, is accumulating; check the daily error distribution.
- Locate: aggregate long-term 5xx by route, status code and instance to find the steadily reproducing error path.
- Mitigate: schedule a fix for the long-term error source; add retries or degradation without affecting the main flow.
- Recover: both 1d and 6h burn rates fall below 1x, the alert closes, and the item enters the improvement plan.

### SloLatencyFastBurn

- Meaning: latency burn rate over both 1h and 5m exceeds 14.4x and the slow-request budget is being consumed quickly.
- Confirm first: the request volume reaches 1000; the slow requests are real business requests, not SSE long connections or load tests.
- Locate: check database slow queries, GC, thread-pool or virtual-thread blocking, downstream timeouts and gateway queueing.
- Mitigate: roll back the recent deployment, scale out, rate-limit, and add timeouts or degradation for slow dependencies.
- Recover: the slow-request ratio falls back within budget, the alert becomes inactive, and 30 minutes pass without recurrence.

### SloLatencyMediumBurn

- Meaning: latency burn rate over both 6h and 30m exceeds 6x and the slow-request budget is being consumed steadily.
- Confirm first: whether latency concentrates on one endpoint, instance or dependency; distinguish sustained slowness from occasional tail latency.
- Locate: watch p99 and the `le="1.0"` bucket, and use traces to find the slow span.
- Mitigate: optimize slow queries, tune connection pools and timeouts, and scale out or remove unhealthy instances.
- Recover: both 6h and 30m burn rates fall below 6x, the alert closes, and the improvement item is recorded.

### SloLatencySlowBurn

- Meaning: latency burn rate over both 1d and 6h exceeds 1x and the slow-request budget is being consumed faster than sustainable.
- Confirm first: whether long-term tail latency is accumulating; check the distribution of requests near the 1s threshold.
- Locate: aggregate slow requests by endpoint and dependency to find paths that consistently exceed 1s.
- Mitigate: schedule optimization of the slow paths; evaluate whether to adjust the 1s threshold or exclude streaming routes.
- Recover: both 1d and 6h burn rates fall below 1x, the alert closes, and the item enters the improvement plan.

## 5. Local Simulation and Acceptance

### 5.1 Generate Traffic

```bash
source scripts/regress/lib.sh
reg_login
for i in $(seq 1 1500); do reg_status /api/user/list >/dev/null; done
```

### 5.2 Create an Error Spike

```bash
# Host development: stop system via its pid file (Docker full mode: docker stop iboot-system)
kill "$(cat logs/iboot-system.pid)"
for i in $(seq 1 1500); do reg_status /api/user/list >/dev/null; done
```

### 5.3 Confirm Recovery

```bash
# Host development: restart missing services (Docker full mode: docker start iboot-system)
bash scripts/dev-init.sh --skip-init
for i in $(seq 1 300); do reg_status /api/user/list >/dev/null; done
```

Inspect alert state:

```bash
curl -s --cacert docker/certs/ca/rootCA.pem https://localhost:9090/api/v1/alerts | jq '.data.alerts[] | select(.labels.team=="sre")'
curl -s --cacert docker/certs/ca/rootCA.pem https://localhost:9093/api/v2/alerts | jq '.[] | select(.labels.team=="sre")'
```

## 6. Threshold Changes and Rollback

- Thresholds and windows are initial calibration values; before changing them, confirm the real 28-day traffic and error distribution, raise a separate change, and update this Runbook.
- Rollback: remove `alerts/slo-alerts.yml`, the 7 new rules in `rules/slo.yml`, and the SRE route/inhibition in Alertmanager, then hot-reload Prometheus and Alertmanager; existing alerts and the SLO dashboard are unaffected.

## 7. Related Files

- Alert rules: `docker/scripts/prometheus/alerts/slo-alerts.yml`
- Recording rules: `docker/scripts/prometheus/rules/slo.yml`
- Rule tests: `docker/scripts/prometheus/tests/slo_alerts_test.yml`
- Regression script: `scripts/regress/slo.sh`
- Definitions and dashboard: [11 Observability](./11-observability.md#slo-baseline)
