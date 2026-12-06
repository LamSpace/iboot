#!/usr/bin/env bash
# A4b 声明式触发端到端回归。
#
# 覆盖：网关不路由内部触发端点、直接访问的登录态与调用方限制、错误受众拒绝；
# 开启触发并配置好定义后，审批通过会生成一条 workflow/APPROVAL_APPROVED 触发记录。
#
# 前置：服务与网关已启动；需要本地 CA 与门户证书。正向用例还要求：
#   - IBOOT_AGENT_TRIGGER_ENABLED=true
#   - iboot-ai 的 iboot.ai.agent.triggers.enabled=true，且配置了 APPROVAL_APPROVED 定义
#   - 目标智能体只使用只读工具
# 未满足时脚本会跳过正向用例，只跑安全负向用例。

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
. "$HERE/lib.sh"

REG_GATEWAY="${REG_GATEWAY:-https://localhost:5173}"
AI_DIRECT="${REG_AI_DIRECT:-https://localhost:8081}"
EXCHANGE_AUTH_BASE="${EXCHANGE_AUTH_BASE:-https://localhost:8083}"
AI_SECRET="${IBOOT_AI_TOKEN_EXCHANGE_SECRET:-iboot-dev-ai-exchange-secret}"
SERVICE_AUTHZ="${IBOOT_SERVICE_AUTHORIZATION_ENABLED:-false}"
TRIGGER_ENABLED="${IBOOT_AGENT_TRIGGER_ENABLED:-false}"
GW_CERT="${REG_CERT_DIR}/services/iboot-gateway.pem"
GW_KEY="${REG_CERT_DIR}/services/iboot-gateway-key.pem"
WF_CERT="${REG_CERT_DIR}/services/iboot-workflow.pem"
WF_KEY="${REG_CERT_DIR}/services/iboot-workflow-key.pem"
WORK="$(mktemp -d)"

cleanup() {
    rm -rf "$WORK"
}
trap cleanup EXIT

[ -n "${REG_CACERT:-}" ] || reg_die "触发回归需要启用内部 TLS 并提供本地 CA"
[ -f "$GW_CERT" ] || reg_die "找不到网关客户端证书：$GW_CERT"
[ -f "$WF_CERT" ] || reg_die "找不到审批服务客户端证书：$WF_CERT"

gateway_curl() {
    curl -sS --cacert "$REG_CACERT" --cert "$GW_CERT" --key "$GW_KEY" "$@"
}

workflow_curl() {
    curl -sS --cacert "$REG_CACERT" --cert "$WF_CERT" --key "$WF_KEY" "$@"
}

jwt_payload() {
    local data="${1#*.}"
    data="${data%%.*}"
    data="${data//-/+}"
    data="${data//_//}"
    case $((${#data} % 4)) in
        2) data+="==" ;;
        3) data+="=" ;;
    esac
    printf '%s' "$data" | base64 -d
}

# 以 iboot-ai 客户端换取指定受众的派生令牌。
exchange_ai() {
    local audience="$1" body="$2"
    gateway_curl -sS -o "$body" -w '%{http_code}' \
        -u "iboot-ai:$AI_SECRET" \
        -X POST "$EXCHANGE_AUTH_BASE/oauth2/token" \
        --data-urlencode "grant_type=urn:ietf:params:oauth:grant-type:token-exchange" \
        --data-urlencode "subject_token=$REG_TOKEN" \
        --data-urlencode "subject_token_type=urn:ietf:params:oauth:token-type:access_token" \
        --data-urlencode "requested_token_type=urn:ietf:params:oauth:token-type:access_token" \
        --data-urlencode "audience=$audience" \
        --data-urlencode "scope=ai:agent:use"
}

reg_log "== 准备：登录管理员 =="
reg_login

reg_log "== 1. 网关不路由内部触发端点 =="
status="$(reg_curl -o /dev/null -w '%{http_code}' -X POST "$REG_GATEWAY/internal/agent-triggers/runs")"
reg_expect_status "经网关访问内部触发端点返回 404" "$status" "404"

reg_log "== 2. 直接访问 AI 内部端点仍要求登录态 =="
status="$(workflow_curl -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
    -d '{}' "$AI_DIRECT/internal/agent-triggers/runs")"
reg_expect_status "缺少 Authorization 时返回 401" "$status" "401"

reg_log "== 3. 非 workflow/job 调用方被拒绝 =="
if [ "$SERVICE_AUTHZ" = "true" ]; then
    status="$(reg_curl -o /dev/null -w '%{http_code}' -X POST \
        -H "Authorization: Bearer $REG_TOKEN" -H 'Content-Type: application/json' \
        -d '{"event":"APPROVAL_APPROVED","sourceRef":"1","eventId":"probe","variables":{}}' \
        "$AI_DIRECT/internal/agent-triggers/runs")"
    reg_expect_status "门户证书访问内部触发端点返回 403" "$status" "403"
else
    reg_log "  [SKIP] 服务间授权未开启，跳过证书调用方用例"
fi

reg_log "== 4. 错误受众的派生令牌被拒绝 =="
body="$WORK/wrong-audience.json"
status="$(exchange_ai iboot-monitor "$body")"
if [ "$status" = "200" ]; then
    token="$(jq -r '.access_token // empty' "$body")"
    if [ -n "$token" ]; then
        status="$(workflow_curl -o /dev/null -w '%{http_code}' -X POST \
            -H "Authorization: Bearer $token" -H 'Content-Type: application/json' \
            -d '{"event":"APPROVAL_APPROVED","sourceRef":"1","eventId":"probe","variables":{}}' \
            "$AI_DIRECT/internal/agent-triggers/runs")"
        reg_expect_status "aud=iboot-monitor 的令牌访问 AI 触发端点返回 401" "$status" "401"
    else
        reg_fail "未取得错误受众的派生令牌：$(cat "$body")"
    fi
else
    reg_log "  [SKIP] 令牌交换未启用或密钥缺失，跳过错误受众用例（状态 $status）"
fi

reg_log "== 5. 审批通过生成触发记录 =="
if [ "$TRIGGER_ENABLED" != "true" ]; then
    reg_log "  [SKIP] IBOOT_AGENT_TRIGGER_ENABLED=false；启用触发并配置定义后重跑"
else
    reg_ensure_user "regress_approver" "回归审批人" 2
    approver_id="$REG_LAST_ID"
    # 确保 agent-id=1 存在且只使用审批详情只读工具；触发定义在启动时已指向 1。
    agent_body='{"name":"A4b回归只读","description":"A4b regression","systemPrompt":"你是只读审批分析助手。","toolAllowlist":["query_approval_detail"],"enabled":true}'
    agent_status="$(reg_curl -o /dev/null -w '%{http_code}' -X PUT -H "Authorization: Bearer $REG_TOKEN"         -H 'Content-Type: application/json' -d "$agent_body" "$REG_GATEWAY/api/ai/agent/agents/1")"
    if [ "$agent_status" != "200" ]; then
        created_agent="$(reg_post /api/ai/agent/agents "$agent_body")"
        created_agent_id="$(printf '%s' "$created_agent" | jq -r '.id // .data.id // empty' 2>/dev/null || true)"
        [ "$created_agent_id" = "1" ] || reg_log "  [WARN] 新建智能体 ID=${created_agent_id:-未知}，触发定义 agent-id=1 可能不匹配"
    fi
    if [ -n "${MYSQL_ROOT_PASSWORD:-}" ]; then
        docker exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" iboot-mysql mysql \
            --default-character-set=utf8mb4 -uroot iboot -e "
            INSERT INTO sys_role (role_code, role_name, role_sort, data_scope, status, create_by)
            SELECT 'ROLE_APPROVAL_SMOKE', '回归冒烟审批角色', 96, 1, 1, 'system' FROM DUAL
            WHERE NOT EXISTS (SELECT 1 FROM sys_role WHERE role_code = 'ROLE_APPROVAL_SMOKE');
            INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
            SELECT id, 9101 FROM sys_role WHERE role_code = 'ROLE_APPROVAL_SMOKE';
            INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
            SELECT id, 9102 FROM sys_role WHERE role_code = 'ROLE_APPROVAL_SMOKE';
            INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
            SELECT id, 9804 FROM sys_role WHERE role_code = 'ROLE_APPROVAL_SMOKE';
            DELETE FROM sys_user_role WHERE user_id = $approver_id;
            INSERT INTO sys_user_role (user_id, role_id)
            SELECT $approver_id, id FROM sys_role WHERE role_code = 'ROLE_APPROVAL_SMOKE';
        " 2>/dev/null || reg_log "  [WARN] 无法写入审批角色，继续尝试"
    fi
    leave="$(reg_post /api/approval/leave "{\"approverId\":$approver_id,\"leaveType\":\"annual\",\"startTime\":\"2026-12-08T09:00:00\",\"endTime\":\"2026-12-08T18:00:00\",\"reason\":\"A4b 回归\"}")"
    leave_id="$(printf '%s' "$leave" | jq -r '.data.id // empty')"
    if [ -z "$leave_id" ]; then
        reg_fail "发起请假失败：$leave"
    else
        admin_token="$REG_TOKEN"
        reg_login "regress_approver" "Regress123" >/dev/null
        approved="$(reg_post "/api/approval/$leave_id/approve" '{"comment":"同意"}')"
        reg_expect_ok "审批通过" "$approved"
        found=0
        for _ in $(seq 1 30); do
            triggers="$(reg_get "/api/ai/agent/triggers?source=workflow&sourceRef=$leave_id")"
            count="$(printf '%s' "$triggers" | jq -r 'if type == "array" then length else 0 end' 2>/dev/null || echo 0)"
            if [ "$count" -gt 0 ] 2>/dev/null; then
                found=1
                reg_expect_jq "触发记录来源为 workflow" '.[0].source == "workflow"' "$triggers"
                reg_expect_jq "触发事件为 APPROVAL_APPROVED" '.[0].event == "APPROVAL_APPROVED"' "$triggers"
                reg_expect_jq "触发记录绑定审批运行" '.[0].runId != null' "$triggers"
                break
            fi
            sleep 1
        done
        [ "$found" -eq 1 ] && reg_pass "审批通过后生成触发记录" \
            || reg_fail "30 秒内未查询到触发记录：$triggers"
        REG_TOKEN="$admin_token"
    fi
fi

printf '\n结果：%d 通过，%d 失败\n' "$REG_PASSED" "$REG_FAILED"
[ "$REG_FAILED" -eq 0 ]
