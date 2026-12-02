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

package com.iboot.kernel.logging;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 审计分片数据源的真实写入路径集成测试。
 *
 * <p>用 Testcontainers MySQL 建 4 张临时分片表，直接走内核 {@link OperateLogRecorder} 的
 * {@code JdbcTemplate} 插入路径（不带 id），验证 Snowflake 生成、分片路由、查询合并、
 * 按时间删除与多写入方主键唯一。没有 Docker 时整类跳过。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class AuditShardingIT {

    private static final int MYSQL_PORT = 3306;

    private static final String DATABASE = "iboot_test";

    private static final String USERNAME = "root";

    private static final String PASSWORD = "root";

    private static final int SHARD_COUNT = 4;

    @Container
    static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:8.0.45")
            .withExposedPorts(MYSQL_PORT)
            .withEnv("MYSQL_ROOT_PASSWORD", PASSWORD)
            .withEnv("MYSQL_DATABASE", DATABASE)
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    /**
     * 创建 4 张没有自增列的分片表；主键由 ShardingSphere 生成。
     *
     * @throws SQLException 建表失败时抛出
     */
    @BeforeAll
    static void createShardTables() throws SQLException {
        waitForConnection();
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            for (int i = 0; i < SHARD_COUNT; i++) {
                statement.execute("DROP TABLE IF EXISTS sys_operate_log_" + i);
                statement.execute("CREATE TABLE sys_operate_log_" + i + " ("
                        + "id BIGINT NOT NULL PRIMARY KEY, "
                        + "title VARCHAR(50), "
                        + "business_type TINYINT, "
                        + "method VARCHAR(100), "
                        + "request_method VARCHAR(10), "
                        + "operator_type TINYINT, "
                        + "operator_name VARCHAR(50), "
                        + "dept_name VARCHAR(50), "
                        + "dept_id BIGINT, "
                        + "url VARCHAR(255), "
                        + "ip VARCHAR(50), "
                        + "location VARCHAR(255), "
                        + "param TEXT, "
                        + "result TEXT, "
                        + "status TINYINT NOT NULL, "
                        + "error_msg TEXT, "
                        + "operate_time DATETIME NOT NULL, "
                        + "deleted TINYINT NOT NULL DEFAULT 0, "
                        + "cost_time BIGINT, "
                        + "auth_type VARCHAR(16) NOT NULL DEFAULT 'SESSION', "
                        + "KEY idx_operate_time (operate_time)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            }
        }
    }

    /**
     * 每个用例前清空分片，避免用例间相互影响。
     *
     * @throws SQLException 清理失败时抛出
     */
    @BeforeEach
    void cleanShards() throws SQLException {
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            for (int i = 0; i < SHARD_COUNT; i++) {
                statement.execute("TRUNCATE TABLE sys_operate_log_" + i);
            }
        }
    }

    /**
     * 真实写入路径应把 20 条无 id 记录分布到 4 个分片，并支持详情、分页与聚合查询。
     *
     * @throws SQLException 物理表统计失败时抛出
     */
    @Test
    void routesInsertsAndMergesQueries() throws SQLException {
        try (AuditDataSourceProvider provider = provider(1)) {
            assertThat(provider.isAvailable()).isTrue();
            OperateLogRecorder recorder = recorder(provider);
            for (int i = 0; i < 20; i++) {
                recorder.record(sample(i));
            }

            int total = 0;
            for (int i = 0; i < SHARD_COUNT; i++) {
                int count = countPhysical("sys_operate_log_" + i);
                assertThat(count).isPositive();
                total += count;
            }
            assertThat(total).isEqualTo(20);

            List<Long> ids = provider.getJdbcTemplate()
                    .queryForList("SELECT id FROM sys_operate_log", Long.class);
            assertThat(ids).hasSize(20).doesNotHaveDuplicates();

            Map<String, Object> row = provider.getJdbcTemplate()
                    .queryForMap("SELECT * FROM sys_operate_log WHERE id = ?", ids.get(0));
            assertThat(row.get("operator_name")).isEqualTo("tester");

            List<Map<String, Object>> page = provider.getJdbcTemplate().queryForList(
                    "SELECT * FROM sys_operate_log WHERE deleted = 0 "
                            + "ORDER BY operate_time DESC LIMIT 5, 5");
            assertThat(page).hasSize(5);

            Long count = provider.getJdbcTemplate().queryForObject(
                    "SELECT COUNT(*) FROM sys_operate_log WHERE deleted = 0", Long.class);
            assertThat(count).isEqualTo(20L);

            List<Map<String, Object>> byDate = provider.getJdbcTemplate().queryForList(
                    "SELECT DATE(operate_time) AS d, COUNT(*) AS c FROM sys_operate_log "
                            + "GROUP BY DATE(operate_time)");
            assertThat(byDate).hasSize(1);
            assertThat(((Number) byDate.get(0).get("c")).longValue()).isEqualTo(20L);

            List<Map<String, Object>> byHour = provider.getJdbcTemplate().queryForList(
                    "SELECT HOUR(operate_time) AS h, COUNT(*) AS c FROM sys_operate_log "
                            + "GROUP BY HOUR(operate_time)");
            assertThat(byHour).isNotEmpty();

            Long matched = provider.getJdbcTemplate().queryForObject(
                    "SELECT COUNT(*) FROM sys_operate_log WHERE title LIKE CONCAT('%', ?, '%')",
                    Long.class, "登录");
            assertThat(matched).isEqualTo(20L);
        }
    }

    /**
     * 按时间删除应广播到全部分片。
     */
    @Test
    void deletesByOperateTimeAcrossShards() {
        try (AuditDataSourceProvider provider = provider(2)) {
            OperateLogRecorder recorder = recorder(provider);
            for (int i = 0; i < 20; i++) {
                recorder.record(sample(i));
            }

            int deleted = provider.getJdbcTemplate().update(
                    "DELETE FROM sys_operate_log WHERE operate_time < ?",
                    LocalDateTime.now().plusMinutes(1));
            assertThat(deleted).isEqualTo(20);

            Long remaining = provider.getJdbcTemplate().queryForObject(
                    "SELECT COUNT(*) FROM sys_operate_log", Long.class);
            assertThat(remaining).isZero();
        }
    }

    /**
     * 两个工作节点并发写入时，Snowflake 生成的逻辑主键必须全局唯一。
     *
     * @throws Exception 等待写入任务失败时抛出
     */
    @Test
    void generatesUniqueIdsAcrossWriters() throws Exception {
        try (AuditDataSourceProvider first = provider(3);
             AuditDataSourceProvider second = provider(4)) {
            OperateLogRecorder firstRecorder = recorder(first);
            OperateLogRecorder secondRecorder = recorder(second);
            int writesPerWriter = 50;

            ExecutorService pool = Executors.newFixedThreadPool(8);
            try {
                List<Future<?>> futures = new ArrayList<>();
                for (int i = 0; i < writesPerWriter; i++) {
                    int sequence = i;
                    futures.add(pool.submit(() -> firstRecorder.record(sample(sequence))));
                    futures.add(pool.submit(() -> secondRecorder.record(sample(sequence))));
                }
                for (Future<?> future : futures) {
                    future.get(30, TimeUnit.SECONDS);
                }
            } finally {
                pool.shutdownNow();
            }

            List<Long> ids = first.getJdbcTemplate()
                    .queryForList("SELECT id FROM sys_operate_log", Long.class);
            assertThat(ids).hasSize(writesPerWriter * 2).doesNotHaveDuplicates();
        }
    }

    private AuditDataSourceProvider provider(int workerId) {
        AuditDataSourceProperties properties = new AuditDataSourceProperties();
        properties.setEnabled(true);
        properties.setUrl(jdbcUrl());
        properties.setUsername(USERNAME);
        properties.setPassword(PASSWORD);
        properties.setShardCount(SHARD_COUNT);
        properties.setWorkerId(workerId);
        properties.setMaximumPoolSize(4);
        properties.setMinimumIdle(1);
        return AuditDataSourceProvider.create(properties, new MockEnvironment(), "itest");
    }

    private OperateLogRecorder recorder(AuditDataSourceProvider provider) {
        return new OperateLogRecorder(provider.getJdbcTemplate(), Runnable::run, provider.getTable(),
                new SimpleMeterRegistry(), "itest");
    }

    private OperateLog sample(int sequence) {
        return OperateLog.builder()
                .title("登录")
                .businessType(0)
                .method("com.example.Controller.login()")
                .requestMethod("POST")
                .operatorType(1)
                .operatorName("tester")
                .deptName("研发部")
                .url("/api/auth/login")
                .ip("127.0.0.1")
                .location("")
                .status(1)
                .operateTime(LocalDateTime.of(2026, 1, 1, 10, 0).plusSeconds(sequence))
                .costTime(12L)
                .authType("SESSION")
                .build();
    }

    private int countPhysical(String table) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            resultSet.next();
            return resultSet.getInt(1);
        }
    }

    /**
     * 等待 MySQL 真正接受 TCP 连接；日志出现 ready 后仍可能有短暂的握手窗口。
     *
     * @throws SQLException 30 秒内仍无法连接时抛出最后一次错误
     */
    private static void waitForConnection() throws SQLException {
        SQLException last = null;
        for (int attempt = 1; attempt <= 30; attempt++) {
            try (Connection ignored = connection()) {
                return;
            } catch (SQLException e) {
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

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(jdbcUrl(), USERNAME, PASSWORD);
    }

    private static String jdbcUrl() {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MYSQL_PORT)
                + "/" + DATABASE + "?useSSL=false&allowPublicKeyRetrieval=true"
                + "&serverTimezone=UTC&characterEncoding=utf8";
    }
}
