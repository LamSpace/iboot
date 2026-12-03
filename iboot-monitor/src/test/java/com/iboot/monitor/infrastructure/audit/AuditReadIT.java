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

package com.iboot.monitor.infrastructure.audit;

import com.iboot.kernel.logging.AuditDataSourceProperties;
import com.iboot.kernel.logging.AuditDataSourceProvider;
import com.iboot.kernel.logging.OperateLog;
import com.iboot.kernel.logging.OperateLogRecorder;
import com.iboot.monitor.infrastructure.audit.mapper.OperateLogMapper;
import com.iboot.monitor.infrastructure.config.AuditMyBatisConfig;
import com.iboot.monitor.infrastructure.interceptor.DataScopeInterceptor;
import com.iboot.monitor.infrastructure.persistence.po.OperateLogPO;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 操作日志审计读路径的集成测试。
 *
 * <p>用 Testcontainers MySQL 建 legacy + 4 张分片表，经 {@link AuditMyBatisConfig} 构造真实
 * {@link SqlSessionFactory}，验证 monitor 的 Mapper 能合并读取旧记录与新分片记录，并覆盖
 * 分页、聚合、导出与按时间删除。数据权限拦截器在这里用 mock 替代，SQL 改写本身由既有
 * 拦截器测试覆盖。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class AuditReadIT {

    private static final int MYSQL_PORT = 3306;

    private static final String DATABASE = "iboot_test";

    private static final String USERNAME = "root";

    private static final String PASSWORD = "root";

    private static final int SHARD_COUNT = 4;

    private static final long LEGACY_MAX_ID = 1000L;

    @Container
    static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:8.0.45")
            .withExposedPorts(MYSQL_PORT)
            .withEnv("MYSQL_ROOT_PASSWORD", PASSWORD)
            .withEnv("MYSQL_DATABASE", DATABASE)
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    private static AuditDataSourceProvider provider;

    private static SqlSessionFactory sessionFactory;

    /**
     * 建表并构造审计数据源与 MyBatis 工厂。
     *
     * @throws SQLException 建表或连接失败时抛出
     */
    @BeforeAll
    static void setUp() throws Exception {
        waitForConnection();
        createTables();

        AuditDataSourceProperties properties = new AuditDataSourceProperties();
        properties.setEnabled(true);
        properties.setUrl(jdbcUrl());
        properties.setUsername(USERNAME);
        properties.setPassword(PASSWORD);
        properties.setShardCount(SHARD_COUNT);
        properties.setWorkerId(1);
        properties.setMaximumPoolSize(4);
        properties.setMinimumIdle(1);
        properties.setLegacyTable("sys_operate_log_legacy");
        properties.setLegacyMaxId(LEGACY_MAX_ID);
        provider = AuditDataSourceProvider.create(properties, new MockEnvironment(), "itest");
        assertThat(provider.isAvailable()).isTrue();

        @SuppressWarnings("unchecked")
        ObjectProvider<AuditDataSourceProvider> lookup = mock(ObjectProvider.class);
        when(lookup.getIfAvailable()).thenReturn(provider);
        DataScopeInterceptor interceptor = mock(DataScopeInterceptor.class);
        when(interceptor.plugin(any())).thenAnswer(invocation -> invocation.getArgument(0));
        sessionFactory = new AuditMyBatisConfig().auditSqlSessionFactory(
                mock(DataSource.class), lookup, interceptor);
    }

    /**
     * 关闭审计数据源。
     */
    @AfterAll
    static void tearDown() {
        if (provider != null) {
            provider.close();
        }
    }

    /**
     * 每个用例前清空分片并写入 3 条 legacy 记录。
     *
     * @throws SQLException 清理或写入失败时抛出
     */
    @BeforeEach
    void seedLegacyRows() throws SQLException {
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            for (int i = 0; i < SHARD_COUNT; i++) {
                statement.execute("TRUNCATE TABLE sys_operate_log_" + i);
            }
            statement.execute("TRUNCATE TABLE sys_operate_log_legacy");
            for (int i = 1; i <= 3; i++) {
                statement.executeUpdate("INSERT INTO sys_operate_log_legacy "
                        + "(id, title, status, operate_time) VALUES ("
                        + i + ", 'old-" + i + "', 1, '2026-01-01 10:00:00')");
            }
        }
        OperateLogRecorder recorder = new OperateLogRecorder(
                provider.getJdbcTemplate(), Runnable::run, provider.getTable(),
                new SimpleMeterRegistry(), "itest");
        LocalDateTime base = LocalDateTime.of(2026, 1, 1, 10, 0);
        for (int i = 0; i < 10; i++) {
            recorder.record(OperateLog.builder()
                    .title("new-" + i)
                    .businessType(0)
                    .method("com.example.Controller.audit()")
                    .requestMethod("POST")
                    .operatorType(1)
                    .operatorName("tester")
                    .deptName("研发部")
                    .url("/api/auth/login")
                    .ip("127.0.0.1")
                    .location("")
                    .status(1)
                    .operateTime(base.plusSeconds(i))
                    .costTime(12L)
                    .authType("SESSION")
                    .build());
        }
    }

    /**
     * 列表、详情、分页、条件查询、导出与聚合必须覆盖 legacy 与全部分片。
     */
    @Test
    void readsLegacyAndShardedRows() {
        try (SqlSession session = sessionFactory.openSession(true)) {
            OperateLogMapper mapper = session.getMapper(OperateLogMapper.class);

            List<OperateLogPO> page = mapper.selectPage(0, 20);
            assertThat(page).hasSize(13);
            assertThat(page).anySatisfy(row -> assertThat(row.getTitle()).startsWith("old-"));
            assertThat(page).anySatisfy(row -> assertThat(row.getTitle()).startsWith("new-"));

            OperateLogPO legacy = mapper.selectById(1L);
            assertThat(legacy).isNotNull();
            assertThat(legacy.getTitle()).isEqualTo("old-1");

            List<Long> newIds = provider.getJdbcTemplate().queryForList(
                    "SELECT id FROM sys_operate_log WHERE title LIKE 'new-%'", Long.class);
            assertThat(newIds).hasSize(10);
            assertThat(mapper.selectById(newIds.get(0)).getTitle()).startsWith("new-");

            assertThat(mapper.count()).isEqualTo(13L);
            assertThat(mapper.selectPageByCondition("old", null, null, null, null, null, 0, 20))
                    .hasSize(3);
            assertThat(mapper.countByCondition("new", null, null, null, null, null)).isEqualTo(10L);
            assertThat(mapper.selectAllByCondition(null, null, null, null, null, null)).hasSize(13);

            LocalDateTime start = LocalDateTime.of(2026, 1, 1, 0, 0);
            LocalDateTime end = LocalDateTime.of(2026, 1, 2, 0, 0);
            assertThat(mapper.countByDate(start, end)).singleElement()
                    .satisfies(row -> assertThat(((Number) row.get("count")).longValue()).isEqualTo(13L));
            assertThat(mapper.countByHour(start, end)).singleElement()
                    .satisfies(row -> assertThat(((Number) row.get("count")).longValue()).isEqualTo(13L));
            Map<String, Object> status = mapper.countByStatus(start, end);
            assertThat(((Number) status.get("total")).longValue()).isEqualTo(13L);
        }
    }

    /**
     * 按时间删除必须广播到 legacy 与全部分片。
     */
    @Test
    void deletesAcrossLegacyAndShards() {
        try (SqlSession session = sessionFactory.openSession(true)) {
            OperateLogMapper mapper = session.getMapper(OperateLogMapper.class);

            int deleted = mapper.deleteBeforeDate(LocalDateTime.of(2027, 1, 1, 0, 0));

            assertThat(deleted).isEqualTo(13);
            assertThat(mapper.count()).isZero();
        }
    }

    /**
     * 清空操作日志时前端不传日期，{@code null} 必须删除 legacy 与全部分片的所有记录。
     */
    @Test
    void deletesAllRowsWhenBeforeDateIsNull() {
        try (SqlSession session = sessionFactory.openSession(true)) {
            OperateLogMapper mapper = session.getMapper(OperateLogMapper.class);

            int deleted = mapper.deleteBeforeDate(null);

            assertThat(deleted).isEqualTo(13);
            assertThat(mapper.count()).isZero();
        }
    }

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

    private static void createTables() throws SQLException {
        String columns = "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, "
                + "title VARCHAR(50), business_type TINYINT, method VARCHAR(100), "
                + "request_method VARCHAR(10), operator_type TINYINT, operator_name VARCHAR(50), "
                + "dept_name VARCHAR(50), dept_id BIGINT, url VARCHAR(255), ip VARCHAR(50), "
                + "location VARCHAR(255), param TEXT, result TEXT, status TINYINT NOT NULL, "
                + "error_msg TEXT, operate_time DATETIME NOT NULL, "
                + "deleted TINYINT NOT NULL DEFAULT 0, cost_time BIGINT, "
                + "auth_type VARCHAR(16) NOT NULL DEFAULT 'SESSION', "
                + "KEY idx_operate_time (operate_time)";
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS sys_operate_log_legacy");
            statement.execute("CREATE TABLE sys_operate_log_legacy (" + columns
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            for (int i = 0; i < SHARD_COUNT; i++) {
                statement.execute("DROP TABLE IF EXISTS sys_operate_log_" + i);
                statement.execute("CREATE TABLE sys_operate_log_" + i + " LIKE sys_operate_log_legacy");
                statement.execute("ALTER TABLE sys_operate_log_" + i + " MODIFY id BIGINT NOT NULL");
            }
        }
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
