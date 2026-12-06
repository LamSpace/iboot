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

import com.iboot.ai.domain.agent.AgentTriggerRecord;
import com.iboot.ai.domain.agent.AgentTriggerStatus;
import com.iboot.dbinit.SchemaMigrator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link AgentTriggerRepository} 的集成测试。
 *
 * <p>用 Testcontainers MySQL 验证 V25 表/唯一索引、插入回查、幂等冲突与状态迁移。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class AgentTriggerRepositoryTest {

    private static final int MYSQL_PORT = 3306;

    private static final long USER_ID = 7L;

    @Container
    static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:8.0.45")
            .withExposedPorts(MYSQL_PORT)
            .withEnv("MYSQL_ROOT_PASSWORD", "root")
            .withEnv("MYSQL_DATABASE", "iboot_ai_trigger_test")
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    private JdbcTemplate jdbcTemplate;

    private AgentTriggerRepository repository;

    @BeforeEach
    void migrate() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        dataSource.setUrl("jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MYSQL_PORT)
                + "/iboot_ai_trigger_test?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        dataSource.setUsername("root");
        dataSource.setPassword("root");
        migrateWithRetry(dataSource);
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.update("DELETE FROM ai_agent_trigger_run");
        repository = new AgentTriggerRepository(jdbcTemplate);
    }

    @Test
    void createsTableAndUniqueIndex() {
        assertThat(tableExists("ai_agent_trigger_run")).isTrue();
        assertThat(indexExists("ai_agent_trigger_run", "uk_trigger_event")).isTrue();
        assertThat(indexExists("ai_agent_trigger_run", "idx_trigger_source")).isTrue();
        assertThat(columnExists("ai_agent_trigger_run", "result_text")).isTrue();
        assertThat(columnExists("ai_agent_trigger_run", "run_id")).isTrue();
        assertThat(columnExists("ai_agent_trigger_run", "principal_type")).isTrue();
        assertThat(columnExists("ai_agent_trigger_run", "principal_id")).isTrue();
    }

    @Test
    void insertsAndFindsByEventId() {
        long id = repository.insert(record("approval:approved:42"));

        AgentTriggerRecord loaded = repository.findByEventId("approval:approved:42").orElseThrow();
        assertThat(loaded.id()).isEqualTo(id);
        assertThat(loaded.source()).isEqualTo("workflow");
        assertThat(loaded.event()).isEqualTo("APPROVAL_APPROVED");
        assertThat(loaded.sourceRef()).isEqualTo("42");
        assertThat(loaded.agentId()).isEqualTo(1L);
        assertThat(loaded.userId()).isEqualTo(USER_ID);
        assertThat(loaded.principalType()).isEqualTo("user");
        assertThat(loaded.principalId()).isEqualTo(String.valueOf(USER_ID));
        assertThat(loaded.status()).isEqualTo(AgentTriggerStatus.RECEIVED);
        assertThat(loaded.runId()).isNull();
        assertThat(loaded.createTime()).isNotNull();
    }

    @Test
    void duplicateEventIdIsRejected() {
        repository.insert(record("approval:approved:42"));

        assertThatThrownBy(() -> repository.insert(record("approval:approved:42")))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void marksRunningAndFinished() {
        long id = repository.insert(record("job:analyze:7"));

        assertThat(repository.markRunning(id, 100L)).isEqualTo(1);
        AgentTriggerRecord running = repository.findByRunId(100L).orElseThrow();
        assertThat(running.status()).isEqualTo(AgentTriggerStatus.RUNNING);

        assertThat(repository.markFinished(id, AgentTriggerStatus.COMPLETED, "分析完成", null)).isEqualTo(1);
        AgentTriggerRecord finished = repository.findById(id).orElseThrow();
        assertThat(finished.status()).isEqualTo(AgentTriggerStatus.COMPLETED);
        assertThat(finished.resultText()).isEqualTo("分析完成");
        assertThat(finished.finishedAt()).isNotNull();
    }

    @Test
    void findsBySourceRefForUser() {
        repository.insert(record("approval:approved:42"));

        assertThat(repository.findBySourceRef("workflow", "42", USER_ID)).hasSize(1);
        assertThat(repository.findBySourceRef("workflow", "42", 8L)).isEmpty();
    }

    @Test
    void findsServiceRecordsOnlyWhenIncluded() {
        repository.insert(new AgentTriggerRecord(null, "job:failed:42:99", "job", "JOB_FAILED", "42",
                1L, 0L, "service", "iboot-job", null, AgentTriggerStatus.RECEIVED,
                null, null, null, null));

        assertThat(repository.findBySourceRef("job", "42", USER_ID, true)).hasSize(1);
        assertThat(repository.findBySourceRef("job", "42", USER_ID, false)).isEmpty();
    }

    private AgentTriggerRecord record(String eventId) {
        return new AgentTriggerRecord(null, eventId, "workflow", "APPROVAL_APPROVED", "42", 1L,
                USER_ID, "user", String.valueOf(USER_ID), null, AgentTriggerStatus.RECEIVED,
                null, null, null, null);
    }

    private void migrateWithRetry(DriverManagerDataSource dataSource) {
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

    private boolean tableExists(String table) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = ?",
                Integer.class, table) > 0;
    }

    private boolean indexExists(String table, String index) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE()"
                        + " AND table_name = ? AND index_name = ?", Integer.class, table, index) > 0;
    }

    private boolean columnExists(String table, String column) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()"
                        + " AND table_name = ? AND column_name = ?", Integer.class, table, column) > 0;
    }
}
