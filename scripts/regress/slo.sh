#!/usr/bin/env bash
# SLO 回归：确认录制规则与看板已就绪，且两个服务的短窗口 SLI 序列真实存在。
#
# 前置：observability profile 已启动（Prometheus + Thanos + Grafana），且已有业务流量。
# 环境变量：
#   REG_CACERT            本地 CA，默认 docker/certs/ca/rootCA.pem
#   SLO_PROM_URL          Prometheus 地址，默认 https://localhost:9090
#   SLO_THANOS_URL        Thanos Query 地址，默认 https://localhost:19192
#   SLO_WAIT_SECONDS      等待录制序列就绪的秒数，默认 90
#   GRAFANA_URL           Grafana 地址，默认 https://localhost:3000
#   GRAFANA_ADMIN_PASSWORD 提供时检查看板 API，否则回退到供给文件检查

set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
. "$HERE/lib.sh"

ROOT="$(cd "$HERE/../.." && pwd)"
CA="${REG_CACERT:-$ROOT/docker/certs/ca/rootCA.pem}"
PROM="${SLO_PROM_URL:-https://localhost:9090}"
THANOS="${SLO_THANOS_URL:-https://localhost:19192}"
WAIT_SECONDS="${SLO_WAIT_SECONDS:-90}"
GRAFANA="${GRAFANA_URL:-https://localhost:3000}"
RULE_FILE="$ROOT/docker/scripts/prometheus/rules/slo.yml"
ALERT_FILE="$ROOT/docker/scripts/prometheus/alerts/slo-alerts.yml"
RUNBOOK_ZH="$ROOT/docs/zh/31-SLO 燃烧率告警与 Runbook.md"
RUNBOOK_EN="$ROOT/docs/en/31-slo-burn-rate-alerts-runbook.md"
DASH_FILE="$ROOT/docker/scripts/grafana/provisioning/dashboards/custom/iboot-slo-dashboard.json"

if [ -f "$CA" ]; then
    reg_pass "本地 CA 存在：$CA"
else
    reg_fail "本地 CA 不存在：$CA"
    reg_summary
    exit 1
fi

# 1. 静态产物：规则文件、告警文件、Runbook 与看板文件必须存在且可解析。
if [ -f "$RULE_FILE" ]; then
    rules="$(grep -c 'record: slo:' "$RULE_FILE" 2>/dev/null || true)"
    if [ "$rules" -eq 13 ]; then
        reg_pass "SLO 录制规则文件存在且包含 13 条规则"
    else
        reg_fail "SLO 录制规则数量异常：期望 13，实际 ${rules:-0}"
    fi
else
    reg_fail "缺少 SLO 录制规则：$RULE_FILE"
fi

if [ -f "$ALERT_FILE" ]; then
    alerts="$(grep -c 'alert: Slo' "$ALERT_FILE" 2>/dev/null || true)"
    if [ "$alerts" -eq 6 ]; then
        reg_pass "SLO 燃烧率告警文件存在且包含 6 条告警"
    else
        reg_fail "SLO 燃烧率告警数量异常：期望 6，实际 ${alerts:-0}"
    fi
else
    reg_fail "缺少 SLO 燃烧率告警：$ALERT_FILE"
fi

for runbook in "$RUNBOOK_ZH" "$RUNBOOK_EN"; do
    if [ -f "$runbook" ]; then
        reg_pass "燃烧率 Runbook 存在：${runbook#$ROOT/}"
    else
        reg_fail "缺少燃烧率 Runbook：${runbook#$ROOT/}"
    fi
done

if [ -f "$DASH_FILE" ] && python3 -m json.tool "$DASH_FILE" >/dev/null 2>&1; then
    reg_pass "SLO 看板 JSON 可解析"
else
    reg_fail "SLO 看板缺失或 JSON 不可解析：$DASH_FILE"
fi

# 2. 运行时：先确认 Prometheus 已产出四条短窗口 SLI 录制序列，再确认 Thanos 可见。
# 录制规则住在 Prometheus；Thanos 只是 28 天看板的查询入口，两层分开断言，失败时能定位层级。
SERIES_QUERY='group by (__name__, application) ({__name__=~"slo:(availability|latency):ratio1h", application=~"iboot-(gateway|system)"})'

# 查询 Prometheus 兼容查询 API；错误信息与响应体一起返回，便于诊断。
query_api() {
    local base="$1" expr="$2"
    curl -sS --max-time 10 --cacert "$CA" --get --data-urlencode "query=$expr" \
        "$base/api/v1/query" 2>&1 || true
}

# 统计查询结果中的序列条数；响应不是合法 JSON 时按 0 处理。
result_count() {
    printf '%s' "$1" | python3 -c \
        'import json,sys; print(len(json.load(sys.stdin).get("data",{}).get("result",[])))' \
        2>/dev/null || printf '0'
}

# 轮询 Prometheus，直到四条短窗口 SLI 序列都出现。
# 结果写入 SLO_SERIES_COUNT / SLO_SERIES_BODY，供失败时输出诊断。
wait_slo_series() {
    local waited=0 body count
    while :; do
        body="$(query_api "$PROM" "$SERIES_QUERY")"
        count="$(result_count "$body")"
        if [ "${count:-0}" -ge 4 ]; then
            SLO_SERIES_COUNT="$count"
            SLO_SERIES_BODY="$body"
            return 0
        fi
        if [ "$waited" -ge "$WAIT_SECONDS" ]; then
            SLO_SERIES_COUNT="${count:-0}"
            SLO_SERIES_BODY="$body"
            return 1
        fi
        sleep 5
        waited=$((waited + 5))
    done
}

# 读取 Prometheus 的 slo 规则组健康信息；无法解析时输出原始错误。
slo_rule_state() {
    local body
    body="$(curl -sS --max-time 10 --cacert "$CA" "$PROM/api/v1/rules" 2>&1 || true)"
    printf '%s' "$body" | python3 -c '
import json, sys

try:
    data = json.load(sys.stdin)
except Exception:
    print("无法解析 /api/v1/rules 响应")
    sys.exit(0)

groups = [g for g in data.get("data", {}).get("groups", []) if g.get("name") == "slo"]
if not groups:
    print("未加载 slo 规则组（检查 rule_files 是否包含 rules/*.yml）")
    sys.exit(0)

for rule in groups[0].get("rules", []):
    print("%s health=%s lastError=%s" % (
        rule.get("name"), rule.get("health"), rule.get("lastError")))
' 2>/dev/null || echo "无法读取 /api/v1/rules"
}

# 读取 Prometheus 的 slo-burn-rate 告警组健康度；输出单行结果供断言。
alert_group_state() {
    local body
    body="$(curl -sS --max-time 10 --cacert "$CA" "$PROM/api/v1/rules" 2>&1 || true)"
    printf '%s' "$body" | python3 -c '
import json, sys

try:
    data = json.load(sys.stdin)
except Exception:
    print("unparseable")
    sys.exit(0)

groups = [g for g in data.get("data", {}).get("groups", []) if g.get("name") == "slo-burn-rate"]
if not groups:
    print("missing")
    sys.exit(0)

rules = groups[0].get("rules", [])
bad = [r.get("name") for r in rules if r.get("health") != "ok"]
print("count=%d bad=%s" % (len(rules), ",".join(bad) if bad else "none"))
' 2>/dev/null || echo "unreadable"
}

# 输出一次性的分层诊断：源指标是否存在、规则是否健康、查询原始响应。
diagnose_slo() {
    local expr="$1" body="$2" source
    source="$(query_api "$PROM" \
        'count by (application) (http_server_requests_seconds_count{application=~"iboot-(gateway|system)", uri!~".*actuator.*"})')"
    reg_log "    源指标：$(printf '%s' "$source" | tr '\n' ' ' | head -c 800)"
    reg_log "    SLO 规则："
    slo_rule_state | sed 's/^/      /'
    reg_log "    ${expr} 响应：$(printf '%s' "$body" | head -c 800)"
}

# 校验单条录制序列：Prometheus 是权威来源，Thanos 可见性单独报告。
check_series() {
    local app="$1" metric="$2" expr body count
    expr="${metric}{application=\"${app}\"}"

    body="$(query_api "$PROM" "$expr")"
    count="$(result_count "$body")"
    if [ "${count:-0}" -gt 0 ]; then
        reg_pass "Prometheus 中 ${expr} 存在"
    else
        reg_fail "Prometheus 中 ${expr} 缺失"
        reg_log "    响应：$(printf '%s' "$body" | head -c 800)"
    fi

    body="$(query_api "$THANOS" "$expr")"
    count="$(result_count "$body")"
    if [ "${count:-0}" -gt 0 ]; then
        reg_pass "Thanos 中 ${expr} 可见"
    else
        reg_fail "Thanos 中 ${expr} 不可见"
        reg_log "    响应：$(printf '%s' "$body" | head -c 800)"
    fi
}

if wait_slo_series; then
    reg_pass "Prometheus 中四条短窗口 SLO 序列已就绪"
else
    reg_fail "Prometheus 中 SLO 序列未在 ${WAIT_SECONDS}s 内就绪（当前 ${SLO_SERIES_COUNT} 条）"
    diagnose_slo "$SERIES_QUERY" "$SLO_SERIES_BODY"
fi

for app in iboot-gateway iboot-system; do
    check_series "$app" "slo:availability:ratio1h"
    check_series "$app" "slo:latency:ratio1h"
done

alert_state="$(alert_group_state)"
if [ "$alert_state" = "count=6 bad=none" ]; then
    reg_pass "Prometheus 中 slo-burn-rate 告警组 6 条规则健康"
else
    reg_fail "slo-burn-rate 告警组异常：${alert_state}"
    slo_rule_state | sed 's/^/      /'
fi

# 3. 看板已供给：优先查 Grafana API，缺少口令时回退到文件检查（上方已做）。
if [ -n "${GRAFANA_ADMIN_PASSWORD:-}" ]; then
    body="$(curl -sS --cacert "$CA" -u "admin:$GRAFANA_ADMIN_PASSWORD" \
        "$GRAFANA/api/dashboards/uid/iboot-slo" 2>/dev/null || true)"
    uid="$(printf '%s' "$body" | python3 -c \
        'import json,sys; print(json.load(sys.stdin).get("dashboard",{}).get("uid",""))' \
        2>/dev/null || true)"
    if [ "$uid" = "iboot-slo" ]; then
        reg_pass "Grafana 已供给看板 iboot-slo"
    else
        reg_fail "Grafana 未找到看板 iboot-slo（HTTP 或 JSON 异常）"
    fi
else
    reg_log "  [SKIP] 未提供 GRAFANA_ADMIN_PASSWORD，跳过 Grafana API 检查（已做文件检查）"
fi

reg_summary
