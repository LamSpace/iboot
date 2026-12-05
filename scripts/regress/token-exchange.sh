#!/usr/bin/env bash
# S1 令牌交换端到端回归。
#
# 覆盖：RFC 8693 交换成功、issued_token_type、派生令牌的 aud/act/scope 收窄、
# 原始 jti 复用、受众不匹配拒绝、调用方受众白名单、scope 越界、客户端凭据错误。
#
# 前置：九个业务服务与网关已启动；认证服务已登记四个交换客户端。
# 环境变量：REG_AUTH_BASE、REG_SYSTEM_BASE、REG_FILE_BASE、REG_CACERT、
#           IBOOT_AI_TOKEN_EXCHANGE_SECRET、IBOOT_FILE_TOKEN_EXCHANGE_SECRET。

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
. "$HERE/lib.sh"

REG_AUTH_BASE="${REG_AUTH_BASE:-https://localhost:5173}"
# 交换走服务到认证服务的内部通道，与真实调用一致；登录仍走门户公开入口。
EXCHANGE_AUTH_BASE="${EXCHANGE_AUTH_BASE:-https://localhost:8083}"
REG_SYSTEM_BASE="${REG_SYSTEM_BASE:-https://localhost:8080}"
REG_FILE_BASE="${REG_FILE_BASE:-https://localhost:8082}"
AI_SECRET="${IBOOT_AI_TOKEN_EXCHANGE_SECRET:-iboot-dev-ai-exchange-secret}"
FILE_SECRET="${IBOOT_FILE_TOKEN_EXCHANGE_SECRET:-iboot-dev-file-exchange-secret}"
GW_CERT="${REG_CERT_DIR}/services/iboot-gateway.pem"
GW_KEY="${REG_CERT_DIR}/services/iboot-gateway-key.pem"
TMP_DIR="$(mktemp -d)"

[ -n "${REG_CACERT:-}" ] || reg_die "令牌交换回归需要启用内部 TLS 并提供本地 CA"
[ -f "$GW_CERT" ] || reg_die "找不到网关客户端证书：$GW_CERT"

cleanup() {
    rm -rf "$TMP_DIR"
}
trap cleanup EXIT

# 直达业务服务：服务端路径授权只允许网关身份，因此使用网关客户端证书。
gateway_curl() {
    curl -sS --cacert "$REG_CACERT" --cert "$GW_CERT" --key "$GW_KEY" "$@"
}

direct_status() {
    gateway_curl -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $2" "$1"
}

# 解码 JWT 载荷。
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

# 请求交换，输出 "HTTP状态 响应体文件"。
exchange() {
    local client="$1" secret="$2" audience="$3" scope="$4" body="$5"
    gateway_curl -sS -o "$body" -w '%{http_code}' \
        -u "$client:$secret" \
        -X POST "$EXCHANGE_AUTH_BASE/oauth2/token" \
        --data-urlencode "grant_type=urn:ietf:params:oauth:grant-type:token-exchange" \
        --data-urlencode "subject_token=$REG_TOKEN" \
        --data-urlencode "subject_token_type=urn:ietf:params:oauth:token-type:access_token" \
        --data-urlencode "requested_token_type=urn:ietf:params:oauth:token-type:access_token" \
        --data-urlencode "audience=$audience" \
        --data-urlencode "scope=$scope"
}

reg_log "== 准备：登录管理员 =="
reg_login

reg_log "== 1. AI → system 交换 =="
body="$TMP_DIR/ai-system.json"
status="$(exchange iboot-ai "$AI_SECRET" iboot-system user:list "$body")"
if [ "$status" = "200" ]; then
    reg_pass "交换返回 200"
else
    reg_fail "交换返回 $status：$(cat "$body")"
fi
token="$(jq -r '.access_token // empty' "$body" 2>/dev/null || true)"
if [ -n "$token" ]; then
    reg_pass "返回 access_token"
else
    reg_die "未返回 access_token：$(cat "$body")"
fi
issued="$(jq -r '.issued_token_type // empty' "$body")"
[ "$issued" = "urn:ietf:params:oauth:token-type:access_token" ] \
    && reg_pass "issued_token_type 正确" \
    || reg_fail "issued_token_type 为 $issued"

claims="$(jwt_payload "$token")"
source_claims="$(jwt_payload "$REG_TOKEN")"
[ "$(printf '%s' "$claims" | jq -r '.aud | if type == "array" then .[] else . end')" = "iboot-system" ] \
    && reg_pass "aud 收窄为 iboot-system" \
    || reg_fail "aud 为 $(printf '%s' "$claims" | jq -c '.aud')"
[ "$(printf '%s' "$claims" | jq -r '.act.sub')" = "iboot-ai" ] \
    && reg_pass "act 记录调用方 iboot-ai" \
    || reg_fail "act 为 $(printf '%s' "$claims" | jq -c '.act')"
[ "$(printf '%s' "$claims" | jq -c '.permissions')" = '["user:list"]' ] \
    && reg_pass "权限收窄为 user:list" \
    || reg_fail "权限为 $(printf '%s' "$claims" | jq -c '.permissions')"
[ "$(printf '%s' "$claims" | jq -r '.jti')" = "$(printf '%s' "$source_claims" | jq -r '.jti')" ] \
    && reg_pass "复用来源会话 jti" \
    || reg_fail "jti 未复用"

reg_log "== 2. 派生令牌只被目标受众接受 =="
[ "$(direct_status "$REG_SYSTEM_BASE/api/user/list?pageNum=1&pageSize=1" "$token")" = "200" ] \
    && reg_pass "system 接受面向自己的派生令牌" \
    || reg_fail "system 拒绝了面向自己的派生令牌"
[ "$(direct_status "$REG_FILE_BASE/api/file/list?pageNum=1&pageSize=1" "$token")" = "401" ] \
    && reg_pass "file 拒绝面向 system 的派生令牌" \
    || reg_fail "file 未拒绝跨受众令牌"

reg_log "== 3. file → system 交换与跨受众拒绝 =="
body="$TMP_DIR/file.json"
status="$(exchange iboot-file "$FILE_SECRET" iboot-system "" "$body")"
[ "$status" = "200" ] && reg_pass "file 交换返回 200" || reg_fail "file 交换返回 $status：$(cat "$body")"
file_token="$(jq -r '.access_token // empty' "$body")"
[ "$(direct_status "$REG_SYSTEM_BASE/api/auth/scope" "$file_token")" = "200" ] \
    && reg_pass "system 接受面向自己的 file 派生令牌" \
    || reg_fail "system 拒绝了 file 的派生令牌"
[ "$(direct_status "$REG_FILE_BASE/api/file/list?pageNum=1&pageSize=1" "$file_token")" = "401" ] \
    && reg_pass "file 拒绝面向 system 的 file 派生令牌" \
    || reg_fail "file 未拒绝跨受众令牌"

reg_log "== 4. 受众白名单与 scope 越界 =="
body="$TMP_DIR/invalid-target.json"
status="$(exchange iboot-file "$FILE_SECRET" iboot-monitor "" "$body")"
[ "$status" = "400" ] && [ "$(jq -r '.error' "$body")" = "invalid_target" ] \
    && reg_pass "file 不能请求 monitor 受众" \
    || reg_fail "受众白名单未生效：$status $(cat "$body")"
body="$TMP_DIR/invalid-scope.json"
status="$(exchange iboot-ai "$AI_SECRET" iboot-system unknown:permission "$body")"
[ "$status" = "400" ] && [ "$(jq -r '.error' "$body")" = "invalid_scope" ] \
    && reg_pass "不存在的权限码被拒绝" \
    || reg_fail "scope 越界未拒绝：$status $(cat "$body")"

reg_log "== 5. 客户端凭据错误 =="
body="$TMP_DIR/bad-client.json"
status="$(exchange iboot-ai wrong-secret iboot-system user:list "$body")"
[ "$status" = "401" ] \
    && reg_pass "错误客户端密钥被拒绝" \
    || reg_fail "错误密钥返回 $status"

reg_log "== 6. 真实调用链：file / ai → system 数据权限交换 =="
[ "$(reg_curl -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $REG_TOKEN" \
    "$REG_BASE/api/file/list?pageNum=1&pageSize=1")" = "200" ] \
    && reg_pass "file 以派生令牌查询 system 数据权限" \
    || reg_fail "file 数据权限调用链失败"
[ "$(reg_curl -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $REG_TOKEN" \
    "$REG_BASE/api/ai/knowledge-bases")" = "200" ] \
    && reg_pass "AI 以派生令牌查询 system 数据权限" \
    || reg_fail "AI 数据权限调用链失败"

printf '\n结果：%d 通过，%d 失败\n' "$REG_PASSED" "$REG_FAILED"
[ "$REG_FAILED" -eq 0 ]
