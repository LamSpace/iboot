#!/usr/bin/env bash
# 技能库回归：两阶段审核发布、四眼原则、编辑回退与下架即时生效。
#
# 前置：本地 dev-init.sh 环境已启动，门户与 AI 服务可用，iboot-mysql 容器可访问。
# 环境变量沿用 lib.sh：REG_BASE / REG_AI_BASE / REG_CERT_DIR / MYSQL_ROOT_PASSWORD。
# 脚本会创建并复用 regress_reviewer 账号与 ROLE_SKILL_REVIEW_SMOKE 角色。

set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$HERE/../.." && pwd)"
# shellcheck source=lib.sh
. "$HERE/lib.sh"

SKILL_BASE="${REG_SKILL_BASE:-${REG_AI_BASE}/iboot/ai/skills}"
REVIEWER_USER="regress_reviewer"
REVIEWER_PASS="Regress123"
REVIEWER_ROLE="ROLE_SKILL_REVIEW_SMOKE"
BODY="$(mktemp)"
trap 'rm -f "$BODY"' EXIT

CONTENT='---
name: regress-skill
description: 技能库回归技能
---

# 回归技能

用于验证技能库治理流程，不包含任何工具调用。'

ai() {
    reg_curl -H "Authorization: Bearer $REG_TOKEN" -H 'Content-Type: application/json' "$@"
}

ai_status() {
    ai -o "$BODY" -w '%{http_code}' "$@"
}

reg_log "== 0. 准备审核账号与角色 =="
reg_login || exit 3
reg_pass "管理员登录成功"

reg_ensure_user "$REVIEWER_USER" "回归审核人" 2
REVIEWER_ID="$REG_LAST_ID"
if ! docker exec -e MYSQL_PWD="${MYSQL_ROOT_PASSWORD:?缺少 MYSQL_ROOT_PASSWORD}" iboot-mysql \
    mysql --default-character-set=utf8mb4 -uroot iboot -e "
        INSERT INTO sys_role (role_code, role_name, role_sort, data_scope, status, create_by)
        SELECT '$REVIEWER_ROLE', '技能库回归审核角色', 97, 1, 1, 'system' FROM DUAL
        WHERE NOT EXISTS (SELECT 1 FROM sys_role WHERE role_code = '$REVIEWER_ROLE');
        INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
        SELECT id, m.menu_id FROM sys_role
        JOIN (SELECT 9807 AS menu_id UNION ALL SELECT 9808 UNION ALL SELECT 9810 UNION ALL SELECT 9811) m
        WHERE role_code = '$REVIEWER_ROLE';
        DELETE FROM sys_user_role WHERE user_id = $REVIEWER_ID;
        INSERT INTO sys_user_role (user_id, role_id)
        SELECT $REVIEWER_ID, id FROM sys_role WHERE role_code = '$REVIEWER_ROLE';
    " 2>/dev/null; then
    reg_die "准备审核账号失败：无法写入 iboot-mysql"
fi
reg_pass "审核账号 $REVIEWER_USER 已具备技能使用/审核/发布权限"

reg_log "== 1. 可用技能与创建 =="
available=$(ai "$SKILL_BASE/available")
reg_expect_jq "可用技能包含内置技能 builtin.user-directory" \
    '[.[] | select(.skillId == "builtin.user-directory")] | length == 1' "$available"

payload=$(jq -n --arg content "$CONTENT" '{content: $content, visibility: "GLOBAL"}')
created=$(ai -X POST "$SKILL_BASE" -d "$payload")
reg_expect_jq "创建全局技能返回草稿" '.status == "DRAFT"' "$created"
skill_id=$(printf '%s' "$created" | jq -r '.id // empty')
[ -n "$skill_id" ] || reg_die "创建技能未返回 ID：$created"
reg_pass "技能 ID：$skill_id"

reg_log "== 2. 提交与四眼原则 =="
submitted=$(ai -X POST "$SKILL_BASE/$skill_id/submit")
reg_expect_jq "提交后进入待审核" '.status == "PENDING"' "$submitted"

status=$(ai_status -X POST "$SKILL_BASE/$skill_id/review" -d '{"approve":true}')
reg_expect_status "提交者自审被拒绝" "$status" "403"
reg_expect_jq "自审拒绝返回稳定错误码" '.code == "skill_self_review_forbidden"' "$(cat "$BODY")"

reg_log "== 3. 第二账号审核与发布 =="
reg_login "$REVIEWER_USER" "$REVIEWER_PASS" || exit 3
reg_pass "审核账号登录成功"
pending=$(ai "$SKILL_BASE/pending")
reg_expect_jq "待审核队列包含该技能" "[.[] | select(.id == $skill_id)] | length == 1" "$pending"

reviewed=$(ai -X POST "$SKILL_BASE/$skill_id/review" -d '{"approve":true,"comment":"回归通过"}')
reg_expect_jq "第二账号审核通过进入 APPROVED" '.status == "APPROVED"' "$reviewed"
published=$(ai -X POST "$SKILL_BASE/$skill_id/publish")
reg_expect_jq "发布后进入 PUBLISHED" '.status == "PUBLISHED"' "$published"

reg_login || exit 3
available=$(ai "$SKILL_BASE/available")
reg_expect_jq "发布后出现在管理员可用技能集" \
    "[.[] | select(.skillId == \"global.$skill_id\")] | length == 1" "$available"

reg_log "== 4. 编辑回退与即时消失 =="
edited=$(ai -X PUT "$SKILL_BASE/$skill_id" -d "$payload")
reg_expect_jq "所有者编辑后回到 PENDING" '.status == "PENDING"' "$edited"

reg_login "$REVIEWER_USER" "$REVIEWER_PASS" || exit 3
available=$(ai "$SKILL_BASE/available")
reg_expect_jq "编辑后立即从他人可用技能集消失" \
    "[.[] | select(.skillId == \"global.$skill_id\")] | length == 0" "$available"

ai -X POST "$SKILL_BASE/$skill_id/review" -d '{"approve":true,"comment":"回归再次通过"}' >/dev/null
ai -X POST "$SKILL_BASE/$skill_id/publish" >/dev/null
reg_pass "再次审核并发布"

reg_log "== 5. 下架即时生效 =="
reg_login || exit 3
suspended=$(ai -X POST "$SKILL_BASE/$skill_id/suspend")
reg_expect_jq "管理员下架进入 SUSPENDED" '.status == "SUSPENDED"' "$suspended"

reg_login "$REVIEWER_USER" "$REVIEWER_PASS" || exit 3
available=$(ai "$SKILL_BASE/available")
reg_expect_jq "下架后立即从他人可用技能集消失" \
    "[.[] | select(.skillId == \"global.$skill_id\")] | length == 0" "$available"

reg_log "== 6. 清理 =="
reg_login || exit 3
status=$(ai_status -X DELETE "$SKILL_BASE/$skill_id")
reg_expect_status "管理员删除回归技能" "$status" "200 204"

reg_summary
