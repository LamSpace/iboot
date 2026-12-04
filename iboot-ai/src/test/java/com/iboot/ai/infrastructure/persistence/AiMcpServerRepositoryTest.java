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

import com.iboot.ai.domain.mcp.McpServer;
import com.iboot.ai.domain.mcp.McpToolDescriptor;
import com.iboot.ai.domain.mcp.McpTransport;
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
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link AiMcpServerRepository} 的集成测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class AiMcpServerRepositoryTest {

    private static final int MYSQL_PORT = 3306;

    @Container
    static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:8.0.45")
            .withExposedPorts(MYSQL_PORT)
            .withEnv("MYSQL_ROOT_PASSWORD", "root")
            .withEnv("MYSQL_DATABASE", "iboot_ai_mcp_repo_test")
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    private JdbcTemplate jdbcTemplate;

    private AiMcpServerRepository repository;

    @BeforeEach
    void migrate() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        dataSource.setUrl("jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MYSQL_PORT)
                + "/iboot_ai_mcp_repo_test?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        dataSource.setUsername("root");
        dataSource.setPassword("root");
        migrateWithRetry(dataSource);
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.update("DELETE FROM ai_mcp_server");
        repository = new AiMcpServerRepository(jdbcTemplate);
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

    /**
     * 配置与工具快照的读写保持不变，且不出现令牌字段。
     */
    @Test
    void insertsAndReadsConfiguration() {
        long id = repository.insert(server("fake", true), "admin");

        McpServer loaded = repository.findById(id).orElseThrow();
        assertThat(loaded.name()).isEqualTo("fake");
        assertThat(loaded.transport()).isEqualTo(McpTransport.SSE);
        assertThat(loaded.enabled()).isTrue();
        assertThat(loaded.headers()).containsEntry("X-Tenant", "demo");
        assertThat(loaded.allowedTools()).containsExactlyInAnyOrder("echo", "write_note");
        assertThat(loaded.readOnlyTools()).containsExactly("echo");
        assertThat(loaded.authEnvVar()).isEqualTo("MCP_FAKE_TOKEN");
        assertThat(loaded.createdBy()).isEqualTo("admin");
    }

    /**
     * 只返回启用服务；更新后状态变化。
     */
    @Test
    void findsEnabledAndUpdatesConfiguration() {
        long enabled = repository.insert(server("enabled", true), "admin");
        repository.insert(server("disabled", false), "admin");

        assertThat(repository.findEnabled()).extracting(McpServer::name).containsExactly("enabled");

        McpServer changed = new McpServer(enabled, "enabled", "https://example.com/mcp",
                McpTransport.STREAMABLE_HTTP, false, Map.of(), null, null, null,
                Set.of("echo"), Set.of(), List.of(), null, null, null, 20, "admin", null, null);
        assertThat(repository.update(enabled, changed)).isEqualTo(1);

        McpServer loaded = repository.findById(enabled).orElseThrow();
        assertThat(loaded.enabled()).isFalse();
        assertThat(loaded.transport()).isEqualTo(McpTransport.STREAMABLE_HTTP);
        assertThat(loaded.requestTimeoutSeconds()).isEqualTo(20);
        assertThat(repository.findEnabled()).isEmpty();
    }

    /**
     * 成功刷新写入快照，失败检查保留旧快照只记录错误。
     */
    @Test
    void writesDiscoveryAndFailureWithoutLosingSnapshot() {
        long id = repository.insert(server("fake", true), "admin");
        LocalDateTime now = LocalDateTime.now().withNano(0);
        List<McpToolDescriptor> tools = List.of(new McpToolDescriptor("echo", "回显",
                Map.of("type", "object")));

        assertThat(repository.updateDiscovery(id, tools, now, now)).isEqualTo(1);
        assertThat(repository.findById(id).orElseThrow().tools()).hasSize(1);

        assertThat(repository.markCheckFailed(id, now.plusMinutes(1), "连接超时")).isEqualTo(1);
        McpServer failed = repository.findById(id).orElseThrow();
        assertThat(failed.tools()).hasSize(1);
        assertThat(failed.lastError()).isEqualTo("连接超时");
        assertThat(failed.reachable()).isFalse();
    }

    /**
     * 同名服务不能重复，逻辑删除后可以重名。
     */
    @Test
    void enforcesNameUniqueness() {
        long id = repository.insert(server("fake", true), "admin");
        assertThatThrownBy(() -> repository.insert(server("fake", false), "admin"))
                .isInstanceOf(DuplicateKeyException.class);

        assertThat(repository.softDelete(id)).isEqualTo(1);
        repository.insert(server("fake", false), "admin");
        assertThat(repository.findAll()).hasSize(1);
    }

    private McpServer server(String name, boolean enabled) {
        return new McpServer(null, name, "https://example.com/sse", McpTransport.SSE, enabled,
                Map.of("X-Tenant", "demo"), "Authorization", "MCP_FAKE_TOKEN", "Bearer ",
                Set.of("echo", "write_note"), Set.of("echo"), List.of(), null, null, null, 30,
                "admin", null, null);
    }
}
