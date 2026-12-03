#!/usr/bin/env bash
# 清理集中日志中由 logger context 泄漏的配置/凭据字段。
#
# 默认 dry-run，只统计；--apply 才写入。只删除登记的字段，不删除日志文档，
# 保留 message、traceId、app 等业务字段。可重复执行。
#
# 用法：
#   scripts/log-sanitize.sh                 # dry-run
#   scripts/log-sanitize.sh --apply         # 执行清理
#   scripts/log-sanitize.sh --index 'iboot-logs-*' --fields A,B
#
# 环境变量：
#   ELASTIC_PASSWORD  ES 管理员口令（必需，脚本不会回退到只读账号）
#   ES_URL            ES 地址，默认 https://localhost:9200
#   ES_CACERT         本地 CA，默认 docker/certs/ca/rootCA.pem

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ES="${ES_URL:-https://localhost:9200}"
CA="${ES_CACERT:-$ROOT/docker/certs/ca/rootCA.pem}"
INDEX="iboot-logs-*"
APPLY=0
FIELDS_CSV="APP_NAME,LOG_HOME,KAFKA_LOGGING_ENABLED,KAFKA_BOOTSTRAP_SERVERS,KAFKA_SECURITY_PROTOCOL,KAFKA_TRUSTSTORE_LOCATION,KAFKA_TRUSTSTORE_PASSWORD,KAFKA_TRUSTSTORE_TYPE,KAFKA_SASL_MECHANISM,KAFKA_SASL_USERNAME,KAFKA_SASL_PASSWORD"

usage() {
    awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "$0"
}

while [ "$#" -gt 0 ]; do
    case "$1" in
        --apply) APPLY=1 ;;
        --index) INDEX="${2:?--index 缺少取值}"; shift ;;
        --fields) FIELDS_CSV="${2:?--fields 缺少取值}"; shift ;;
        --url) ES="${2:?--url 缺少取值}"; shift ;;
        -h|--help) usage; exit 0 ;;
        *) printf '[ERROR] 未知参数：%s\n' "$1" >&2; usage >&2; exit 2 ;;
    esac
    shift
done

if [ -f "$ROOT/.env" ] && [ -z "${ELASTIC_PASSWORD:-}" ]; then
    set -a
    # shellcheck disable=SC1091
    . "$ROOT/.env"
    set +a
fi

if [ -z "${ELASTIC_PASSWORD:-}" ]; then
    printf '[ERROR] 缺少 ELASTIC_PASSWORD：清理需要管理员账号，不使用只读账号回退\n' >&2
    exit 2
fi
if [ ! -f "$CA" ]; then
    printf '[ERROR] 本地 CA 不存在：%s\n' "$CA" >&2
    exit 2
fi

es_curl() {
    curl -sS --max-time 30 --cacert "$CA" -u "elastic:${ELASTIC_PASSWORD}" "$@"
}

# 用 Python 生成查询与脚本 JSON，避免 shell 拼接转义问题。
build_body() {
    python3 - "$1" "$FIELDS_CSV" <<'PY'
import json
import sys

mode, csv = sys.argv[1], sys.argv[2]
fields = [f.strip() for f in csv.split(',') if f.strip()]
if mode == 'count':
    should = [{'exists': {'field': f}} for f in fields]
    print(json.dumps({'query': {'bool': {'should': should, 'minimum_should_match': 1}}}))
else:
    should = [{'exists': {'field': f}} for f in fields]
    print(json.dumps({
        'query': {'bool': {'should': should, 'minimum_should_match': 1}},
        'script': {
            'source': 'for (def f : params.fields) { if (ctx._source.containsKey(f)) { ctx._source.remove(f) } }',
            'params': {'fields': fields}
        }
    }))
PY
}

count_hits() {
    local body
    body="$(es_curl -H 'Content-Type: application/json' -X POST \
        "$ES/$INDEX/_count" -d "$(build_body count)")"
    printf '%s' "$body" | python3 -c '
import json, sys
try:
    data = json.load(sys.stdin)
except Exception:
    print(-1)
    sys.exit(0)
if "error" in data:
    print(-1)
else:
    print(data.get("count", 0))
' 2>/dev/null || printf '%s' -1
}

before="$(count_hits)"
if [ "$before" -lt 0 ]; then
    printf '[ERROR] 无法统计索引 %s（检查 ES 地址、证书与 ELASTIC_PASSWORD）\n' "$INDEX" >&2
    exit 1
fi
printf '[INFO] 索引 %s 中匹配文档：%s\n' "$INDEX" "$before"

if [ "$APPLY" -eq 0 ]; then
    printf '[INFO] dry-run：未修改任何文档；确认后使用 --apply\n'
    exit 0
fi

if [ "$before" -eq 0 ]; then
    printf '[INFO] 无需清理\n'
    exit 0
fi

response="$(es_curl -H 'Content-Type: application/json' -X POST \
    "$ES/$INDEX/_update_by_query?conflicts=proceed&slices=auto&wait_for_completion=true&refresh=true" \
    -d "$(build_body apply)")"

printf '%s' "$response" | python3 -c '
import json, sys
try:
    data = json.load(sys.stdin)
except Exception:
    print("[ERROR] 无法解析 _update_by_query 响应")
    sys.exit(1)
if "error" in data:
    print("[ERROR] 清理失败：%s" % data["error"])
    sys.exit(1)
print("[INFO] 已处理文档：%s，修改字段：%s，失败：%s" % (
    data.get("updated", 0), data.get("version_conflicts", 0), data.get("failures", 0)))
if data.get("failures"):
    sys.exit(1)
'
update_rc=$?
if [ "$update_rc" -ne 0 ]; then
    exit "$update_rc"
fi

after="$(count_hits)"
if [ "$after" -lt 0 ]; then
    printf '[ERROR] 清理后统计失败\n' >&2
    exit 1
fi
printf '[INFO] 清理后匹配文档：%s\n' "$after"
if [ "$after" -ne 0 ]; then
    printf '[ERROR] 仍有文档包含登记字段，请检查字段名或重复执行\n' >&2
    exit 1
fi
printf '[INFO] 清理完成\n'
