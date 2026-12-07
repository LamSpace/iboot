#!/usr/bin/env bash
# 日志安全回归：三份 logback 配置关闭 context，且集中日志不含登记 context 字段。
#
# 前置：observability 与日志链路已启动，后端已开启 Kafka 日志。
# 环境变量：
#   REG_BASE / REG_AUTH_BASE  默认直连网关 8088 与认证 8083
#   REG_CACERT                本地 CA，默认 docker/certs/ca/rootCA.pem
#   LOG_ES_URL                Elasticsearch 地址，默认 https://localhost:9200
#   ES_GRAFANA_PASSWORD       ES 只读账号口令；缺省时从根目录 .env 读取
#   LOG_WAIT_SECONDS          等待日志落库的秒数，默认 60
#   IBOOT_TRACING_ENABLED     为 false 时只跑静态检查，跳过运行时检查（CI 默认）

set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
# 本脚本直连网关与认证服务，避免依赖门户开发服务器；显式在 lib.sh 之前设置。
REG_BASE="${REG_BASE:-https://localhost:8088}"
REG_AUTH_BASE="${REG_AUTH_BASE:-https://localhost:8083}"
# shellcheck source=lib.sh
. "$HERE/lib.sh"

CA="${REG_CACERT:-$ROOT/docker/certs/ca/rootCA.pem}"
ES="${LOG_ES_URL:-https://localhost:9200}"
WAIT_SECONDS="${LOG_WAIT_SECONDS:-60}"
CONFIG_FILES=(
    "$ROOT/iboot-kernel/src/main/resources/logback-spring.xml"
    "$ROOT/iboot-gateway/src/main/resources/logback-spring.xml"
    "$ROOT/iboot-ops/src/main/resources/logback-spring.xml"
)
SENSITIVE_FIELDS=(
    APP_NAME LOG_HOME KAFKA_LOGGING_ENABLED KAFKA_BOOTSTRAP_SERVERS
    KAFKA_SECURITY_PROTOCOL KAFKA_TRUSTSTORE_LOCATION KAFKA_TRUSTSTORE_PASSWORD
    KAFKA_TRUSTSTORE_TYPE KAFKA_SASL_MECHANISM KAFKA_SASL_USERNAME KAFKA_SASL_PASSWORD
)

if [ -f "$ROOT/.env" ]; then
    set -a
    # shellcheck disable=SC1091
    . "$ROOT/.env"
    set +a
fi
ES_USER="${LOG_ES_USER:-iboot_grafana}"
ES_PASS="${ES_GRAFANA_PASSWORD:-${LOG_ES_PASSWORD:-}}"

if [ -f "$CA" ]; then
    reg_pass "本地 CA 存在：$CA"
else
    reg_fail "本地 CA 不存在：$CA"
    reg_summary
    exit 1
fi

# 1. 静态：三份配置都关闭 context，MDC 只保留 traceId/spanId。
while IFS= read -r line; do
    case "$line" in
        PASS\ *) reg_pass "${line#PASS }" ;;
        FAIL\ *) reg_fail "${line#FAIL }" ;;
    esac
done < <(python3 - "${CONFIG_FILES[@]}" <<'PY'
import sys
import xml.etree.ElementTree as ET

for path in sys.argv[1:]:
    try:
        root = ET.parse(path).getroot()
    except Exception as exc:
        print(f'FAIL 无法解析 {path}：{exc}')
        continue
    encoders = [e for e in root.iter('encoder')
                if e.get('class') == 'net.logstash.logback.encoder.LogstashEncoder']
    if len(encoders) != 1:
        print(f'FAIL {path} 的 LogstashEncoder 数量为 {len(encoders)}，期望 1')
        continue
    enc = encoders[0]
    ctx = (enc.findtext('includeContext') or '').strip().lower()
    mdc = (enc.findtext('includeMdc') or '').strip().lower()
    keys = {k.text.strip() for k in enc.findall('includeMdcKeyName') if k.text}
    if ctx == 'false' and mdc == 'true' and keys == {'traceId', 'spanId'}:
        print(f'PASS {path}：context 关闭，MDC 白名单为 traceId/spanId')
    else:
        print(f'FAIL {path}：includeContext={ctx!r} includeMdc={mdc!r} mdcKeys={sorted(keys)}')
PY
)

if [ -f "$ROOT/scripts/log-sanitize.sh" ]; then
    reg_pass '历史清理脚本存在：scripts/log-sanitize.sh'
else
    reg_fail '缺少历史清理脚本：scripts/log-sanitize.sh'
fi

# 运行时检查用 traceId 定位日志；关闭 tracing 时只校验静态配置。
if [ "${IBOOT_TRACING_ENABLED:-true}" = "false" ]; then
    reg_log '  [SKIP] IBOOT_TRACING_ENABLED=false，跳过运行时 traceId 与 context 字段检查'
    reg_summary
    exit 0
fi

# 2. 运行时：新日志保留 traceId，不出现登记 context 字段。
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

if [ -z "$ES_PASS" ]; then
    reg_fail '缺少 ES_GRAFANA_PASSWORD，无法检查集中日志'
    reg_summary
    exit 1
fi

es_query() {
    local q="$1"
    curl -sS --max-time 5 --cacert "$CA" -u "$ES_USER:$ES_PASS" \
        --get --data-urlencode "q=$q" --data 'size=0' "$ES/iboot-logs-*/_search" 2>/dev/null || true
}

es_total() {
    printf '%s' "$1" | python3 -c \
        'import json,sys; print(json.load(sys.stdin).get("hits",{}).get("total",{}).get("value",0))' \
        2>/dev/null || printf '0'
}

trace_hits=0
sensitive_hits=0
field_query="$(printf '%s:* OR ' "${SENSITIVE_FIELDS[@]}")"
field_query="(${field_query% OR })"
waited=0
while [ "$waited" -lt "$WAIT_SECONDS" ]; do
    if [ "$trace_hits" -eq 0 ]; then
        trace_hits="$(es_total "$(es_query "traceId:$TRACE_ID")")"
    fi
    sensitive_hits="$(es_total "$(es_query "$field_query")")"
    if [ "$trace_hits" -gt 0 ] && [ "$sensitive_hits" -eq 0 ]; then
        break
    fi
    sleep 2
    waited=$((waited + 2))
done

if [ "$trace_hits" -gt 0 ]; then
    reg_pass "Elasticsearch 中存在 traceId=$TRACE_ID 的日志（$trace_hits 条）"
else
    reg_fail "Elasticsearch 中未找到 traceId=$TRACE_ID 的日志（检查日志链路）"
fi

if [ "$sensitive_hits" -eq 0 ]; then
    reg_pass '集中日志中未发现登记 context 字段'
else
    reg_fail "集中日志中仍有 $sensitive_hits 条包含 context 字段；先执行 scripts/log-sanitize.sh --apply"
fi

reg_summary
