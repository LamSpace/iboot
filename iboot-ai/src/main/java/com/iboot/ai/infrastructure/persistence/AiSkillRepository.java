/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.iboot.ai.infrastructure.persistence;

import com.iboot.ai.domain.skill.SkillDefinition;
import com.iboot.ai.domain.skill.SkillIds;
import com.iboot.ai.domain.skill.SkillStatus;
import com.iboot.ai.domain.skill.SkillVisibility;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * AI 技能仓储。
 *
 * <p>使用 Spring JDBC 访问共享库中的 {@code ai_skill}。状态变更一律带
 * {@code status = ? AND deleted = 0} 条件，影响行数为 0 即表示并发冲突或状态已变化，
 * 由应用服务转换为 409。审核人可用性查询只读取系统域的 RBAC 表，契约见
 * {@code docs/zh/23 §11.12.2}。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Repository
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = "enabled", havingValue = "true")
public class AiSkillRepository {

    private static final String COLUMNS = "id, content, name, description, visibility, owner_id, status, "
            + "reviewer_id, reviewed_at, review_comment, publisher_id, published_at, suspended_by, suspended_at, "
            + "create_time, update_time";

    private static final RowMapper<SkillDefinition> MAPPER = (rs, rowNum) -> {
        SkillVisibility visibility = SkillVisibility.valueOf(rs.getString("visibility"));
        long ownerId = rs.getLong("owner_id");
        long id = rs.getLong("id");
        String skillId = visibility == SkillVisibility.GLOBAL
                ? SkillIds.global(id)
                : SkillIds.privateSkill(ownerId, id);
        return new SkillDefinition(
                skillId,
                id,
                rs.getString("name"),
                rs.getString("description"),
                rs.getString("content"),
                visibility,
                ownerId,
                SkillStatus.valueOf(rs.getString("status")),
                rs.getObject("reviewer_id", Long.class),
                toLocalDateTime(rs.getTimestamp("reviewed_at")),
                rs.getString("review_comment"),
                rs.getObject("publisher_id", Long.class),
                toLocalDateTime(rs.getTimestamp("published_at")),
                rs.getObject("suspended_by", Long.class),
                toLocalDateTime(rs.getTimestamp("suspended_at")),
                toLocalDateTime(rs.getTimestamp("create_time")),
                toLocalDateTime(rs.getTimestamp("update_time")));
    };

    private final JdbcTemplate jdbc;

    /**
     * 创建仓储。
     *
     * @param jdbc JDBC 模板
     */
    public AiSkillRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 查询调用者可用的用户技能。
     *
     * <p>包含全部已发布全局技能与调用者自己的私有技能；内置技能由
     * {@code BuiltinSkillCatalog} 单独提供。
     *
     * @param userId 调用者用户 ID
     * @return 可用技能
     */
    public List<SkillDefinition> findAvailable(long userId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM ai_skill WHERE deleted = 0"
                + " AND ((visibility = 'GLOBAL' AND status = 'PUBLISHED')"
                + " OR (visibility = 'PRIVATE' AND owner_id = ?))"
                + " ORDER BY visibility, id", MAPPER, userId);
    }

    /**
     * 查询某用户创建的全部技能。
     *
     * @param ownerId 所有者用户 ID
     * @return 该用户的技能
     */
    public List<SkillDefinition> findByOwner(long ownerId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM ai_skill WHERE owner_id = ? AND deleted = 0 ORDER BY id",
                MAPPER, ownerId);
    }

    /**
     * 按状态查询技能。
     *
     * @param status 状态
     * @return 该状态的技能
     */
    public List<SkillDefinition> findByStatus(SkillStatus status) {
        return jdbc.query("SELECT " + COLUMNS + " FROM ai_skill WHERE status = ? AND deleted = 0 ORDER BY id",
                MAPPER, status.name());
    }

    /**
     * 查询全部未删除的用户技能。
     *
     * @return 全部技能
     */
    public List<SkillDefinition> findAll() {
        return jdbc.query("SELECT " + COLUMNS + " FROM ai_skill WHERE deleted = 0 ORDER BY id", MAPPER);
    }

    /**
     * 按主键查询技能。
     *
     * @param id 技能 ID
     * @return 技能，不存在或已删除时为空
     */
    public Optional<SkillDefinition> findById(long id) {
        List<SkillDefinition> found = jdbc.query(
                "SELECT " + COLUMNS + " FROM ai_skill WHERE id = ? AND deleted = 0", MAPPER, id);
        return found.stream().findFirst();
    }

    /**
     * 新建技能。
     *
     * @param content      SKILL.md 全文
     * @param name         技能名称
     * @param description  技能描述
     * @param visibility   可见性
     * @param ownerId      所有者用户 ID
     * @param status       初始状态
     * @return 新记录 ID
     */
    public long insert(String content, String name, String description, SkillVisibility visibility,
                       long ownerId, SkillStatus status) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO ai_skill (content, name, description, visibility, owner_id, status)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, content);
            statement.setString(2, name);
            statement.setString(3, description);
            statement.setString(4, visibility.name());
            statement.setLong(5, ownerId);
            statement.setString(6, status.name());
            return statement;
        }, keys);
        Number key = keys.getKey();
        return key == null ? 0L : key.longValue();
    }

    /**
     * 更新技能内容，并把状态回退到编辑后的状态。
     *
     * <p>编辑会清空上一次审核与发布字段，避免把已失效的审核结论展示为当前结论。
     *
     * @param id             技能 ID
     * @param ownerId        所有者用户 ID
     * @param expectedStatus 期望的当前状态
     * @param newStatus      编辑后的状态
     * @param content        SKILL.md 全文
     * @param name           技能名称
     * @param description    技能描述
     * @return 影响行数；0 表示所有权或状态不满足
     */
    public int updateContent(long id, long ownerId, SkillStatus expectedStatus, SkillStatus newStatus,
                             String content, String name, String description) {
        return jdbc.update("""
                UPDATE ai_skill SET content = ?, name = ?, description = ?, status = ?,
                       reviewer_id = NULL, reviewed_at = NULL, review_comment = NULL,
                       publisher_id = NULL, published_at = NULL
                WHERE id = ? AND owner_id = ? AND status = ? AND deleted = 0
                """, content, name, description, newStatus.name(), id, ownerId, expectedStatus.name());
    }

    /**
     * 把技能置为待审核。
     *
     * @param id             技能 ID
     * @param expectedStatus 期望的当前状态
     * @return 影响行数；0 表示状态已变化
     */
    public int markPending(long id, SkillStatus expectedStatus) {
        return jdbc.update("""
                UPDATE ai_skill SET status = 'PENDING', review_comment = NULL
                WHERE id = ? AND status = ? AND deleted = 0
                """, id, expectedStatus.name());
    }

    /**
     * 记录审核结论。
     *
     * @param id             技能 ID
     * @param expectedStatus 期望的当前状态
     * @param newStatus      审核后的状态
     * @param reviewerId     审核人用户 ID
     * @param comment        审核结论
     * @return 影响行数；0 表示状态已变化
     */
    public int markReviewed(long id, SkillStatus expectedStatus, SkillStatus newStatus, long reviewerId,
                            String comment) {
        return jdbc.update("""
                UPDATE ai_skill SET status = ?, reviewer_id = ?, reviewed_at = CURRENT_TIMESTAMP,
                       review_comment = ?
                WHERE id = ? AND status = ? AND deleted = 0
                """, newStatus.name(), reviewerId, comment, id, expectedStatus.name());
    }

    /**
     * 记录发布。
     *
     * @param id             技能 ID
     * @param expectedStatus 期望的当前状态
     * @param publisherId    发布人用户 ID
     * @return 影响行数；0 表示状态已变化
     */
    public int markPublished(long id, SkillStatus expectedStatus, long publisherId) {
        return jdbc.update("""
                UPDATE ai_skill SET status = 'PUBLISHED', publisher_id = ?, published_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = ? AND deleted = 0
                """, publisherId, id, expectedStatus.name());
    }

    /**
     * 下架技能。
     *
     * @param id             技能 ID
     * @param expectedStatus 期望的当前状态
     * @param adminId        操作人用户 ID
     * @return 影响行数；0 表示状态已变化
     */
    public int markSuspended(long id, SkillStatus expectedStatus, long adminId) {
        return jdbc.update("""
                UPDATE ai_skill SET status = 'SUSPENDED', suspended_by = ?, suspended_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = ? AND deleted = 0
                """, adminId, id, expectedStatus.name());
    }

    /**
     * 恢复已下架技能。
     *
     * @param id             技能 ID
     * @param expectedStatus 期望的当前状态
     * @return 影响行数；0 表示状态已变化
     */
    public int restore(long id, SkillStatus expectedStatus) {
        return jdbc.update("""
                UPDATE ai_skill SET status = 'PUBLISHED', suspended_by = NULL, suspended_at = NULL
                WHERE id = ? AND status = ? AND deleted = 0
                """, id, expectedStatus.name());
    }

    /**
     * 逻辑删除技能。
     *
     * @param id 技能 ID
     * @return 影响行数；0 表示不存在
     */
    public int softDelete(long id) {
        return jdbc.update("UPDATE ai_skill SET deleted = id WHERE id = ? AND deleted = 0", id);
    }

    /**
     * 统计用户的私有技能数量。
     *
     * @param ownerId 所有者用户 ID
     * @return 未删除的私有技能数量
     */
    public int countPrivate(long ownerId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_skill WHERE owner_id = ? AND visibility = 'PRIVATE' AND deleted = 0",
                Integer.class, ownerId);
        return count == null ? 0 : count;
    }

    /**
     * 统计除指定用户外，具备 {@code ai:skill:review} 权限的有效用户数量。
     *
     * <p>只读取系统域 RBAC 表的必要列；系统服务不可用时查询失败，由调用方失败关闭。
     *
     * @param ownerId 提交者用户 ID
     * @return 其他审核人数量
     */
    public int countOtherReviewers(long ownerId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(DISTINCT u.id)
                FROM sys_user u
                JOIN sys_user_role ur ON ur.user_id = u.id
                JOIN sys_role r ON r.id = ur.role_id AND r.status = 1 AND r.deleted = 0
                JOIN sys_role_menu rm ON rm.role_id = r.id
                JOIN sys_menu m ON m.id = rm.menu_id
                     AND m.permission = 'ai:skill:review' AND m.status = 1 AND m.deleted = 0
                WHERE u.id <> ? AND u.status = 1 AND u.deleted = 0
                """, Integer.class, ownerId);
        return count == null ? 0 : count;
    }

    private static LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }
}
