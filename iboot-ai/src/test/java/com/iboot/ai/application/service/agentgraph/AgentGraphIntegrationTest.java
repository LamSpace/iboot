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

package com.iboot.ai.application.service.agentgraph;

import com.iboot.ai.application.service.agent.AgentRunEvent;
import com.iboot.ai.application.service.agent.AgentRunService;
import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.domain.agent.AgentDefinition;
import com.iboot.ai.domain.agent.AgentTool;
import com.iboot.ai.domain.agent.ToolOutcome;
import com.iboot.ai.domain.agentgraph.AgentGraphDefinition;
import com.iboot.ai.domain.agentgraph.AgentGraphNode;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.AgentGraphRunRepository;
import com.iboot.ai.infrastructure.persistence.AgentRepository;
import com.iboot.ai.infrastructure.tool.AgentToolRegistry;
import com.iboot.ai.interfaces.dto.AgentGraphRunView;
import com.iboot.dbinit.SchemaMigrator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 图编排端到端集成测试。
 *
 * <p>使用 Testcontainers MySQL 与真实图运行服务/执行器/仓储，覆盖写操作暂停、跨服务实例恢复、
 * 拒绝、过期、用户隔离与 Agent 节点只读限制。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class AgentGraphIntegrationTest {

    private static final int MYSQL_PORT = 3306;

    private static final long USER_ID = 7L;

    private static final long AGENT_ID = 1L;

    @Container
    static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:8.0.45")
            .withExposedPorts(MYSQL_PORT)
            .withEnv("MYSQL_ROOT_PASSWORD", "root")
            .withEnv("MYSQL_DATABASE", "iboot_ai_graph_it")
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    private final AgentRepository agents = mock(AgentRepository.class);

    private final AgentRunService runService = mock(AgentRunService.class);

    private final AiMetrics metrics = mock(AiMetrics.class);

    private JdbcTemplate jdbc;

    private AgentGraphRunRepository repository;

    private StubTool read;

    private StubTool write;

    private StubTool summary;

    private AgentToolRegistry tools;

    private AiProperties properties;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        dataSource.setUrl("jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MYSQL_PORT)
                + "/iboot_ai_graph_it?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        dataSource.setUsername("root");
        dataSource.setPassword("root");
        migrateWithRetry(dataSource);
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM ai_agent_graph_run");
        repository = new AgentGraphRunRepository(jdbc);
        read = new StubTool("tool-read", true, "users: alice");
        write = new StubTool("tool-write", false, "backup: done");
        summary = new StubTool("tool-summary", true, "summary: done");
        tools = new AgentToolRegistry(List.of(read, write, summary));
        properties = properties();
    }

    @Test
    void pausesAtWriteAndResumesFromNewServiceInstance() {
        AgentGraphRunService first = service(toolDefinition());
        AgentGraphRunView pending = first.start(context(), "tool-demo", "请处理");

        assertThat(pending.status()).isEqualTo("PENDING_APPROVAL");
        assertThat(pending.currentNode()).isEqualTo("write");
        assertThat(pending.pendingApproval()).isNotNull();
        assertThat(read.calls.get()).isEqualTo(1);
        assertThat(write.calls.get()).isZero();

        AgentGraphRunService second = service(toolDefinition());
        AgentGraphRunView completed = second.confirm(context(), pending.runId(), true);

        assertThat(completed.status()).isEqualTo("COMPLETED");
        assertThat(completed.output()).isEqualTo("summary: done");
        assertThat(read.calls.get()).isEqualTo(1);
        assertThat(write.calls.get()).isEqualTo(1);
        assertThat(completed.nodes()).extracting(node -> node.status())
                .containsOnly("COMPLETED");
    }

    @Test
    void rejectDoesNotExecuteWrite() {
        AgentGraphRunService service = service(toolDefinition());
        AgentGraphRunView pending = service.start(context(), "tool-demo", "请处理");

        AgentGraphRunView rejected = service.confirm(context(), pending.runId(), false);

        assertThat(rejected.status()).isEqualTo("REJECTED");
        assertThat(write.calls.get()).isZero();
    }

    @Test
    void expiredWriteDoesNotExecute() {
        AgentGraphRunService service = service(toolDefinition());
        AgentGraphRunView pending = service.start(context(), "tool-demo", "请处理");
        jdbc.update("UPDATE ai_agent_graph_run SET pending_expires_at = ? WHERE id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusMinutes(1)), pending.runId());

        assertThatThrownBy(() -> service.confirm(context(), pending.runId(), true))
                .isInstanceOf(com.iboot.ai.application.service.agent.AgentRunExpiredException.class);
        assertThat(write.calls.get()).isZero();
        assertThat(service.query(context(), pending.runId()).status()).isEqualTo("EXPIRED");
    }

    @Test
    void hidesOtherUsersRun() {
        AgentGraphRunService service = service(toolDefinition());
        AgentGraphRunView pending = service.start(context(), "tool-demo", "请处理");

        AgentContext other = new AgentContext(8L, "tk-2", Set.of("ai:agent:use"), null, null,
                action -> { });
        assertThatThrownBy(() -> service.query(other, pending.runId()))
                .isInstanceOf(AgentGraphNotFoundException.class);
    }

    @Test
    void agentNodeRunsReadOnlyAndRecordsSubRun() {
        when(agents.findEnabledAgent(AGENT_ID)).thenReturn(Optional.of(agentDefinition(List.of("tool-read"))));
        when(runService.stream(any(AgentContext.class), any(AgentDefinition.class), anyString(), anyString()))
                .thenReturn(Flux.just(
                        AgentRunEvent.meta(123L, "graph", AGENT_ID, List.of()),
                        AgentRunEvent.token("hello"),
                        AgentRunEvent.done("COMPLETED", 1L, 1L)));
        AgentGraphRunService service = service(agentGraph());

        AgentGraphRunView completed = service.start(context(), "agent-demo", "你好");

        assertThat(completed.status()).isEqualTo("COMPLETED");
        assertThat(completed.output()).isEqualTo("hello");
        assertThat(completed.nodes()).singleElement()
                .satisfies(node -> assertThat(node.agentRunId()).isEqualTo(123L));
        verify(runService).stream(any(AgentContext.class), any(AgentDefinition.class), anyString(), anyString());
    }

    @Test
    void agentNodeWithWriteToolFailsClosed() {
        when(agents.findEnabledAgent(AGENT_ID)).thenReturn(Optional.of(agentDefinition(List.of("tool-write"))));
        AgentGraphRunService service = service(agentGraph());

        AgentGraphRunView failed = service.start(context(), "agent-demo", "你好");

        assertThat(failed.status()).isEqualTo("FAILED");
        assertThat(failed.nodes()).singleElement()
                .satisfies(node -> assertThat(node.errorCode()).isEqualTo("agent_write_blocked"));
        verify(runService, never()).stream(any(AgentContext.class), any(AgentDefinition.class), anyString(),
                anyString());
    }

    private AgentGraphRunService service(AgentGraphDefinition definition) {
        AgentGraphRegistry registry = new AgentGraphRegistry(List.of(definition), properties);
        AgentGraphToolNodeHandler toolHandler = new AgentGraphToolNodeHandler(tools, properties);
        AgentGraphAgentNodeHandler agentHandler = new AgentGraphAgentNodeHandler(agents, tools, runService,
                properties);
        AgentGraphExecutor executor = new AgentGraphExecutor(repository, tools, metrics,
                List.of(toolHandler, agentHandler), properties);
        TaskExecutor direct = Runnable::run;
        return new AgentGraphRunService(registry, repository, executor, metrics, direct, properties);
    }

    private AgentGraphDefinition toolDefinition() {
        return new AgentGraphDefinition("tool-demo", "工具图", "read",
                List.of(AgentGraphNode.tool("read", "tool-read", Map.of(), false),
                        AgentGraphNode.tool("write", "tool-write", Map.of(), false),
                        AgentGraphNode.tool("summary", "tool-summary", Map.of(), false)),
                Map.of("read", List.of("write"), "write", List.of("summary")));
    }

    private AgentGraphDefinition agentGraph() {
        return new AgentGraphDefinition("agent-demo", "Agent 图", "agent",
                List.of(AgentGraphNode.agent("agent", AGENT_ID, false)), Map.of());
    }

    private AgentDefinition agentDefinition(List<String> allowlist) {
        return new AgentDefinition(AGENT_ID, "agent", "demo", "你是助手", null, allowlist, List.of());
    }

    private AgentContext context() {
        return new AgentContext(USER_ID, "tk-1",
                Set.of("ai:graph:use", "ai:agent:use", "backup:record:create"),
                null, null, action -> { });
    }

    private AiProperties properties() {
        AiProperties properties = new AiProperties();
        properties.getAgent().setStepTimeoutSeconds(30);
        properties.getAgent().setMaxSteps(6);
        properties.getAgent().getGraph().setMaxAttempts(3);
        properties.getAgent().getGraph().setApprovalTtlSeconds(300);
        properties.getAgent().getGraph().setMaxOutputChars(1_000);
        properties.getAgent().getGraph().setMaxNodes(8);
        return properties;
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
     * 只读或写测试工具。
     */
    private static final class StubTool implements AgentTool {

        private final String name;

        private final boolean readOnly;

        private final String content;

        private final AtomicInteger calls = new AtomicInteger();

        private StubTool(String name, boolean readOnly, String content) {
            this.name = name;
            this.readOnly = readOnly;
            this.content = content;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public String description() {
            return name;
        }

        @Override
        public Map<String, Object> parameterSchema() {
            return Map.of("type", "object");
        }

        @Override
        public boolean readOnly() {
            return readOnly;
        }

        @Override
        public String requiredPermission() {
            return readOnly ? "ai:graph:use" : "backup:record:create";
        }

        @Override
        public ToolOutcome execute(AgentContext context, Map<String, Object> arguments) {
            calls.incrementAndGet();
            if (!readOnly && context.grant() == null) {
                return ToolOutcome.pending("需要确认");
            }
            return ToolOutcome.ok(content);
        }
    }
}
