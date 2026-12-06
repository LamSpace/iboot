#!/usr/bin/env bash
# A4b-2b 任务失败自动分析端到端回归。
#
# 覆盖：网关不路由内部触发端点、服务令牌不能访问用户接口、服务主体不能触发审批事件、
# 失败任务自动生成 job/JOB_FAILED 触发、job:log 用户可查询、冷却期内不重复触发、手动分析仍可用。
#
# 前置：服务与网关已启动；需要本地 CA、门户与调度服务证书。正向用例还要求：
#   - IBOOT_AGENT_TRIGGER_ENABLED=true
#   - IBOOT_AGENT_TRIGGER_JOB_FAILURE_ENABLED=true
#   - iboot-ai 配置了 JOB_FAILED 定义，agent-id 指向只读任务分析智能体
# 未满足时脚本会跳过正向用例，只跑安全负向用例。

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
. "$HERE/lib.sh"

REG_GATEWAY="${REG_GATEWAY:-https://localhost:5173}"
AI_DIRECT="${REG_AI_DIRECT:-https://localhost:8081}"
EXCHANGE_AUTH_BASE="${EXCHANGE_AUTH_BASE:-https://localhost:8083}"
JOB_SECRET="${IBOOT_JOB_TOKEN_EXCHANGE_SECRET:-iboot-dev-job-exchange-secret}"
SERVICE_AUTHZ="${IBOOT_SERVICE_AUTHORIZATION_ENABLED:-false}"
TRIGGER_ENABLED="${IBOOT_AGENT_TRIGGER_ENABLED:-false}"
FAILURE_ENABLED="${IBOOT_AGENT_TRIGGER_JOB_FAILURE_ENABLED:-false}"
GW_CERT="${REG_CERT_DIR}/services/iboot-gateway.pem"
GW_KEY="${REG_CERT_DIR}/services/iboot-gateway-key.pem"
JOB_CERT="${REG_CERT_DIR}/services/iboot-job.pem"
JOB_KEY="${REG_CERT_DIR}/services/iboot-job-key.pem"
WORK="$(mktemp -d)"

cleanup() {
    rm -rf "$WORK"
}
trap cleanup EXIT

[ -n "${REG_CACERT:-}" ] || reg_die "任务失败回归需要启用内部 TLS 并提供本地 CA"
[ -f "$GW_CERT" ] || reg_die "找不到网关客户端证书：$GW_CERT"
[ -f "$JOB_CERT" ] || reg_die "找不到调度服务客户端证书：$JOB_CERT"

gateway_curl() {
    curl -sS --cacert "$REG_CACERT" --cert "$GW_CERT" --key "$GW_KEY" "$@"
}

job_curl() {
    curl -sS --cacert "$REG_CACERT" --cert "$JOB_CERT" --key "$JOB_KEY" "$@"
}

# 以 iboot-job 客户端获取服务令牌。
service_token() {
    local body="$1" status
    status="$(job_curl -sS -o "$body" -w '%{http_code}' \
        -u "iboot-job:$JOB_SECRET" \
        -X POST "$EXCHANGE_AUTH_BASE/oauth2/token" \
        --data-urlencode "grant_type=client_credentials" \
        --data-urlencode "audience=iboot-ai" \
        --data-urlencode "scope=ai:agent:use job:list job:log")"
    [ "$status" = "200" ] || return 1
    jq -r '.access_token // empty' "$body"
}

reg_log "== 准备：登录管理员 =="
reg_login

reg_log "== 1. 网关不路由内部触发端点 =="
status="$(reg_curl -o /dev/null -w '%{http_code}' -X POST "$REG_GATEWAY/internal/agent-triggers/runs")"
reg_expect_status "经网关访问内部触发端点返回 404" "$status" "404"

reg_log "== 2. 直接访问 AI 内部端点仍要求登录态 =="
status="$(job_curl -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
    -d '{}' "$AI_DIRECT/internal/agent-triggers/runs")"
reg_expect_status "缺少 Authorization 时返回 401" "$status" "401"

reg_log "== 3. 非 job 调用方被拒绝 =="
if [ "$SERVICE_AUTHZ" = "true" ]; then
    status="$(reg_curl -o /dev/null -w '%{http_code}' -X POST \
        -H "Authorization: Bearer $REG_TOKEN" -H 'Content-Type: application/json' \
        -d '{"event":"JOB_FAILED","sourceRef":"1","eventId":"probe","variables":{}}' \
        "$AI_DIRECT/internal/agent-triggers/runs")"
    reg_expect_status "门户证书访问任务触发端点返回 403" "$status" "403"
else
    reg_log "  [SKIP] 服务间授权未开启，跳过证书调用方用例"
fi

reg_log "== 4. 服务令牌不能访问用户接口 =="
body="$WORK/service-token.json"
token="$(service_token "$body" 2>/dev/null || true)"
if [ -n "$token" ]; then
    status="$(reg_curl -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $token" \
        "$REG_GATEWAY/api/job/list")"
    reg_expect_status "服务令牌访问 /api/job/** 返回 401" "$status" "401"

    status="$(job_curl -o /dev/null -w '%{http_code}' -X POST \
        -H "Authorization: Bearer $token" -H 'Content-Type: application/json' \
        -d '{"event":"APPROVAL_APPROVED","sourceRef":"1","eventId":"probe","variables":{}}' \
        "$AI_DIRECT/internal/agent-triggers/runs")"
    if [ "$status" = "400" ] || [ "$status" = "403" ]; then
        reg_pass "服务主体不能触发审批事件（HTTP $status）"
    else
        reg_fail "服务主体触发审批事件返回了 $status"
    fi
else
    reg_log "  [SKIP] 服务令牌获取失败，跳过服务主体负向用例（$(cat "$body" 2>/dev/null || true)）"
fi

reg_log "== 5. 任务失败自动分析 =="
if [ "$TRIGGER_ENABLED" != "true" ] || [ "$FAILURE_ENABLED" != "true" ]; then
    reg_log "  [SKIP] 触发或失败分析未开启；启用后重跑"
else
    agent_body='{"name":"A4b-2b任务失败分析","description":"任务失败只读分析","systemPrompt":"你是只读任务失败分析助手。","toolAllowlist":["query_job_logs"],"enabled":true}'
    agent_ready=0
    if [ -n "${MYSQL_ROOT_PASSWORD:-}" ]; then
        if docker exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" iboot-mysql mysql \
            --default-character-set=utf8mb4 -uroot iboot -e "
            INSERT INTO ai_agent (id, name, description, system_prompt, tool_allowlist_json, status, created_by)
            VALUES (2, 'A4b2bTaskFailureAgent2', '任务失败只读分析', '你是只读任务失败分析助手。',
                    '[\"query_job_logs\"]', 1, 'system')
            ON DUPLICATE KEY UPDATE name = VALUES(name), description = VALUES(description),
                    system_prompt = VALUES(system_prompt), tool_allowlist_json = VALUES(tool_allowlist_json),
                    status = 1, deleted = 0;
            " >/dev/null 2>&1; then
            agent_ready=1
        fi
    fi
    if [ "$agent_ready" -eq 0 ]; then
        agent_status="$(reg_curl -o /dev/null -w '%{http_code}' -X PUT -H "Authorization: Bearer $REG_TOKEN" \
            -H 'Content-Type: application/json' -d "$agent_body" "$REG_GATEWAY/api/ai/agent/agents/2")"
        if [ "$agent_status" != "200" ]; then
            created_id=""
            for _ in 1 2; do
                created="$(reg_post /api/ai/agent/agents "$agent_body")"
                created_id="$(printf '%s' "$created" | jq -r '.data.id // .id // empty' 2>/dev/null || true)"
                [ "$created_id" = "2" ] && break
            done
            [ "$created_id" = "2" ] || reg_log "  [WARN] 智能体 ID=${created_id:-未知}，触发定义 agent-id=2 可能不匹配"
        fi
    fi

    job_body="{\"jobName\":\"A4b2bFailureRegression$$\",\"jobGroup\":\"DEFAULT\",\"invokeTarget\":\"missingBean.run\",\"cronExpression\":\"0 0 0 1 1 ? 2099\",\"misfirePolicy\":3,\"concurrent\":0,\"status\":0,\"remark\":\"A4b-2b regression\"}"
    created_job="$(reg_post /api/job "$job_body")"
    reg_expect_ok "创建失败任务" "$created_job"
    job_id="$(printf '%s' "$created_job" | jq -r '.data.id // empty')"
    [ -n "$job_id" ] || reg_fail "未取得任务 ID：$created_job"

    if [ -n "$job_id" ]; then
        reg_expect_ok "立即执行失败任务" "$(reg_post "/api/job/$job_id/run" '{}')"

        log_found=0
        for _ in $(seq 1 30); do
            logs="$(reg_get "/api/job/log/list?jobId=$job_id&pageNum=1&pageSize=10")"
            log_id="$(printf '%s' "$logs" | jq -r '.data.data[0].id // empty' 2>/dev/null || true)"
            if [ -n "$log_id" ]; then
                log_found=1
                reg_pass "失败任务生成执行日志（logId=$log_id）"
                break
            fi
            sleep 1
        done
        [ "$log_found" -eq 1 ] || reg_fail "30 秒内未查询到执行日志：$logs"

        trigger_count=0
        triggers="[]"
        for _ in $(seq 1 40); do
            triggers="$(reg_get "/api/ai/agent/triggers?source=job&sourceRef=$job_id")"
            trigger_count="$(printf '%s' "$triggers" | jq -r 'if type == "array" then length else 0 end' 2>/dev/null || echo 0)"
            if [ "$trigger_count" -gt 0 ] 2>/dev/null; then
                break
            fi
            sleep 1
        done
        if [ "$trigger_count" -gt 0 ] 2>/dev/null; then
            reg_pass "任务失败生成触发记录"
            reg_expect_jq "触发事件为 JOB_FAILED" '.[0].event == "JOB_FAILED"' "$triggers"
            reg_expect_jq "触发主体为 iboot-job" '.[0].principalType == "service" and .[0].principalId == "iboot-job"' "$triggers"
            reg_expect_jq "触发绑定 AI 运行" '.[0].runId != null' "$triggers"

            analysis_status=""
            for _ in $(seq 1 60); do
                triggers="$(reg_get "/api/ai/agent/triggers?source=job&sourceRef=$job_id")"
                analysis_status="$(printf '%s' "$triggers" | jq -r '.[0].status // empty' 2>/dev/null || true)"
                case "$analysis_status" in
                    COMPLETED|FAILED|REJECTED|EXPIRED) break ;;
                esac
                sleep 1
            done
            [ "$analysis_status" = "COMPLETED" ] \
                && reg_pass "任务失败分析完成" \
                || reg_fail "任务失败分析未完成（status=${analysis_status:-未知}）"
            reg_expect_jq "分析结果非空" '.[0].resultText != null and .[0].resultText != ""' "$triggers"
        else
            reg_fail "40 秒内未查询到 JOB_FAILED 触发记录：$triggers"
        fi

        # 冷却期内再次执行不应新增触发。
        reg_post "/api/job/$job_id/run" '{}' >/dev/null || true
        sleep 3
        after="$(reg_get "/api/ai/agent/triggers?source=job&sourceRef=$job_id")"
        after_count="$(printf '%s' "$after" | jq -r 'if type == "array" then length else 0 end' 2>/dev/null || echo 0)"
        [ "$after_count" = "$trigger_count" ] \
            && reg_pass "冷却期内不重复触发" \
            || reg_fail "冷却期后触发数量从 $trigger_count 变为 $after_count"

        reg_expect_ok "手动分析仍可用" "$(reg_post "/api/job/$job_id/analyze" '{}')"
    fi
fi

printf '\n结果：%d 通过，%d 失败\n' "$REG_PASSED" "$REG_FAILED"
[ "$REG_FAILED" -eq 0 ]
