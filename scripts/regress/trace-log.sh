#!/usr/bin/env bash
# Trace-Log 关联回归：数据源链接、Trace-Log 看板、告警 trace_url 与真实请求的 traceId 往返。
#
# 前置：observability profile 与日志链路（Kafka/Logstash/ES）已启动，后端已开启 Kafka 日志。
# 环境变量：
#   REG_BASE / REG_AUTH_BASE  默认直连网关 8088 与认证 8083
#   REG_CACERT                本地 CA，默认 docker/certs/ca/rootCA.pem
#   TRACE_TEMPO_URL           Tempo 地址，默认 https://localhost:3200
#   TRACE_ES_URL              Elasticsearch 地址，默认 https://localhost:9200
#   ES_GRAFANA_PASSWORD       ES 只读账号口令；缺省时从根目录 .env 读取
#   TRACE_WAIT_SECONDS        等待日志/Trace 落库的秒数，默认 60
#   IBOOT_TRACING_ENABLED     为 false 时只跑静态检查，跳过运行时往返（CI 默认）

set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
# 本脚本直连网关与认证服务，避免依赖门户开发服务器；显式在 lib.sh 之前设置，
# 防止 lib.sh 的默认值覆盖。
REG_BASE="${REG_BASE:-https://localhost:8088}"
REG_AUTH_BASE="${REG_AUTH_BASE:-https://localhost:8083}"
# shellcheck source=lib.sh
. "$HERE/lib.sh"

CA="${REG_CACERT:-$ROOT/docker/certs/ca/rootCA.pem}"
TEMPO="${TRACE_TEMPO_URL:-https://localhost:3200}"
ES="${TRACE_ES_URL:-https://localhost:9200}"
WAIT_SECONDS="${TRACE_WAIT_SECONDS:-60}"

TEMPO_YAML="$ROOT/docker/scripts/grafana/provisioning/datasources/tempo.yaml"
ES_YAML="$ROOT/docker/scripts/grafana/provisioning/datasources/elasticsearch.yaml"
DASH_FILE="$ROOT/docker/scripts/grafana/provisioning/dashboards/custom/iboot-trace-log-dashboard.json"
ALERT_FILE="$ROOT/docker/scripts/prometheus/alerts/slo-alerts.yml"

if [ -f "$ROOT/.env" ]; then
    set -a
    # shellcheck disable=SC1091
    . "$ROOT/.env"
    set +a
fi
ES_USER="${TRACE_ES_USER:-iboot_grafana}"
ES_PASS="${ES_GRAFANA_PASSWORD:-${TRACE_ES_PASSWORD:-}}"

if [ -f "$CA" ]; then
    reg_pass "本地 CA 存在：$CA"
else
    reg_fail "本地 CA 不存在：$CA"
    reg_summary
    exit 1
fi

# 1. 静态产物：数据源链接、看板与告警注解。
while IFS= read -r line; do
    case "$line" in
        PASS\ *) reg_pass "${line#PASS }" ;;
        FAIL\ *) reg_fail "${line#FAIL }" ;;
    esac
done < <(python3 - "$TEMPO_YAML" "$ES_YAML" "$DASH_FILE" "$ALERT_FILE" <<'PY'
import json
import sys

import yaml

tempo_path, es_path, dash_path, alert_path = sys.argv[1:5]

try:
    tempo = yaml.safe_load(open(tempo_path, encoding='utf-8'))['datasources'][0]['jsonData']['tracesToLogsV2']
    if tempo.get('datasourceUid') == 'iboot-elasticsearch':
        print('PASS Tempo tracesToLogsV2 指向 iboot-elasticsearch')
    else:
        print('FAIL Tempo tracesToLogsV2 datasourceUid 不是 iboot-elasticsearch')
    if '$${__span.traceId}' in str(tempo.get('query', '')):
        print('PASS Tempo 查询使用 $${__span.traceId} 转义')
    else:
        print('FAIL Tempo 查询缺少 $${__span.traceId} 转义')
except Exception as exc:
    print(f'FAIL Tempo 数据源配置不可解析：{exc}')

try:
    es = yaml.safe_load(open(es_path, encoding='utf-8'))['datasources'][0]['jsonData']['dataLinks']
    link = next((x for x in es if x.get('datasourceUid') == 'tempo'), None)
    if link and link.get('field') and '$${__value.raw}' in str(link.get('url', '')):
        print(f"PASS Elasticsearch dataLinks 使用字段 {link['field']} 指向 tempo")
    else:
        print('FAIL Elasticsearch dataLinks 缺少 tempo 内部链接或字段')
except Exception as exc:
    print(f'FAIL Elasticsearch 数据源配置不可解析：{exc}')

try:
    dashboard = json.load(open(dash_path, encoding='utf-8'))
    if dashboard.get('uid') == 'iboot-trace-log':
        print('PASS Trace-Log 看板 uid 为 iboot-trace-log')
    else:
        print('FAIL Trace-Log 看板 uid 不是 iboot-trace-log')
    uids = {p.get('datasource', {}).get('uid') for p in dashboard.get('panels', [])}
    if {'tempo', 'iboot-elasticsearch'} <= uids:
        print('PASS Trace-Log 看板引用 tempo 与 iboot-elasticsearch')
    else:
        print('FAIL Trace-Log 看板缺少 tempo 或 iboot-elasticsearch 面板')
except Exception as exc:
    print(f'FAIL Trace-Log 看板不可解析：{exc}')

try:
    groups = yaml.safe_load(open(alert_path, encoding='utf-8'))['groups']
    alerts = [r for g in groups for r in g.get('rules', []) if str(r.get('alert', '')).startswith('Slo')]
    missing = [a['alert'] for a in alerts if not str(a.get('annotations', {}).get('trace_url', '')).strip()]
    bad = [a['alert'] for a in alerts
           if 'var-service=' not in str(a.get('annotations', {}).get('trace_url', ''))]
    if len(alerts) == 6 and not missing and not bad:
        print('PASS 六条 SLO 告警均带 trace_url 且按 var-service 过滤')
    else:
        print(f'FAIL SLO 告警 trace_url 异常：数量={len(alerts)} 缺失={missing} 未过滤={bad}')
except Exception as exc:
    print(f'FAIL SLO 告警规则不可解析：{exc}')
PY
)

# 运行时往返依赖 tracing 与 Tempo/ES；关闭 tracing 时只校验静态配置。
if [ "${IBOOT_TRACING_ENABLED:-true}" = "false" ]; then
    reg_log '  [SKIP] IBOOT_TRACING_ENABLED=false，跳过运行时 traceId 往返检查'
    reg_summary
    exit 0
fi

# 2. 运行时：一次真实请求的 traceId 必须在 Tempo 与 ES 同时存在。
headers="$(mktemp)"
trap 'rm -f "$headers"' EXIT

reg_login
if ! reg_curl -D "$headers" -o /dev/null -H "Authorization: Bearer $REG_TOKEN" "$REG_BASE/api/user/list"; then
    reg_fail '无法通过网关发起探针请求'
    reg_summary
    exit 1
fi

TRACE_ID="$(awk 'tolower($1)=="x-trace-id:" {print $2}' "$headers" | tr -d '\r' | tail -1)"
if [[ "$TRACE_ID" =~ ^[0-9a-fA-F]{32}$ ]]; then
    reg_pass "网关返回 TraceID：$TRACE_ID"
else
    reg_fail "网关未返回合法 X-Trace-Id：${TRACE_ID:-空}"
    reg_summary
    exit 1
fi

tempo_ok=0
es_hits=0
waited=0
while [ "$waited" -lt "$WAIT_SECONDS" ]; do
    if [ "$tempo_ok" -eq 0 ]; then
        body="$(curl -sS --max-time 5 --cacert "$CA" "$TEMPO/api/traces/$TRACE_ID" 2>/dev/null || true)"
        if grep -q '"batches"' <<<"$body"; then
            tempo_ok=1
        fi
    fi
    if [ "$es_hits" -eq 0 ] && [ -n "$ES_PASS" ]; then
        body="$(curl -sS --max-time 5 --cacert "$CA" -u "$ES_USER:$ES_PASS" \
            --get --data-urlencode "q=traceId:$TRACE_ID" --data 'size=1' \
            "$ES/iboot-logs-*/_search" 2>/dev/null || true)"
        es_hits="$(printf '%s' "$body" | python3 -c \
            'import json,sys; print(json.load(sys.stdin).get("hits",{}).get("total",{}).get("value",0))' \
            2>/dev/null || printf '0')"
    fi
    if [ "$tempo_ok" -eq 1 ] && [ "$es_hits" -gt 0 ]; then
        break
    fi
    sleep 2
    waited=$((waited + 2))
done

if [ "$tempo_ok" -eq 1 ]; then
    reg_pass "Tempo 中存在 trace $TRACE_ID"
else
    reg_fail "Tempo 中未找到 trace $TRACE_ID（检查 IBoot tracing 与 Tempo 健康）"
fi

if [ -z "$ES_PASS" ]; then
    reg_fail '缺少 ES_GRAFANA_PASSWORD，无法检查日志中的 traceId'
elif [ "$es_hits" -gt 0 ]; then
    reg_pass "Elasticsearch 中存在 traceId=$TRACE_ID 的日志（$es_hits 条）"
else
    reg_fail "Elasticsearch 中未找到 traceId=$TRACE_ID 的日志（检查 IBOOT_LOGGING_KAFKA_ENABLED、Kafka 与 Logstash）"
fi

reg_summary
