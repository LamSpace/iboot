#!/usr/bin/env bash
# SLO 回归：确认录制规则与看板已就绪，且两个服务的短窗口 SLI 序列真实存在。
#
# 前置：observability profile 已启动（Prometheus + Thanos + Grafana），且已有业务流量。
# 环境变量：
#   REG_CACERT            本地 CA，默认 docker/certs/ca/rootCA.pem
#   SLO_THANOS_URL        Thanos Query 地址，默认 https://localhost:19192
#   GRAFANA_URL           Grafana 地址，默认 https://localhost:3000
#   GRAFANA_ADMIN_PASSWORD 提供时检查看板 API，否则回退到供给文件检查

set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
. "$HERE/lib.sh"

ROOT="$(cd "$HERE/../.." && pwd)"
CA="${REG_CACERT:-$ROOT/docker/certs/ca/rootCA.pem}"
THANOS="${SLO_THANOS_URL:-https://localhost:19192}"
GRAFANA="${GRAFANA_URL:-https://localhost:3000}"
RULE_FILE="$ROOT/docker/scripts/prometheus/rules/slo.yml"
DASH_FILE="$ROOT/docker/scripts/grafana/provisioning/dashboards/custom/iboot-slo-dashboard.json"

if [ -f "$CA" ]; then
    reg_pass "本地 CA 存在：$CA"
else
    reg_fail "本地 CA 不存在：$CA"
    reg_summary
    exit 1
fi

# 1. 静态产物：规则文件与看板文件必须存在且可解析。
if [ -f "$RULE_FILE" ]; then
    rules="$(grep -c 'record: slo:' "$RULE_FILE" 2>/dev/null || true)"
    if [ "$rules" -eq 6 ]; then
        reg_pass "SLO 录制规则文件存在且包含 6 条规则"
    else
        reg_fail "SLO 录制规则数量异常：期望 6，实际 ${rules:-0}"
    fi
else
    reg_fail "缺少 SLO 录制规则：$RULE_FILE"
fi

if [ -f "$DASH_FILE" ] && python3 -m json.tool "$DASH_FILE" >/dev/null 2>&1; then
    reg_pass "SLO 看板 JSON 可解析"
else
    reg_fail "SLO 看板缺失或 JSON 不可解析：$DASH_FILE"
fi

# 2. 运行时：Thanos 中必须存在两个服务、两条短窗口 SLI 的录制序列。
query_thanos() {
    curl -sS --cacert "$CA" --get --data-urlencode "query=$1" \
        "$THANOS/api/v1/query" 2>/dev/null || true
}

check_series() {
    local app="$1" metric="$2"
    local body count
    body="$(query_thanos "${metric}{application=\"${app}\"}")"
    count="$(printf '%s' "$body" | python3 -c \
        'import json,sys; print(len(json.load(sys.stdin).get("data",{}).get("result",[])))' \
        2>/dev/null || echo 0)"
    if [ "${count:-0}" -gt 0 ]; then
        reg_pass "${metric}{application=\"${app}\"} 存在"
    else
        reg_fail "${metric}{application=\"${app}\"} 缺失：检查 Prometheus 是否加载 rules/slo.yml，以及该服务是否有业务流量"
    fi
}

for app in iboot-gateway iboot-system; do
    check_series "$app" "slo:availability:ratio1h"
    check_series "$app" "slo:latency:ratio1h"
done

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
