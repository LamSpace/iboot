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
import com.iboot.ai.domain.skill.SkillStatus;
import com.iboot.ai.domain.skill.SkillVisibility;
import com.iboot.dbinit.SchemaMigrator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link AiSkillRepository} 的集成测试。
 *
 * <p>使用 Testcontainers MySQL 8.0.45 验证可用技能集、编辑后的状态回退、条件更新冲突与
 * RBAC 审核人统计。所有写入都通过迁移后的真实表结构完成。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class AiSkillRepositoryTest {

    private static final int MYSQL_PORT = 3306;

    @Container
    static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:8.0.45")
            .withExposedPorts(MYSQL_PORT)
            .withEnv("MYSQL_ROOT_PASSWORD", "root")
            .withEnv("MYSQL_DATABASE", "iboot_ai_skill_test")
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    private DriverManagerDataSource dataSource;

    private JdbcTemplate jdbcTemplate;

    private AiSkillRepository repository;

    @BeforeEach
    void migrate() {
        dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        dataSource.setUrl("jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MYSQL_PORT)
                + "/iboot_ai_skill_test?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        dataSource.setUsername("root");
        dataSource.setPassword("root");
        migrateWithRetry();
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.update("DELETE FROM ai_skill");
        jdbcTemplate.update("DELETE FROM sys_user_role WHERE user_id <> 1");
        jdbcTemplate.update("DELETE FROM sys_user WHERE id <> 1");
        repository = new AiSkillRepository(jdbcTemplate);
    }

    private void migrateWithRetry() {
        RuntimeException last = null;
        for (int attempt = 1; attempt <= 30; attempt++) {
            try {
                SchemaMigrator.migrate(dataSource);
                return;
            } catch (RuntimeException e) {
                last = e;
                try {
                    Thread.sleep(1000L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
        throw last;
    }

    /**
     * 可用技能只包含已发布全局技能与调用者自己的私有技能。
     */
    @Test
    void findsOnlyPublishedGlobalAndOwnPrivateSkills() {
        long globalPublished = insert("g1", SkillVisibility.GLOBAL, 1L, SkillStatus.PUBLISHED);
        insert("g2", SkillVisibility.GLOBAL, 1L, SkillStatus.PENDING);
        long otherPrivate = insert("p1", SkillVisibility.PRIVATE, 2L, SkillStatus.PUBLISHED);
        long ownPrivate = insert("p2", SkillVisibility.PRIVATE, 1L, SkillStatus.PUBLISHED);

        List<SkillDefinition> available = repository.findAvailable(1L);

        assertThat(available).extracting(SkillDefinition::id)
                .containsExactly(globalPublished, ownPrivate);
        assertThat(available).extracting(SkillDefinition::skillId)
                .containsExactly("global." + globalPublished, "user.1." + ownPrivate);
        assertThat(available).extracting(SkillDefinition::id).doesNotContain(otherPrivate);
    }

    /**
     * 编辑把状态回退到 PENDING，并清空上次审核与发布字段。
     */
    @Test
    void ownerEditReturnsSkillToPendingAndClearsApproval() {
        long id = insert("g1", SkillVisibility.GLOBAL, 1L, SkillStatus.PUBLISHED);
        assertThat(repository.markReviewed(id, SkillStatus.PENDING, SkillStatus.APPROVED, 2L, "ok")).isZero();
        assertThat(repository.updateContent(id, 1L, SkillStatus.PUBLISHED, SkillStatus.PENDING,
                "content", "name", "desc")).isEqualTo(1);

        SkillDefinition edited = repository.findById(id).orElseThrow();
        assertThat(edited.status()).isEqualTo(SkillStatus.PENDING);
        assertThat(edited.reviewerId()).isNull();
        assertThat(edited.publisherId()).isNull();
    }

    /**
     * 条件更新在状态已变化时返回 0，便于上层转换为 409。
     */
    @Test
    void conditionalUpdateReturnsZeroOnStatusMismatch() {
        long id = insert("g1", SkillVisibility.GLOBAL, 1L, SkillStatus.DRAFT);

        assertThat(repository.markReviewed(id, SkillStatus.PENDING, SkillStatus.APPROVED, 2L, "ok")).isZero();
        assertThat(repository.updateContent(id, 1L, SkillStatus.DRAFT, SkillStatus.PENDING,
                "content", "name", "desc")).isEqualTo(1);
        assertThat(repository.updateContent(id, 1L, SkillStatus.DRAFT, SkillStatus.PENDING,
                "content-2", "name", "desc")).isZero();
    }

    /**
     * 私有配额与审核人统计读取真实数据。
     */
    @Test
    void countsPrivateSkillsAndOtherReviewers() {
        insert("p1", SkillVisibility.PRIVATE, 1L, SkillStatus.PUBLISHED);
        insert("p2", SkillVisibility.PRIVATE, 1L, SkillStatus.PUBLISHED);
        insert("g1", SkillVisibility.GLOBAL, 1L, SkillStatus.PUBLISHED);

        assertThat(repository.countPrivate(1L)).isEqualTo(2);
        assertThat(repository.countOtherReviewers(1L)).isZero();

        jdbcTemplate.update("INSERT INTO sys_user (id, username, password, nickname, status, deleted)"
                + " VALUES (2, 'reviewer', 'x', '审核人', 1, 0)");
        jdbcTemplate.update("INSERT INTO sys_user_role (user_id, role_id) VALUES (2, 1)");

        assertThat(repository.countOtherReviewers(1L)).isEqualTo(1);
        assertThat(repository.countOtherReviewers(2L)).isEqualTo(1);
    }

    /**
     * 逻辑删除后技能不再出现在任何查询中。
     */
    @Test
    void softDeleteHidesSkill() {
        long id = insert("g1", SkillVisibility.GLOBAL, 1L, SkillStatus.PUBLISHED);

        assertThat(repository.softDelete(id)).isEqualTo(1);
        assertThat(repository.findById(id)).isEmpty();
        assertThat(repository.findAvailable(1L)).isEmpty();
        assertThat(repository.softDelete(id)).isZero();
    }

    private long insert(String name, SkillVisibility visibility, long ownerId, SkillStatus status) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            java.sql.PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO ai_skill (content, name, description, visibility, owner_id, status)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, java.sql.Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, "---\nname: " + name + "\ndescription: desc\n---\n正文");
            statement.setString(2, name);
            statement.setString(3, "desc");
            statement.setString(4, visibility.name());
            statement.setLong(5, ownerId);
            statement.setString(6, status.name());
            return statement;
        }, keys);
        Number key = keys.getKey();
        return key == null ? 0L : key.longValue();
    }
}
