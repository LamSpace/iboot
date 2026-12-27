#!/usr/bin/env bash
# 开发者 CLI 端到端回归。
#
# 覆盖：浏览器授权码登录、user list 与网关数据一致、数据范围、403 退出码、
# 运维写命令（任务/备份/在线强退）、context 增删、--dry-run、logout 撤销与凭据权限、
# 多客户端会话（同一用户门户与 CLI 同时在线互不驱逐、在线列表客户端类型、按用户去重计数、
# 按会话强退与 CLI 登出隔离），以及个人访问令牌（签发、标准输入注入、在线名单隔离、撤销、
# PAT 不能管理 PAT、用户停用后失效与重新启用不恢复）。
#
# 前置：九个业务服务与网关已启动；CLI jar 已构建（mvn -pl iboot-cli package）。
# 环境变量：REG_BASE、REG_GATEWAY、REG_USER、REG_PASS、REG_CACERT、IBOOT_CLI。
# Docker 全量部署时公开来源为 https://localhost，需设置
# REG_BASE/REG_GATEWAY/REG_AUTH_BASE=https://localhost 与
# REG_OIDC_REDIRECT=https://localhost/callback；宿主机开发默认
# https://localhost:5173 与 https://localhost:5173/callback。

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
# shellcheck source=lib.sh
. "$HERE/lib.sh"

REG_GATEWAY="${REG_GATEWAY:-https://localhost:5173}"
CLI="${IBOOT_CLI:-$ROOT/bin/iboot}"
CLI_CONFIG_DIR="$(mktemp -d)"
CONFIG_TEST_DIR="$(mktemp -d)"
MULTI_CONFIG_DIR=""
MULTI_COOKIE_JAR=""
MULTI_LOGIN_LOG=""
REG_CLI_ROLE_ID=""
REG_CLI_USER_ID=""
REG_CLI_JOB_ID=""
CLI_COOKIE_JAR="$CLI_CONFIG_DIR/cookies.jar"
CLI_LOGIN_LOG="$CLI_CONFIG_DIR/login.log"
USER_NAME="regress_cli"
USER_PASS="Regress123"
ROLE_CODE="ROLE_CLI_TEST"

export IBOOT_CONFIG_DIR="$CLI_CONFIG_DIR"

# CLI 使用与回归相同的本地 CA；REG_CACERT 指向 docker/certs/ca/rootCA.pem。
if [ -n "${REG_CACERT:-}" ] && [ -z "${IBOOT_CLI_TRUSTSTORE:-}" ] \
    && [ -f "$(dirname "$REG_CACERT")/../truststore.p12" ]; then
    export IBOOT_CLI_TRUSTSTORE="$(cd "$(dirname "$REG_CACERT")/.." && pwd)/truststore.p12"
fi

cleanup() {
    reg_login >/dev/null 2>&1 || true
    if [ -n "$REG_CLI_JOB_ID" ]; then
        reg_curl -X DELETE -H "Authorization: Bearer $REG_TOKEN" \
            "$REG_GATEWAY/api/job/$REG_CLI_JOB_ID" >/dev/null 2>&1 || true
    fi
    if [ -n "$REG_CLI_USER_ID" ]; then reg_del "/api/user/$REG_CLI_USER_ID" >/dev/null 2>&1 || true; fi
    if [ -n "$REG_CLI_ROLE_ID" ]; then reg_del "/api/role/$REG_CLI_ROLE_ID" >/dev/null 2>&1 || true; fi
    rm -rf "$CLI_CONFIG_DIR" "$CONFIG_TEST_DIR"
    if [ -n "$MULTI_CONFIG_DIR" ]; then rm -rf "$MULTI_CONFIG_DIR"; fi
}
trap cleanup EXIT

[ -f "$CLI" ] || reg_die "找不到 CLI：$CLI；请先执行 mvn -pl iboot-cli package"

# 执行 CLI；源码检出未保留可执行位时回退到 bash。
cli_exec() {
    if [ -x "$CLI" ]; then
        "$CLI" "$@"
    else
        bash "$CLI" "$@"
    fi
}

# 在指定配置目录下启动 CLI 登录，等待它打印授权地址后，用 curl 完成授权码流程。
#
# @param $1 CLI 配置目录
# @param $2 cookie 罐路径
# @param $3 登录日志路径
# @param $4 用户名
# @param $5 密码
cli_login_in() {
    local cfg_dir="$1" cookie_jar="$2" log_file="$3" user="$4" pass="$5" url="" pid
    : > "$log_file"
    IBOOT_CONFIG_DIR="$cfg_dir" cli_exec login --no-browser >"$log_file" 2>&1 &
    pid=$!
    for _ in $(seq 1 100); do
        url="$(sed -n 's/^\(http[^ ]*\)$/\1/p' "$log_file" | head -1)"
        [ -n "$url" ] && break
        sleep 0.1
    done
    if [ -z "$url" ]; then
        kill "$pid" 2>/dev/null || true
        wait "$pid" 2>/dev/null || true
        reg_die "CLI 未输出授权地址：$(cat "$log_file")"
    fi
    rm -f "$cookie_jar"
    reg_curl -c "$cookie_jar" -b "$cookie_jar" -o /dev/null "$url" \
        || { kill "$pid" 2>/dev/null || true; reg_die "授权请求失败"; }
    reg_curl -c "$cookie_jar" -b "$cookie_jar" -o /dev/null -X POST \
        --data-urlencode "username=$user" --data-urlencode "password=$pass" \
        "$REG_GATEWAY/login" \
        || { kill "$pid" 2>/dev/null || true; reg_die "提交登录表单失败"; }
    reg_curl -c "$cookie_jar" -b "$cookie_jar" -L -o /dev/null "$url" \
        || { kill "$pid" 2>/dev/null || true; reg_die "回调 CLI 失败"; }
    wait "$pid" || reg_die "CLI 登录失败：$(cat "$log_file")"
}

# 在默认开发配置目录下完成 CLI 登录。
#
# @param $1 用户名
# @param $2 密码
cli_login() {
    cli_login_in "$CLI_CONFIG_DIR" "$CLI_COOKIE_JAR" "$CLI_LOGIN_LOG" "$1" "$2"
}

# 运行 CLI 并返回退出码。
#
# @param $@ CLI 参数
cli_run() {
    local errexit=0
    case $- in *e*) errexit=1 ;; esac
    set +e
    CLI_OUTPUT="$(cli_exec "$@" 2>&1)"
    CLI_STATUS=$?
    if [ "$errexit" -eq 1 ]; then set -e; else set +e; fi
    printf '%s\n' "$CLI_OUTPUT"
    return "$CLI_STATUS"
}

reg_log "== 准备：管理员登录与受限用户 =="
reg_login

roles="$(reg_get /api/role/all)"
REG_CLI_ROLE_ID="$(printf '%s' "$roles" | jq -r --arg c "$ROLE_CODE" '.data[]? | select(.roleCode == $c) | .id' | head -1)"
if [ -z "$REG_CLI_ROLE_ID" ]; then
    created="$(reg_post /api/role "{\"roleCode\":\"$ROLE_CODE\",\"roleName\":\"回归 CLI 角色\",\"orderNum\":95,\"dataScope\":5,\"status\":1,\"menuIds\":[100]}")"
    REG_CLI_ROLE_ID="$(printf '%s' "$created" | jq -r '.data.id // empty')"
    [ -n "$REG_CLI_ROLE_ID" ] || reg_die "创建 CLI 角色失败：$created"
fi
users="$(reg_get "/api/user/list?pageNum=1&pageSize=100&username=$USER_NAME")"
REG_CLI_USER_ID="$(printf '%s' "$users" | jq -r --arg u "$USER_NAME" '.data.data[]? | select(.username == $u) | .id' | head -1)"
if [ -z "$REG_CLI_USER_ID" ]; then
    created="$(reg_post /api/user "{\"username\":\"$USER_NAME\",\"password\":\"$USER_PASS\",\"nickname\":\"回归 CLI 用户\",\"deptId\":1,\"roleIds\":[$REG_CLI_ROLE_ID],\"status\":1}")"
    REG_CLI_USER_ID="$(printf '%s' "$created" | jq -r '.data.id // empty')"
    [ -n "$REG_CLI_USER_ID" ] || reg_die "创建 CLI 用户失败：$created"
fi
reg_pass "受限用户已就绪（id=$REG_CLI_USER_ID，数据范围=仅本人，权限 user:list）"

reg_log "== CLI 登录 =="
# 覆盖默认 dev context，使凭据文件继续使用 dev 键（后续用例直接读写该键）。
cli_exec config add dev --base-url "$REG_GATEWAY" --issuer "${REG_AUTH_BASE:-$REG_GATEWAY}" --use \
    >/dev/null || reg_die "CLI context 初始化失败"
cli_login "$REG_USER" "$REG_PASS"
reg_pass "浏览器授权码登录完成"

if [ "$(stat -c '%a' "$CLI_CONFIG_DIR/credentials.json" 2>/dev/null || echo '')" = "600" ]; then
    reg_pass "凭据文件权限为 0600"
else
    reg_fail "凭据文件权限不是 0600"
fi

reg_log "== 只读查询与解包 =="
cli_json="$(cli_run user list --json --size 5)" || reg_fail "CLI user list 失败"
api_json="$(reg_get "/api/user/list?pageNum=1&pageSize=5")"
# Web 端与 CLI 对 LocalDateTime 的序列化不同（ISO 字符串 / 六元数组），
# 比较业务字段而不比较日期表示。
cli_projection="$(printf '%s' "$cli_json" | jq -S \
    '{total: (.total // 0), users: [.data[]? | {id, username, status}]}')"
api_projection="$(printf '%s' "$api_json" | jq -S \
    '{total: (.data.total // 0), users: [.data.data[]? | {id, username, status}]}')"
if [ "$cli_projection" = "$api_projection" ]; then
    reg_pass "CLI user list --json 与网关业务数据一致"
else
    reg_fail "CLI user list --json 与网关数据不一致（CLI=$cli_projection API=$api_projection）"
fi

cli_run user list >/dev/null || reg_fail "CLI 默认表格输出失败"
reg_pass "CLI 默认表格输出可用"

# 公共客户端不签发刷新令牌：破坏 access token 后应得到认证失效退出码，
# 而不是尝试续期；验证后恢复原始凭据继续后续用例。
credentials="$CLI_CONFIG_DIR/credentials.json"
backup="$credentials.bak"
cp -p "$credentials" "$backup"
jq '.dev.accessToken = "invalid-token"' "$credentials" > "$credentials.tmp"
chmod 600 "$credentials.tmp"
mv "$credentials.tmp" "$credentials"
set +e
cli_run user list --json --size 1 >/dev/null
invalid_status=$?
set -e
if [ "$invalid_status" -eq 3 ]; then
    reg_pass "无刷新令牌的 401 以认证失效退出"
else
    reg_fail "无刷新令牌的 401 退出码为 $invalid_status，期望 3"
fi
mv "$backup" "$credentials"

reg_log "== 运维写命令：任务 =="
job_body='{"jobName":"CLI回归任务","jobGroup":"DEFAULT","invokeTarget":"sampleTask.noParams","cronExpression":"0 0 3 * * ?","status":0,"remark":"CLI regress"}'
job_created="$(reg_curl -X POST -H "Authorization: Bearer $REG_TOKEN" -H 'Content-Type: application/json' \
    -d "$job_body" "$REG_GATEWAY/api/job" | reg_unwrap)"
REG_CLI_JOB_ID="$(printf '%s' "$job_created" | jq -r '.data.id // empty')"
[ -n "$REG_CLI_JOB_ID" ] || reg_die "创建 CLI 回归任务失败：$job_created"
cli_run job run "$REG_CLI_JOB_ID" --dry-run >/dev/null || reg_fail "job run --dry-run 失败"
cli_run job run "$REG_CLI_JOB_ID" --yes >/dev/null || reg_fail "job run --yes 失败"
cli_run job run "$REG_CLI_JOB_ID" --wait --yes >/dev/null || reg_fail "job run --wait 失败"
reg_pass "job run --wait 等待本次执行成功"
job_log_found=0
for _ in $(seq 1 15); do
    job_logs="$(cli_run job logs --job-id "$REG_CLI_JOB_ID" --json --size 10)"
    if printf '%s' "$job_logs" | jq -e --arg id "$REG_CLI_JOB_ID" \
        '[.data[]? | select((.jobId|tostring)==$id)] | length > 0' >/dev/null 2>&1; then
        job_log_found=1
        break
    fi
    sleep 1
done
if [ "$job_log_found" -eq 1 ]; then
    reg_pass "job run 后可按 job-id 查到执行日志"
else
    reg_fail "job logs --job-id 未查到执行日志"
fi
reg_curl -X DELETE -H "Authorization: Bearer $REG_TOKEN" \
    "$REG_GATEWAY/api/job/$REG_CLI_JOB_ID" >/dev/null || true
REG_CLI_JOB_ID=""
job_audit_found=0
for _ in $(seq 1 10); do
    audit_logs="$(cli_run log operate --json --size 50)"
    if printf '%s' "$audit_logs" | jq -e \
        '[.data[]? | select((.operUrl // "") | contains("/api/job/"))] | length > 0' >/dev/null 2>&1; then
        job_audit_found=1
        break
    fi
    sleep 1
done
if [ "$job_audit_found" -eq 1 ]; then
    reg_pass "任务写操作进入操作日志"
else
    reg_fail "操作日志未找到任务写操作"
fi

reg_log "== 运维写命令：备份 =="
set +e
backup_output="$(cli_run backup trigger --wait --json --yes --timeout 120 --interval 2)"
backup_code=$?
set -e
if [ "$backup_code" -eq 6 ] && printf '%s' "$backup_output" | grep -q "备份功能未启用"; then
    reg_pass "备份禁用映射为业务错误"
elif [ "$backup_code" -eq 0 ] && printf '%s' "$backup_output" | jq -e '.status == "SUCCESS"' >/dev/null 2>&1; then
    reg_pass "备份触发并等待到 SUCCESS"
else
    reg_fail "备份触发/等待失败（exit=$backup_code, output=$(printf '%s' "$backup_output" | head -c 200)）"
fi

reg_log "== context 增删 =="
config_cli() {
    IBOOT_CONFIG_DIR="$CONFIG_TEST_DIR" cli_exec "$@"
}
config_cli config add staging --base-url https://staging.example.com --use >/dev/null \
    || reg_fail "config add 失败"
config_json="$(config_cli config list --json)"
if printf '%s' "$config_json" | jq -e '.[]? | select(.name=="staging")' >/dev/null 2>&1; then
    reg_pass "config add 写入新 context"
else
    reg_fail "config add 后列表中没有新 context"
fi
set +e
config_cli config remove staging >/dev/null 2>&1
remove_current_status=$?
set -e
if [ "$remove_current_status" -eq 2 ]; then
    reg_pass "拒绝删除当前 context"
else
    reg_fail "删除当前 context 退出码为 $remove_current_status，期望 2"
fi
config_cli config use dev >/dev/null || reg_fail "config use dev 失败"
config_cli config remove staging >/dev/null || reg_fail "config remove 非当前 context 失败"
reg_pass "非当前 context 删除成功"

reg_log "== 数据范围与越权 =="
reg_login "$USER_NAME" "$USER_PASS"
scope_json="$(IBOOT_TOKEN="$REG_TOKEN" "$CLI" user list --json --size 10 2>/dev/null)" || reg_fail "受限用户 CLI 查询失败"
if printf '%s' "$scope_json" | jq -e '(.total // 0) <= 1' >/dev/null 2>&1; then
    reg_pass "受限用户只看到本人数据"
else
    reg_fail "受限用户数据范围未生效：$scope_json"
fi

set +e
IBOOT_TOKEN="$REG_TOKEN" "$CLI" backup list --json >/dev/null 2>&1
denied_status=$?
set -e
if [ "$denied_status" -eq 4 ]; then
    reg_pass "无备份权限时退出码为 4（越权）"
else
    reg_fail "无备份权限时退出码为 $denied_status，期望 4"
fi

reg_log "== 在线会话强退 =="
reg_login "$USER_NAME" "$USER_PASS"
restricted_token="$REG_TOKEN"
online_list="$(cli_run online list --json --size 100)"
token_id="$(printf '%s' "$online_list" | jq -r --arg u "$USER_NAME" \
    '.data[]? | select(.username==$u) | .tokenId' | head -1)"
if [ -n "$token_id" ]; then
    cli_run online kick "$token_id" --yes >/dev/null || reg_fail "online kick 失败"
    kicked_status="$(reg_curl -o /dev/null -w '%{http_code}' \
        -H "Authorization: Bearer $restricted_token" \
        "$REG_GATEWAY/api/user/list?pageNum=1&pageSize=1")"
    if [ "$kicked_status" = "401" ]; then
        reg_pass "online kick 后受限用户令牌被拒绝"
    else
        reg_fail "online kick 后受限用户令牌仍可用（HTTP $kicked_status）"
    fi
    online_audit_found=0
    for _ in $(seq 1 10); do
        online_audit="$(cli_run log operate --json --size 50)"
        if printf '%s' "$online_audit" | jq -e \
            '[.data[]? | select((.operUrl // "") | contains("/api/online/"))] | length > 0' >/dev/null 2>&1; then
            online_audit_found=1
            break
        fi
        sleep 1
    done
    if [ "$online_audit_found" -eq 1 ]; then
        reg_pass "在线强退进入操作日志"
    else
        reg_fail "操作日志未找到在线强退记录"
    fi
else
    reg_fail "在线列表未找到受限用户会话"
fi

reg_log "== 多客户端会话（门户与 CLI 独立） =="
MULTI_CONFIG_DIR="$(mktemp -d)"
MULTI_COOKIE_JAR="$MULTI_CONFIG_DIR/cookies.jar"
MULTI_LOGIN_LOG="$MULTI_CONFIG_DIR/login.log"
IBOOT_CONFIG_DIR="$MULTI_CONFIG_DIR" cli_exec config add dev --base-url "$REG_GATEWAY" \
    --issuer "${REG_AUTH_BASE:-$REG_GATEWAY}" --use >/dev/null \
    || reg_die "多客户端 CLI context 初始化失败"
multi_cli() { IBOOT_CONFIG_DIR="$MULTI_CONFIG_DIR" cli_exec "$@"; }
multi_cli_login() {
    cli_login_in "$MULTI_CONFIG_DIR" "$MULTI_COOKIE_JAR" "$MULTI_LOGIN_LOG" "$1" "$2"
}

admin_cli_token="$(jq -r '.dev.accessToken // empty' "$CLI_CONFIG_DIR/credentials.json")"
[ -n "$admin_cli_token" ] || reg_die "无法读取管理员 CLI 访问令牌"
stale_online="$(cli_run online list --json --size 100)"
stale_ids="$(printf '%s' "$stale_online" | jq -r --arg u "$USER_NAME" \
    '.data[]? | select(.username==$u) | .tokenId')"
for stale_id in $stale_ids; do
    cli_run online kick "$stale_id" --yes >/dev/null 2>&1 || true
done

reg_login "$USER_NAME" "$USER_PASS"
web_token="$REG_TOKEN"
multi_cli_login "$USER_NAME" "$USER_PASS"
cli_token="$(jq -r '.dev.accessToken // empty' "$MULTI_CONFIG_DIR/credentials.json")"
[ -n "$cli_token" ] || reg_die "无法读取受限用户 CLI 凭据中的访问令牌"
reg_pass "同一用户门户与 CLI 同时登录完成"

portal_status="$(reg_curl -o /dev/null -w '%{http_code}' \
    -H "Authorization: Bearer $web_token" \
    "$REG_GATEWAY/api/user/list?pageNum=1&pageSize=1")"
if [ "$portal_status" = "200" ]; then
    reg_pass "CLI 登录不驱逐门户会话"
else
    reg_fail "CLI 登录后门户会话不可用（HTTP $portal_status）"
fi
cli_status="$(reg_curl -o /dev/null -w '%{http_code}' \
    -H "Authorization: Bearer $cli_token" \
    "$REG_GATEWAY/api/user/list?pageNum=1&pageSize=1")"
if [ "$cli_status" = "200" ]; then
    reg_pass "CLI 会话令牌可用"
else
    reg_fail "CLI 会话令牌不可用（HTTP $cli_status）"
fi

multi_pat_json="$(IBOOT_TOKEN="$web_token" cli_exec token create regress-multi --expires-days 1 --yes --json)" \
    || reg_fail "多客户端回归签发 PAT 失败"
multi_pat="$(printf '%s' "$multi_pat_json" | jq -r '.token // empty')"
multi_pat_id="$(printf '%s' "$multi_pat_json" | jq -r '.id // empty')"

online_multi="$(cli_run online list --json --size 100)"
user_types="$(printf '%s' "$online_multi" | jq -r --arg u "$USER_NAME" \
    '[.data[]? | select(.username==$u) | .clientType] | sort | join(",")')"
if [ "$user_types" = "cli,web" ]; then
    reg_pass "在线列表区分 web 与 cli 客户端类型"
else
    reg_fail "在线列表客户端类型不符合预期：$user_types"
fi
if printf '%s' "$online_multi" | jq -e --arg u "$USER_NAME" \
    '[.data[]? | select(.username==$u)] | length == 2' >/dev/null 2>&1; then
    reg_pass "在线列表返回同一用户两条不同客户端类型会话"
else
    reg_fail "在线列表未返回同一用户两条会话"
fi
online_distinct="$(printf '%s' "$online_multi" | jq -r \
    '[.data[]? | select(.userId != null) | .userId] | unique | length')"
online_count="$(reg_curl -H "Authorization: Bearer $admin_cli_token" \
    "$REG_GATEWAY/api/online/count" | reg_unwrap | jq -r '.data // 0')"
if [ -n "$online_count" ] && [ "$online_count" = "$online_distinct" ]; then
    reg_pass "在线用户总数按 userId 去重（同一用户多客户端会话计为 1）"
else
    reg_fail "在线用户总数未按用户去重（count=$online_count, distinct=$online_distinct）"
fi
if [ -n "$multi_pat" ]; then
    if IBOOT_TOKEN="$multi_pat" cli_exec user list --json --size 1 >/dev/null 2>&1; then
        reg_pass "同一用户 PAT 可调用只读接口"
    else
        reg_fail "同一用户 PAT 调用只读接口失败"
    fi
else
    reg_fail "多客户端回归 PAT 未返回明文"
fi

cli_token_id="$(printf '%s' "$online_multi" | jq -r --arg u "$USER_NAME" \
    '[.data[]? | select(.username==$u and .clientType=="cli")][0].tokenId // empty')"
if [ -n "$cli_token_id" ]; then
    cli_run online kick "$cli_token_id" --yes >/dev/null || reg_fail "强退 CLI 会话失败"
    cli_kicked_status="$(reg_curl -o /dev/null -w '%{http_code}' \
        -H "Authorization: Bearer $cli_token" \
        "$REG_GATEWAY/api/user/list?pageNum=1&pageSize=1")"
    if [ "$cli_kicked_status" = "401" ]; then
        reg_pass "强退 CLI 会话后 CLI 令牌被拒绝"
    else
        reg_fail "强退 CLI 会话后 CLI 令牌仍可用（HTTP $cli_kicked_status）"
    fi
    portal_after_kick="$(reg_curl -o /dev/null -w '%{http_code}' \
        -H "Authorization: Bearer $web_token" \
        "$REG_GATEWAY/api/user/list?pageNum=1&pageSize=1")"
    if [ "$portal_after_kick" = "200" ]; then
        reg_pass "强退 CLI 会话不影响门户会话"
    else
        reg_fail "强退 CLI 后门户会话不可用（HTTP $portal_after_kick）"
    fi
    if [ -n "$multi_pat" ] && IBOOT_TOKEN="$multi_pat" cli_exec user list --json --size 1 >/dev/null 2>&1; then
        reg_pass "强退会话不影响同一用户 PAT"
    else
        reg_fail "强退会话影响了同一用户 PAT"
    fi
else
    reg_fail "在线列表未找到 CLI 会话"
fi

multi_cli_login "$USER_NAME" "$USER_PASS"
cli_token_logout="$(jq -r '.dev.accessToken // empty' "$MULTI_CONFIG_DIR/credentials.json")"
multi_cli logout >/dev/null || reg_fail "CLI logout 失败"
cli_logout_status="$(reg_curl -o /dev/null -w '%{http_code}' \
    -H "Authorization: Bearer $cli_token_logout" \
    "$REG_GATEWAY/api/user/list?pageNum=1&pageSize=1")"
portal_after_logout="$(reg_curl -o /dev/null -w '%{http_code}' \
    -H "Authorization: Bearer $web_token" \
    "$REG_GATEWAY/api/user/list?pageNum=1&pageSize=1")"
if [ "$cli_logout_status" = "401" ] && [ "$portal_after_logout" = "200" ]; then
    reg_pass "CLI 登出只清理 CLI 会话，门户保持可用"
else
    reg_fail "CLI 登出隔离异常（CLI=$cli_logout_status, 门户=$portal_after_logout）"
fi
if [ -n "$multi_pat_id" ]; then
    IBOOT_TOKEN="$web_token" cli_exec token revoke "$multi_pat_id" --yes >/dev/null 2>&1 || true
fi

reg_log "== 个人访问令牌 =="
reg_login
online_before="$(reg_curl -H "Authorization: Bearer $REG_TOKEN" \
    "$REG_GATEWAY/api/online/count" | reg_unwrap | jq -r '.data // 0')"
pat_json="$(cli_run token create regress-pat --expires-days 1 --yes --json)" \
    || reg_fail "token create 失败"
pat_token="$(printf '%s' "$pat_json" | jq -r '.token // empty')"
pat_id="$(printf '%s' "$pat_json" | jq -r '.id // empty')"
if [ -n "$pat_token" ] && [ -n "$pat_id" ]; then
    reg_pass "签发 PAT 并返回一次明文"
else
    reg_fail "签发 PAT 未返回明文或 ID：$(printf '%s' "$pat_json" | head -c 200)"
fi

pat_list="$(cli_run token list --json)"
if printf '%s' "$pat_list" | grep -Fq "$pat_token"; then
    reg_fail "token list 返回了令牌明文"
else
    reg_pass "token list 只返回元数据"
fi

all_json="$(cli_run user list --all --json --size 5)"
all_total="$(printf '%s' "$all_json" | jq -r '.total // -1')"
all_count="$(printf '%s' "$all_json" | jq -r '[.data[]?] | length')"
if [ "$all_total" = "$all_count" ] && [ "$all_total" -gt 0 ]; then
    reg_pass "--all 合并结果与 total 一致"
else
    reg_fail "--all 结果不一致（total=$all_total, count=$all_count）"
fi

scoped_json="$(cli_run token create regress-scoped --expires-days 1 --scope user:list --yes --json)"
scoped_token="$(printf '%s' "$scoped_json" | jq -r '.token // empty')"
scoped_id="$(printf '%s' "$scoped_json" | jq -r '.id // empty')"
if [ -n "$scoped_token" ]; then
    if IBOOT_TOKEN="$scoped_token" cli_exec user list --json --size 1 >/dev/null 2>&1; then
        reg_pass "受限 scope 的 PAT 可调用允许接口"
    else
        reg_fail "受限 scope 的 PAT 调用允许接口失败"
    fi
    set +e
    IBOOT_TOKEN="$scoped_token" cli_exec backup list --json >/dev/null 2>&1
    scoped_denied=$?
    set -e
    if [ "$scoped_denied" -eq 4 ]; then
        reg_pass "受限 scope 的 PAT 调用越界接口返回 403"
    else
        reg_fail "受限 scope 越界退出码为 $scoped_denied，期望 4"
    fi
else
    reg_fail "受限 scope PAT 未返回明文"
fi

if IBOOT_TOKEN="$pat_token" cli_exec user list --json --size 1 >/dev/null 2>&1; then
    reg_pass "PAT 可调用只读接口"
else
    reg_fail "PAT 调用只读接口失败"
fi

if printf '%s' "$pat_token" | cli_exec user list --json --size 1 --token-stdin >/dev/null 2>&1; then
    reg_pass "PAT 可从标准输入注入"
else
    reg_fail "PAT 标准输入注入失败"
fi

online_after="$(reg_curl -H "Authorization: Bearer $REG_TOKEN" \
    "$REG_GATEWAY/api/online/count" | reg_unwrap | jq -r '.data // 0')"
if [ "$online_before" = "$online_after" ]; then
    reg_pass "PAT 不进入在线名单"
else
    reg_fail "PAT 改变了在线数量（$online_before -> $online_after）"
fi

set +e
IBOOT_TOKEN="$pat_token" cli_exec token create not-allowed --yes >/dev/null 2>&1
pat_manage_status=$?
set -e
if [ "$pat_manage_status" -eq 4 ]; then
    reg_pass "PAT 不能签发 PAT（403）"
else
    reg_fail "PAT 签发 PAT 退出码为 $pat_manage_status，期望 4"
fi

pat_audit_found=0
for _ in $(seq 1 10); do
    pat_audit="$(cli_run log operate --json --size 50)"
    if printf '%s' "$pat_audit" | jq -e \
        '[.data[]? | select((.operUrl // "") | contains("/api/auth/tokens"))] | length > 0' \
        >/dev/null 2>&1; then
        pat_audit_found=1
        break
    fi
    sleep 1
done
if [ "$pat_audit_found" -eq 1 ]; then
    reg_pass "PAT 签发进入操作日志"
else
    reg_fail "操作日志未找到 PAT 签发记录"
fi
if printf '%s' "$pat_audit" | grep -Fq "$pat_token"; then
    reg_fail "操作日志包含令牌明文"
else
    reg_pass "操作日志不含令牌明文"
fi

pat_job_body='{"jobName":"PAT回归任务","jobGroup":"DEFAULT","invokeTarget":"sampleTask.noParams","cronExpression":"0 0 4 * * ?","status":0,"remark":"PAT regress"}'
pat_job_created="$(reg_curl -X POST -H "Authorization: Bearer $REG_TOKEN" -H 'Content-Type: application/json' \
    -d "$pat_job_body" "$REG_GATEWAY/api/job" | reg_unwrap)"
pat_job_id="$(printf '%s' "$pat_job_created" | jq -r '.data.id // empty')"
if [ -n "$pat_job_id" ]; then
    if IBOOT_TOKEN="$pat_token" cli_exec job run "$pat_job_id" --wait --yes >/dev/null 2>&1; then
        reg_pass "PAT 触发任务并等待成功"
    else
        reg_fail "PAT 触发任务 --wait 失败"
    fi
    pat_type_found=0
    for _ in $(seq 1 10); do
        pat_type_logs="$(cli_run log operate --all --json)"
        if printf '%s' "$pat_type_logs" | jq -e \
            '[.data[]? | select((.operUrl // "") | contains("/api/job/")) | select(.authType == "PAT")] | length > 0' \
            >/dev/null 2>&1; then
            pat_type_found=1
            break
        fi
        sleep 1
    done
    if [ "$pat_type_found" -eq 1 ]; then
        reg_pass "操作日志以 PAT 标记认证方式"
    else
        reg_fail "操作日志未出现 authType=PAT"
    fi
    reg_curl -X DELETE -H "Authorization: Bearer $REG_TOKEN" \
        "$REG_GATEWAY/api/job/$pat_job_id" >/dev/null || true
else
    reg_fail "创建 PAT 回归任务失败：$(printf '%s' "$pat_job_created" | head -c 200)"
fi

fail_job_body='{"jobName":"CLI失败任务","jobGroup":"DEFAULT","invokeTarget":"sampleTask.notFound","cronExpression":"0 0 5 * * ?","status":0,"remark":"CLI regress fail"}'
fail_job_created="$(reg_curl -X POST -H "Authorization: Bearer $REG_TOKEN" -H 'Content-Type: application/json' \
    -d "$fail_job_body" "$REG_GATEWAY/api/job" | reg_unwrap)"
fail_job_id="$(printf '%s' "$fail_job_created" | jq -r '.data.id // empty')"
if [ -n "$fail_job_id" ]; then
    set +e
    cli_run job run "$fail_job_id" --wait --yes --timeout 60 >/dev/null
    fail_wait_status=$?
    set -e
    if [ "$fail_wait_status" -eq 6 ]; then
        reg_pass "job run --wait 以业务错误反映执行失败"
    else
        reg_fail "job run --wait 失败退出码为 $fail_wait_status，期望 6"
    fi
    reg_curl -X DELETE -H "Authorization: Bearer $REG_TOKEN" \
        "$REG_GATEWAY/api/job/$fail_job_id" >/dev/null || true
else
    reg_fail "创建失败任务失败：$(printf '%s' "$fail_job_created" | head -c 200)"
fi

if [ -n "$scoped_id" ]; then
    cli_run token revoke "$scoped_id" --yes >/dev/null || reg_fail "撤销受限 scope PAT 失败"
fi
cli_run token revoke "$pat_id" --yes >/dev/null || reg_fail "token revoke 失败"
set +e
IBOOT_TOKEN="$pat_token" cli_exec user list --json --size 1 >/dev/null 2>&1
pat_revoked_status=$?
set -e
if [ "$pat_revoked_status" -eq 3 ]; then
    reg_pass "撤销后 PAT 立即失效"
else
    reg_fail "撤销后 PAT 退出码为 $pat_revoked_status，期望 3"
fi

reg_log "== PAT 与用户停用 =="
reg_login "$USER_NAME" "$USER_PASS"
user_pat_json="$(IBOOT_TOKEN="$REG_TOKEN" cli_exec token create regress-disable \
    --expires-days 1 --yes --json)" || reg_fail "受限用户签发 PAT 失败"
user_pat="$(printf '%s' "$user_pat_json" | jq -r '.token // empty')"
[ -n "$user_pat" ] || reg_fail "受限用户 PAT 未返回明文"

reg_login
disable_resp="$(reg_put "/api/user/changeStatus?id=$REG_CLI_USER_ID&status=0")"
reg_expect_ok "停用用户" "$disable_resp"
set +e
IBOOT_TOKEN="$user_pat" cli_exec user list --json --size 1 >/dev/null 2>&1
disabled_pat_status=$?
set -e
if [ "$disabled_pat_status" -eq 3 ]; then
    reg_pass "停用用户后其 PAT 立即失效"
else
    reg_fail "停用用户后 PAT 退出码为 $disabled_pat_status，期望 3"
fi

reg_put "/api/user/changeStatus?id=$REG_CLI_USER_ID&status=1" >/dev/null || true
set +e
IBOOT_TOKEN="$user_pat" cli_exec user list --json --size 1 >/dev/null 2>&1
reenabled_pat_status=$?
set -e
if [ "$reenabled_pat_status" -eq 3 ]; then
    reg_pass "重新启用不恢复旧 PAT"
else
    reg_fail "重新启用后旧 PAT 退出码为 $reenabled_pat_status，期望 3"
fi

reg_log "== 写保护与登出 =="
cli_run api DELETE /api/user/1 --dry-run >/dev/null || reg_fail "api --dry-run 失败"
reg_pass "api --dry-run 不发送写请求"

reg_login
old_token="$(jq -r '.dev.accessToken // empty' "$CLI_CONFIG_DIR/credentials.json")"
[ -n "$old_token" ] || reg_die "无法读取 CLI 凭据中的访问令牌"
status_output="$(cli_run status)" || reg_fail "CLI status 失败"
if printf '%s' "$status_output" | grep -Fq "$old_token"; then
    reg_fail "CLI status 输出了令牌原文"
else
    reg_pass "CLI status 不输出令牌原文"
fi

cli_run logout >/dev/null || reg_fail "CLI logout 失败"
revoked_status="$(reg_curl -o /dev/null -w '%{http_code}' \
    -H "Authorization: Bearer $old_token" \
    "$REG_GATEWAY/api/user/list?pageNum=1&pageSize=1")"
if [ "$revoked_status" = "401" ]; then
    reg_pass "logout 后旧令牌被服务端拒绝"
else
    reg_fail "logout 后旧令牌仍可用（HTTP $revoked_status）"
fi

if [ "$REG_FAILED" -eq 0 ]; then
    printf '\nCLI 回归通过：%d 项\n' "$REG_PASSED"
else
    printf '\nCLI 回归失败：%d 项失败，%d 项通过\n' "$REG_FAILED" "$REG_PASSED"
    exit 1
fi
