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

import com.iboot.ai.domain.agentgraph.AgentGraphNodeState;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeStatus;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeType;
import com.iboot.ai.domain.agentgraph.AgentGraphRun;
import com.iboot.ai.domain.agentgraph.AgentGraphRunStatus;
import com.iboot.dbinit.SchemaMigrator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link AgentGraphRunRepository} 的集成测试。
 *
 * <p>用 Testcontainers MySQL 验证 V24 表/索引、检查点序列化、状态迁移、用户隔离、
 * 过期/超时判定与并发认领只成功一次。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class AgentGraphRunRepositoryTest {

    private static final int MYSQL_PORT = 3306;

    private static final long USER_ID = 7L;

    @Container
    static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:8.0.45")
            .withExposedPorts(MYSQL_PORT)
            .withEnv("MYSQL_ROOT_PASSWORD", "root")
            .withEnv("MYSQL_DATABASE", "iboot_ai_graph_test")
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    private JdbcTemplate jdbcTemplate;

    private AgentGraphRunRepository repository;

    @BeforeEach
    void migrate() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        dataSource.setUrl("jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MYSQL_PORT)
                + "/iboot_ai_graph_test?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        dataSource.setUsername("root");
        dataSource.setPassword("root");
        migrateWithRetry(dataSource);
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.update("DELETE FROM ai_agent_graph_run");
        repository = new AgentGraphRunRepository(jdbcTemplate);
    }

    @Test
    void createsGraphRunTableAndIndexes() {
        assertThat(tableExists("ai_agent_graph_run")).isTrue();
        assertThat(indexExists("ai_agent_graph_run", "idx_graph_run_user_time")).isTrue();
        assertThat(indexExists("ai_agent_graph_run", "idx_graph_run_pending")).isTrue();
        assertThat(columnExists("ai_agent_graph_run", "nodes_json")).isTrue();
        assertThat(columnExists("ai_agent_graph_run", "outputs_json")).isTrue();
    }

    @Test
    void insertsAndReadsCheckpoint() {
        long id = repository.insert(running());

        AgentGraphRun loaded = repository.findById(id).orElseThrow();
        assertThat(loaded.graphName()).isEqualTo("demo");
        assertThat(loaded.userId()).isEqualTo(USER_ID);
        assertThat(loaded.inputText()).isEqualTo("请处理");
        assertThat(loaded.status()).isEqualTo(AgentGraphRunStatus.RUNNING);
        assertThat(loaded.currentNode()).isEqualTo("read");
        assertThat(loaded.node("read").status()).isEqualTo(AgentGraphNodeStatus.COMPLETED);
        assertThat(loaded.outputs()).containsEntry("read", "users: alice");
        assertThat(loaded.maxAttempts()).isEqualTo(3);
    }

    @Test
    void savesProgressAndEnforcesUserIsolation() {
        long id = repository.insert(running());
        AgentGraphRun advanced = repository.findById(id).orElseThrow()
                .withCurrentNode("write")
                .withNode("write", node(AgentGraphNodeStatus.RUNNING, 1, null));

        assertThat(repository.saveRunning(advanced)).isEqualTo(1);
        assertThat(repository.findByIdAndUser(id, USER_ID)).isPresent();
        assertThat(repository.findByIdAndUser(id, 8L)).isEmpty();
        assertThat(repository.findById(id).orElseThrow().currentNode()).isEqualTo("write");
    }

    @Test
    void marksPendingAndClaimsOnce() {
        long id = repository.insert(running());
        AgentGraphRun pending = repository.findById(id).orElseThrow()
                .withStatus(AgentGraphRunStatus.PENDING_APPROVAL)
                .withNode("write", node(AgentGraphNodeStatus.PENDING_APPROVAL, 0, null))
                .withPending("tool-write", "{\"x\":1}", "digest-1", LocalDateTime.now().plusMinutes(5));

        assertThat(repository.markPending(pending)).isEqualTo(1);
        assertThat(repository.claimForApproval(id, USER_ID)).isEqualTo(1);
        assertThat(repository.claimForApproval(id, USER_ID)).isZero();
        assertThat(repository.findById(id).orElseThrow().status()).isEqualTo(AgentGraphRunStatus.EXECUTING);
    }

    @Test
    void concurrentClaimOnlySucceedsOnce() throws Exception {
        long id = repository.insert(running());
        AgentGraphRun pending = repository.findById(id).orElseThrow()
                .withStatus(AgentGraphRunStatus.PENDING_APPROVAL)
                .withNode("write", node(AgentGraphNodeStatus.PENDING_APPROVAL, 0, null))
                .withPending("tool-write", "{}", "digest-1", LocalDateTime.now().plusMinutes(5));
        repository.markPending(pending);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Integer> first = executor.submit(() -> claimAfter(start, id));
            Future<Integer> second = executor.submit(() -> claimAfter(start, id));
            start.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS) + second.get(5, TimeUnit.SECONDS)).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void marksCompletedAndRejected() {
        long id = repository.insert(running());
        AgentGraphRun completed = repository.findById(id).orElseThrow()
                .withNode("summary", node(AgentGraphNodeStatus.COMPLETED, 1, "digest-summary"))
                .withOutput("summary", "done");

        assertThat(repository.markCompleted(completed)).isEqualTo(1);
        AgentGraphRun loaded = repository.findById(id).orElseThrow();
        assertThat(loaded.status()).isEqualTo(AgentGraphRunStatus.COMPLETED);
        assertThat(loaded.currentNode()).isNull();
        assertThat(loaded.finishedAt()).isNotNull();

        long rejectedId = repository.insert(running());
        AgentGraphRun rejected = repository.findById(rejectedId).orElseThrow()
                .withNode("write", node(AgentGraphNodeStatus.SKIPPED, 0, null));
        assertThat(repository.markFinished(rejected, AgentGraphRunStatus.REJECTED, null)).isEqualTo(1);
        assertThat(repository.findById(rejectedId).orElseThrow().status()).isEqualTo(AgentGraphRunStatus.REJECTED);
    }

    @Test
    void marksExpiredOnlyAfterDeadline() {
        long expiredId = repository.insert(running());
        repository.markPending(repository.findById(expiredId).orElseThrow()
                .withStatus(AgentGraphRunStatus.PENDING_APPROVAL)
                .withNode("write", node(AgentGraphNodeStatus.PENDING_APPROVAL, 0, null))
                .withPending("tool-write", "{}", "digest-1", LocalDateTime.now().minusMinutes(1)));

        assertThat(repository.markExpired(expiredId, LocalDateTime.now())).isEqualTo(1);
        assertThat(repository.findById(expiredId).orElseThrow().status()).isEqualTo(AgentGraphRunStatus.EXPIRED);

        long activeId = repository.insert(running());
        repository.markPending(repository.findById(activeId).orElseThrow()
                .withStatus(AgentGraphRunStatus.PENDING_APPROVAL)
                .withNode("write", node(AgentGraphNodeStatus.PENDING_APPROVAL, 0, null))
                .withPending("tool-write", "{}", "digest-1", LocalDateTime.now().plusMinutes(5)));
        assertThat(repository.markExpired(activeId, LocalDateTime.now())).isZero();
    }

    @Test
    void marksStaleExecutionFailed() {
        long id = repository.insert(running());
        jdbcTemplate.update("UPDATE ai_agent_graph_run SET update_time = DATE_SUB(CURRENT_TIMESTAMP,"
                + " INTERVAL 10 MINUTE) WHERE id = ?", id);

        assertThat(repository.markStaleFailed(id, 60)).isEqualTo(1);
        AgentGraphRun loaded = repository.findById(id).orElseThrow();
        assertThat(loaded.status()).isEqualTo(AgentGraphRunStatus.FAILED);
        assertThat(loaded.errorCode()).isEqualTo("execution_timeout");
    }

    private Integer claimAfter(CountDownLatch start, long id) throws InterruptedException {
        start.await();
        return repository.claimForApproval(id, USER_ID);
    }

    private AgentGraphRun running() {
        return new AgentGraphRun(null, "demo", USER_ID, "请处理", AgentGraphRunStatus.RUNNING, "read",
                Map.of("read", node(AgentGraphNodeStatus.COMPLETED, 1, "digest-read"),
                        "write", node(AgentGraphNodeStatus.PENDING, 0, null)),
                Map.of("read", "users: alice"), null, null, null, null, 3, null, null, null, null);
    }

    private AgentGraphNodeState node(AgentGraphNodeStatus status, int attempts, String digest) {
        return new AgentGraphNodeState(AgentGraphNodeType.TOOL, status, attempts, digest, null, null);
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
