# 32 Log Sanitization and Credential Rotation

> Language: [English](./32-log-sanitization-and-credential-rotation.md) · [中文](<../zh/32-日志敏感字段清理与凭据轮换.md>)

> Applies when structured logs wrote the logback logger context into Kafka/Elasticsearch, exposing the Kafka log
> account credential in centralized logs. After the fix, new logs emit only allowlisted fields; this Runbook handles
> historical data, old buffers and credential rotation.

## 1. Scope

The leaked fields came from `springProperty scope="context"` in all three `logback-spring.xml`:

- `APP_NAME`, `LOG_HOME`
- `KAFKA_LOGGING_ENABLED`, `KAFKA_BOOTSTRAP_SERVERS`, `KAFKA_SECURITY_PROTOCOL`
- `KAFKA_TRUSTSTORE_LOCATION`, `KAFKA_TRUSTSTORE_PASSWORD`, `KAFKA_TRUSTSTORE_TYPE`
- `KAFKA_SASL_MECHANISM`, `KAFKA_SASL_USERNAME`, `KAFKA_SASL_PASSWORD`

The credential that must be rotated is the log producer's `KAFKA_SASL_PASSWORD` for `iboot_log`; the other fields are
removed from historical documents as well.

## 2. Pre-Cleanup Check

```bash
set -a; . ./.env; set +a
curl -s --cacert docker/certs/ca/rootCA.pem -u "elastic:${ELASTIC_PASSWORD}" \
  --get --data-urlencode 'q=KAFKA_SASL_PASSWORD:*' --data 'size=0' \
  'https://localhost:9200/iboot-logs-*/_search'
```

Confirm the match count; the script's dry-run reports the same measurement.

## 3. Historical Field Cleanup

```bash
bash scripts/log-sanitize.sh
bash scripts/log-sanitize.sh --apply
```

`--apply` removes only registered fields and does not delete log documents; `message`, `traceId` and `app` are
preserved. Re-running should return 0 matches. Use `--index` to batch large indices.

## 4. Rotate the Kafka Log Credential

1. Generate a new password and update `KAFKA_LOG_PASSWORD` in the root `.env`.
2. Recreate the Kafka container so the broker JAAS user table loads the new password:
```bash
docker compose -f docker/docker-compose.yml up -d --force-recreate kafka
```
3. Restart the backend so log producers use the new password:
```bash
IBOOT_OPS_ENABLED=false bash scripts/dev-init.sh --skip-init
```
4. Verify the old password fails and the new one continues writing to `iboot-logs`; business logs must keep flowing.

## 5. Kafka Old Buffer

`iboot-logs` retains messages for 24 hours by default; old messages become unreadable after expiry, which is the
default handling.

To converge immediately: stop log producers and the Logstash consumer, then use `kafka-topics.sh --delete --topic iboot-logs`
with the SASL_SSL parameters from `docs/zh/11`, recreate the topic and restore the consumer. This loses buffered logs
and must be executed only when that loss is acceptable.

## 6. Verification

```bash
bash scripts/regress/log-hygiene.sh
bash scripts/regress/trace-log.sh
```

- `log-hygiene.sh` must confirm new logs contain no registered context fields and `traceId` remains queryable.
- `trace-log.sh` must confirm Tempo and Elasticsearch still round-trip on the same traceId.
- With `IBOOT_TRACING_ENABLED=false`, both scripts run only the static checks; the runtime verification requires tracing enabled (the default).

## 7. Rollback and Caveats

- Rolling back the configuration reintroduces context leakage; use it only to reproduce the issue and restore the fix immediately.
- Removed historical fields are not recoverable; the fields themselves are sensitive.
- Old Kafka messages may still contain the old password after rotation; wait for retention or clean the topic as described in section 5.
- Production uses the same flow, but credential source, Kafka reload method and index size must follow the actual environment.
