#!/usr/bin/env bash
# MCP 客户端回归：服务登记、工具发现、只读调用、写确认、停服隔离。
#
# 前置：本地 dev-init.sh 环境已启动；AI 服务与模型可用。
# 环境变量：REG_MCP_PORT（默认 18765）、REG_MCP_NAME（默认 regress-mcp）。
# 脚本启动 scripts/regress/fake-mcp-server.py，并在结束时清理服务与智能体。

set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$HERE/../.." && pwd)"
# shellcheck source=lib.sh
. "$HERE/lib.sh"

AI_BASE="${REG_AI_BASE}/iboot/ai"
MCP_BASE="${REG_MCP_BASE:-${AI_BASE}/mcp/servers}"
AGENT_BASE="${REG_AGENT_BASE:-${AI_BASE}/agent}"
FAKE_PORT="${REG_MCP_PORT:-18765}"
SERVER_NAME="${REG_MCP_NAME:-regress-mcp}"
AGENT_NAME="regress-mcp-agent"
FAKE_LOG="$(mktemp)"
FAKE_PID=""
SERVER_ID=""
AGENT_ID=""
BODY="$(mktemp)"

cleanup() {
    if [ -n "$SERVER_ID" ]; then
        reg_curl -X DELETE -H "Authorization: Bearer ${REG_TOKEN:-}" "$MCP_BASE/$SERVER_ID" >/dev/null 2>&1 || true
    fi
    if [ -n "$AGENT_ID" ]; then
        reg_curl -X DELETE -H "Authorization: Bearer ${REG_TOKEN:-}" "$AGENT_BASE/agents/$AGENT_ID" >/dev/null 2>&1 || true
    fi
    if [ -n "$FAKE_PID" ]; then
        kill "$FAKE_PID" >/dev/null 2>&1 || true
        wait "$FAKE_PID" 2>/dev/null || true
    fi
    rm -f "$BODY" "$FAKE_LOG"
}
trap cleanup EXIT

ai() {
    reg_curl -H "Authorization: Bearer $REG_TOKEN" -H 'Content-Type: application/json' "$@"
}

ai_json() {
    ai "$@" | jq -c '.'
}

reg_log "== 0. 登录与准备假 MCP 服务 =="
reg_login || exit 3
reg_pass "管理员登录成功"

python3 "$HERE/fake-mcp-server.py" --port "$FAKE_PORT" >"$FAKE_LOG" 2>&1 &
FAKE_PID=$!
for _ in $(seq 1 30); do
    if curl -sf "http://127.0.0.1:$FAKE_PORT/health" >/dev/null 2>&1; then
        break
    fi
    sleep 0.2
done
if ! curl -sf "http://127.0.0.1:$FAKE_PORT/health" >/dev/null 2>&1; then
    reg_die "假 MCP 服务启动失败：$(cat "$FAKE_LOG")"
fi
reg_pass "假 MCP 服务已启动：http://127.0.0.1:$FAKE_PORT"

# 清理历史记录，保证可重复执行。
old_server=$(ai -X GET "$MCP_BASE" | jq -r --arg n "$SERVER_NAME" '[.[] | select(.name == $n)] | .[0].id // empty')
if [ -n "$old_server" ]; then
    ai -X DELETE "$MCP_BASE/$old_server" >/dev/null
fi
old_agent=$(ai -X GET "$AGENT_BASE/agents?all=true" | jq -r --arg n "$AGENT_NAME" '[.[] | select(.name == $n)] | .[0].id // empty')
if [ -n "$old_agent" ]; then
    ai -X DELETE "$AGENT_BASE/agents/$old_agent" >/dev/null
fi

reg_log "== 1. 登记与刷新 =="
payload=$(jq -n --arg name "$SERVER_NAME" --arg url "http://127.0.0.1:$FAKE_PORT/sse" '{
    name: $name, url: $url, transport: "SSE", enabled: true,
    headers: {"X-Regress": "mcp"}, authHeaderName: null, authEnvVar: null, authPrefix: null,
    allowedTools: ["echo", "write_note"], readOnlyTools: ["echo"], requestTimeoutSeconds: 10
}')
created=$(ai -X POST "$MCP_BASE" -d "$payload")
reg_expect_jq "登记 MCP 服务并发现两个工具" '.toolCount == 2 and .lastError == null' "$created"
reg_expect_jq "响应不包含令牌字段" 'has("token") == false and has("authToken") == false' "$created"
SERVER_ID=$(printf '%s' "$created" | jq -r '.id // empty')
[ -n "$SERVER_ID" ] || reg_die "创建 MCP 服务未返回 ID：$created"

refreshed=$(ai -X POST "$MCP_BASE/$SERVER_ID/refresh")
reg_expect_jq "刷新后仍有两个工具" '.toolCount == 2 and .lastError == null' "$refreshed"

tools=$(ai "$AGENT_BASE/tools")
reg_expect_jq "智能体工具清单包含 echo" \
    "[.[] | select(.name == \"mcp__${SERVER_NAME}__echo\")] | length == 1" "$tools"
reg_expect_jq "智能体工具清单包含 write_note" \
    "[.[] | select(.name == \"mcp__${SERVER_NAME}__write_note\")] | length == 1" "$tools"

reg_log "== 2. 创建只使用 MCP 工具的智能体 =="
agent_payload=$(jq -n --arg name "$AGENT_NAME" --arg echo "mcp__${SERVER_NAME}__echo" \
    --arg write "mcp__${SERVER_NAME}__write_note" '{
    name: $name,
    description: "MCP 回归智能体",
    systemPrompt: ("你只能使用工具。用户要求调用 " + $echo + " 时立即调用它，参数 text 使用用户给出的值；"
        + "用户要求调用 " + $write + " 时立即调用它。不要解释，不要跳过工具调用。"),
    toolAllowlist: [$echo, $write],
    enabled: true
}')
agent_created=$(ai -X POST "$AGENT_BASE/agents" -d "$agent_payload")
AGENT_ID=$(printf '%s' "$agent_created" | jq -r '.id // empty')
[ -n "$AGENT_ID" ] || reg_die "创建智能体失败：$agent_created"
reg_pass "回归智能体 ID：$AGENT_ID"

stream_agent() {
    ai -N --max-time 90 -X POST "$AGENT_BASE/chat/stream" \
        -d "$(jq -n --arg content "$1" --argjson agent "$AGENT_ID" \
            '{agentId: $agent, content: $content}')"
}

reg_log "== 3. 只读调用（显式只读工具） =="
read_stream=$(stream_agent "请调用工具 mcp__${SERVER_NAME}__echo，text=hello，然后告诉我结果。")
if printf '%s' "$read_stream" | grep -q "mcp__${SERVER_NAME}__echo"; then
    reg_pass "只读工具被调用"
else
    reg_fail "只读工具未被调用（模型未选择工具或请求失败）"
fi
if [ "$(curl -s "http://127.0.0.1:$FAKE_PORT/writes" | jq 'length')" = "0" ]; then
    reg_pass "只读调用没有产生写记录"
else
    reg_fail "只读调用产生了写记录"
fi

reg_log "== 4. 写工具待确认与确认执行 =="
write_stream=$(stream_agent "请调用工具 mcp__${SERVER_NAME}__write_note，text=hello-note。")
pending_data=$(printf '%s' "$write_stream" | awk '/^event: ?pending_approval/{getline; sub(/^data: ?/, ""); print; exit}')
if [ -z "$pending_data" ]; then
    reg_fail "写工具未进入待确认（模型未调用或直接返回）"
else
    run_id=$(printf '%s' "$pending_data" | jq -r '.runId // empty')
    tool_name=$(printf '%s' "$pending_data" | jq -r '.tool // empty')
    if [ "$tool_name" = "mcp__${SERVER_NAME}__write_note" ]; then
        reg_pass "写工具停在待确认：$tool_name"
    else
        reg_fail "待确认工具名不符：$tool_name"
    fi
    if [ "$(curl -s "http://127.0.0.1:$FAKE_PORT/writes" | jq 'length')" = "0" ]; then
        reg_pass "确认前没有调用 MCP 写工具"
    else
        reg_fail "确认前已经产生写记录"
    fi
    confirmed=$(ai -X POST "$AGENT_BASE/runs/$run_id/confirm" -d '{"approve":true}')
    if printf '%s' "$confirmed" | jq -e '.status == "COMPLETED"' >/dev/null 2>&1; then
        reg_pass "确认后写工具执行完成"
    else
        reg_fail "确认执行失败：$confirmed"
    fi
    if [ "$(curl -s "http://127.0.0.1:$FAKE_PORT/writes" | jq 'length')" = "1" ]; then
        reg_pass "MCP 服务收到一次写调用"
    else
        reg_fail "MCP 服务未收到预期的写调用"
    fi
fi

reg_log "== 5. 停服隔离与恢复 =="
kill "$FAKE_PID" >/dev/null 2>&1 || true
wait "$FAKE_PID" 2>/dev/null || true
FAKE_PID=""
down=$(ai -X POST "$MCP_BASE/$SERVER_ID/refresh")
reg_expect_jq "停服后刷新记录错误" '.lastError != null' "$down"
tools_after=$(ai "$AGENT_BASE/tools")
reg_expect_jq "停服后 MCP 工具被注销" \
    "[.[] | select(.name | startswith(\"mcp__${SERVER_NAME}__\"))] | length == 0" "$tools_after"
reg_expect_jq "本地工具仍然可用" "[.[] | select(.name == \"query_users\")] | length == 1" "$tools_after"

reg_log "== 6. 清理 =="
ai -X DELETE "$AGENT_BASE/agents/$AGENT_ID" >/dev/null
AGENT_ID=""
ai -X DELETE "$MCP_BASE/$SERVER_ID" >/dev/null
SERVER_ID=""
reg_pass "回归服务与智能体已删除"

reg_summary
