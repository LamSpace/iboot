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

package com.iboot.ai.application.service.agent;

import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.domain.agent.AgentDefinition;
import com.iboot.ai.domain.agent.AgentTool;
import com.iboot.ai.domain.agent.AgentTriggerRecord;
import com.iboot.ai.domain.agent.AgentTriggerStatus;
import com.iboot.ai.domain.agent.ToolOutcome;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.AgentRepository;
import com.iboot.ai.infrastructure.persistence.AgentTriggerRepository;
import com.iboot.ai.infrastructure.tool.AgentToolRegistry;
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

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 声明式触发的端到端集成测试。
 *
 * <p>使用 Testcontainers MySQL 与真实触发表/仓储，覆盖正常完成、幂等、写工具拒绝、
 * 配额失败与会话撤销；模型运行由固定事件流替代。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class AgentTriggerIntegrationTest {

    private static final int MYSQL_PORT = 3306;

    private static final long USER_ID = 7L;

    private static final long AGENT_ID = 1L;

    private static final long TRIGGER_ID = 10L;

    private static final long RUN_ID = 20L;

    @Container
    static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:8.0.45")
            .withExposedPorts(MYSQL_PORT)
            .withEnv("MYSQL_ROOT_PASSWORD", "root")
            .withEnv("MYSQL_DATABASE", "iboot_ai_trigger_it")
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    private JdbcTemplate jdbc;

    private AgentTriggerRepository repository;

    private AgentRepository agentRepository;

    private AgentToolRegistry tools;

    private AgentRunService runService;

    private AgentTriggerApplicationService service;

    private StubTool readTool;

    private StubTool writeTool;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        dataSource.setUrl("jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MYSQL_PORT)
                + "/iboot_ai_trigger_it?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        dataSource.setUsername("root");
        dataSource.setPassword("root");
        migrateWithRetry(dataSource);
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM ai_agent_trigger_run");
        repository = new AgentTriggerRepository(jdbc);
        agentRepository = mock(AgentRepository.class);
        tools = mock(AgentToolRegistry.class);
        runService = mock(AgentRunService.class);
        AiProperties properties = properties();
        TaskExecutor executor = Runnable::run;
        service = new AgentTriggerApplicationService(properties, repository, agentRepository,
                tools, runService, mock(AiMetrics.class), executor);
        readTool = new StubTool("query_approval_detail", true);
        writeTool = new StubTool("approve_leave", false);
    }

    @Test
    void completesAndPersistsResult() {
        stubAgent("query_approval_detail", List.of(readTool));
        when(runService.start(any(), any(), anyString(), anyString())).thenReturn(new AgentRunService.StartedRun(
                RUN_ID, Flux.just(AgentRunEvent.meta(RUN_ID, "trigger", AGENT_ID, List.of()),
                        AgentRunEvent.token("分析完成"), AgentRunEvent.done("COMPLETED", 1, 1))));

        AgentTriggerResult result = service.trigger(context(), "iboot-workflow", request());

        AgentTriggerRecord record = repository.findByEventId("evt-1").orElseThrow();
        assertThat(result.triggerId()).isEqualTo(record.id());
        assertThat(result.runId()).isEqualTo(RUN_ID);
        assertThat(record.status()).isEqualTo(AgentTriggerStatus.COMPLETED);
        assertThat(record.runId()).isEqualTo(RUN_ID);
        assertThat(record.resultText()).isEqualTo("分析完成");
    }

    @Test
    void duplicateEventIdProducesOneRecord() {
        stubAgent("query_approval_detail", List.of(readTool));
        when(runService.start(any(), any(), anyString(), anyString())).thenReturn(new AgentRunService.StartedRun(
                RUN_ID, Flux.just(AgentRunEvent.meta(RUN_ID, "trigger", AGENT_ID, List.of()),
                        AgentRunEvent.done("COMPLETED", 1, 1))));

        AgentTriggerResult first = service.trigger(context(), "iboot-workflow", request());
        AgentTriggerResult second = service.trigger(context(), "iboot-workflow", request());

        assertThat(second.triggerId()).isEqualTo(first.triggerId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_agent_trigger_run", Integer.class)).isEqualTo(1);
    }

    @Test
    void rejectsWriteToolAgent() {
        stubAgent("approve_leave", List.of(writeTool));

        assertThatThrownBy(() -> service.trigger(context(), "iboot-workflow", request()))
                .isInstanceOfSatisfying(AgentTriggerException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(409);
                    assertThat(exception.getCode()).isEqualTo("agent_trigger_requires_read_only");
                });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_agent_trigger_run", Integer.class)).isZero();
    }

    @Test
    void quotaFailureMarksFailed() {
        stubAgent("query_approval_detail", List.of(readTool));
        when(runService.start(any(), any(), anyString(), anyString())).thenReturn(new AgentRunService.StartedRun(
                RUN_ID, Flux.just(AgentRunEvent.meta(RUN_ID, "trigger", AGENT_ID, List.of()),
                        AgentRunEvent.error("quota_exceeded", "配额不足", false))));

        service.trigger(context(), "iboot-workflow", request());

        AgentTriggerRecord record = repository.findByEventId("evt-1").orElseThrow();
        assertThat(record.status()).isEqualTo(AgentTriggerStatus.FAILED);
        assertThat(record.errorCode()).isEqualTo("quota_exceeded");
    }

    @Test
    void sessionRevocationMarksFailed() {
        stubAgent("query_approval_detail", List.of(readTool));
        when(runService.start(any(), any(), anyString(), anyString())).thenReturn(new AgentRunService.StartedRun(
                RUN_ID, Flux.just(AgentRunEvent.meta(RUN_ID, "trigger", AGENT_ID, List.of()),
                        AgentRunEvent.error("tool_failed", "会话已失效", false))));

        service.trigger(context(), "iboot-workflow", request());

        AgentTriggerRecord record = repository.findByEventId("evt-1").orElseThrow();
        assertThat(record.status()).isEqualTo(AgentTriggerStatus.FAILED);
        assertThat(record.errorCode()).isEqualTo("tool_failed");
    }

    private void stubAgent(String tool, List<AgentTool> allowed) {
        when(agentRepository.findEnabledAgent(AGENT_ID))
                .thenReturn(Optional.of(new AgentDefinition(AGENT_ID, "测试", "desc", "system", null, List.of(tool))));
        when(tools.allowed(any())).thenReturn(allowed);
    }

    private AgentContext context() {
        return AgentContext.start(USER_ID, "token", Set.of("ai:agent:use"), action -> { });
    }

    private AgentTriggerRequest request() {
        return new AgentTriggerRequest("APPROVAL_APPROVED", "42", "evt-1",
                Map.of("applicationId", "42"));
    }

    private AiProperties properties() {
        AiProperties properties = new AiProperties();
        properties.getAgent().getTriggers().setEnabled(true);
        AiProperties.Agent.TriggerDefinition definition = new AiProperties.Agent.TriggerDefinition();
        definition.setEvent("APPROVAL_APPROVED");
        definition.setSource("workflow");
        definition.setAgentId(AGENT_ID);
        definition.setPromptTemplate("请分析 {{applicationId}}");
        definition.setRequiredPermission("ai:agent:use");
        properties.getAgent().getTriggers().setDefinitions(List.of(definition));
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

    private record StubTool(String name, boolean readOnly) implements AgentTool {

        @Override
        public String description() {
            return name;
        }

        @Override
        public Map<String, Object> parameterSchema() {
            return Map.of("type", "object");
        }

        @Override
        public String requiredPermission() {
            return "ai:agent:use";
        }

        @Override
        public ToolOutcome execute(AgentContext context, Map<String, Object> arguments) {
            return ToolOutcome.ok("ok");
        }
    }
}
