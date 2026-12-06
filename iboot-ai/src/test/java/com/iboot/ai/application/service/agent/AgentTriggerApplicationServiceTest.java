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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.task.TaskExecutor;
import reactor.core.publisher.Flux;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 声明式触发应用服务测试。
 *
 * <p>覆盖正常触发、无定义、幂等、写工具拒绝、配额失败、来源不匹配与只读运行。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AgentTriggerApplicationServiceTest {

    private static final long USER_ID = 7L;

    private static final long AGENT_ID = 1L;

    private static final long TRIGGER_ID = 10L;

    private static final long RUN_ID = 20L;

    private AiProperties properties;

    private AgentTriggerRepository triggerRepository;

    private AgentRepository agentRepository;

    private AgentToolRegistry tools;

    private AgentRunService runService;

    private AiMetrics metrics;

    private AgentTriggerApplicationService service;

    private StubTool readTool;

    private StubTool writeTool;

    @BeforeEach
    void setUp() {
        properties = new AiProperties();
        properties.getAgent().getTriggers().setEnabled(true);
        AiProperties.Agent.TriggerDefinition definition = new AiProperties.Agent.TriggerDefinition();
        definition.setEvent("APPROVAL_APPROVED");
        definition.setSource("workflow");
        definition.setAgentId(AGENT_ID);
        definition.setPromptTemplate("请分析 {{applicationId}}");
        definition.setRequiredPermission("ai:agent:use");
        AiProperties.Agent.TriggerDefinition jobFailed = new AiProperties.Agent.TriggerDefinition();
        jobFailed.setEvent("JOB_FAILED");
        jobFailed.setSource("job");
        jobFailed.setAgentId(AGENT_ID);
        jobFailed.setPromptTemplate("请分析任务 {{jobId}} 的日志 {{logId}}");
        jobFailed.setRequiredPermission("job:log");
        properties.getAgent().getTriggers().setDefinitions(List.of(definition, jobFailed));

        triggerRepository = mock(AgentTriggerRepository.class);
        agentRepository = mock(AgentRepository.class);
        tools = mock(AgentToolRegistry.class);
        runService = mock(AgentRunService.class);
        metrics = mock(AiMetrics.class);
        TaskExecutor executor = Runnable::run;
        service = new AgentTriggerApplicationService(properties, triggerRepository, agentRepository,
                tools, runService, metrics, executor);
        readTool = new StubTool("query_approval_detail", true);
        writeTool = new StubTool("approve_leave", false);
    }

    @Test
    @DisplayName("正常触发启动运行并记录完成")
    void acceptsAndRunsReadOnlyAgent() {
        when(agentRepository.findEnabledAgent(AGENT_ID))
                .thenReturn(Optional.of(agent("query_approval_detail")));
        when(tools.allowed(any())).thenReturn(List.of(readTool));
        when(triggerRepository.insert(any())).thenReturn(TRIGGER_ID);
        when(triggerRepository.markRunning(TRIGGER_ID, RUN_ID)).thenReturn(1);
        when(runService.start(any(), any(), anyString(), anyString())).thenReturn(new AgentRunService.StartedRun(
                RUN_ID, Flux.just(AgentRunEvent.meta(RUN_ID, "trigger-" + TRIGGER_ID, AGENT_ID, List.of()),
                        AgentRunEvent.token("分析完成"), AgentRunEvent.done("COMPLETED", 1, 1))));

        AgentTriggerResult result = service.trigger(context(), "iboot-workflow", request("APPROVAL_APPROVED"));

        assertThat(result.noop()).isFalse();
        assertThat(result.triggerId()).isEqualTo(TRIGGER_ID);
        assertThat(result.runId()).isEqualTo(RUN_ID);
        assertThat(result.status()).isEqualTo(AgentTriggerStatus.RECEIVED);
        verify(triggerRepository).markRunning(TRIGGER_ID, RUN_ID);
        verify(triggerRepository).markFinished(TRIGGER_ID, AgentTriggerStatus.COMPLETED, "分析完成", null);
        verify(metrics).agentTrigger("workflow", "APPROVAL_APPROVED", "accepted");
        verify(metrics).agentTriggerRun("workflow", "APPROVAL_APPROVED", "completed");
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(runService).start(any(), any(), anyString(), prompt.capture());
        assertThat(prompt.getValue()).contains("42");
    }

    @Test
    @DisplayName("未配置事件返回无操作")
    void noDefinitionReturnsNoop() {
        properties.getAgent().getTriggers().setDefinitions(List.of());

        AgentTriggerResult result = service.trigger(context(), "iboot-workflow", request("APPROVAL_APPROVED"));

        assertThat(result.noop()).isTrue();
        verify(triggerRepository, never()).insert(any());
    }

    @Test
    @DisplayName("重复幂等键返回已有记录")
    void duplicateEventIdReturnsExisting() {
        AgentTriggerRecord existing = new AgentTriggerRecord(TRIGGER_ID, "evt-1", "workflow",
                "APPROVAL_APPROVED", "42", AGENT_ID, USER_ID, "user", String.valueOf(USER_ID),
                RUN_ID, AgentTriggerStatus.COMPLETED,
                "ok", null, LocalDateTime.now(), LocalDateTime.now());
        when(triggerRepository.findByEventId("evt-1")).thenReturn(Optional.of(existing));

        AgentTriggerResult result = service.trigger(context(), "iboot-workflow", request("APPROVAL_APPROVED"));

        assertThat(result.triggerId()).isEqualTo(TRIGGER_ID);
        assertThat(result.status()).isEqualTo(AgentTriggerStatus.COMPLETED);
        verify(triggerRepository, never()).insert(any());
        verify(metrics).agentTrigger("workflow", "APPROVAL_APPROVED", "duplicate");
    }

    @Test
    @DisplayName("含写工具的智能体被拒绝")
    void rejectsWriteToolAgent() {
        when(agentRepository.findEnabledAgent(AGENT_ID))
                .thenReturn(Optional.of(agent("approve_leave")));
        when(tools.allowed(any())).thenReturn(List.of(writeTool));

        assertThatThrownBy(() -> service.trigger(context(), "iboot-workflow", request("APPROVAL_APPROVED")))
                .isInstanceOfSatisfying(AgentTriggerException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(409);
                    assertThat(exception.getCode()).isEqualTo("agent_trigger_requires_read_only");
                });
        verify(triggerRepository, never()).insert(any());
    }

    @Test
    @DisplayName("运行中的配额失败记录为失败")
    void quotaFailureMarksTriggerFailed() {
        when(agentRepository.findEnabledAgent(AGENT_ID))
                .thenReturn(Optional.of(agent("query_approval_detail")));
        when(tools.allowed(any())).thenReturn(List.of(readTool));
        when(triggerRepository.insert(any())).thenReturn(TRIGGER_ID);
        when(runService.start(any(), any(), anyString(), anyString())).thenReturn(new AgentRunService.StartedRun(
                RUN_ID, Flux.just(AgentRunEvent.meta(RUN_ID, "trigger-" + TRIGGER_ID, AGENT_ID, List.of()),
                        AgentRunEvent.error("quota_exceeded", "配额不足", false))));

        service.trigger(context(), "iboot-workflow", request("APPROVAL_APPROVED"));

        verify(triggerRepository).markFinished(TRIGGER_ID, AgentTriggerStatus.FAILED, null, "quota_exceeded");
    }

    @Test
    @DisplayName("事件来源与调用方不匹配时拒绝")
    void rejectsSourceMismatch() {
        assertThatThrownBy(() -> service.trigger(context(), "iboot-job", request("APPROVAL_APPROVED")))
                .isInstanceOfSatisfying(AgentTriggerException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(400);
                    assertThat(exception.getCode()).isEqualTo("event_source_mismatch");
                });
    }

    @Test
    @DisplayName("未知调用方被拒绝")
    void rejectsUnknownCaller() {
        assertThatThrownBy(() -> service.trigger(context(), "iboot-other", request("APPROVAL_APPROVED")))
                .isInstanceOfSatisfying(AgentTriggerException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(403);
                    assertThat(exception.getCode()).isEqualTo("caller_not_allowed");
                });
    }

    @Test
    @DisplayName("服务主体任务失败触发记录主体字段")
    void servicePrincipalJobFailureRecordsPrincipal() {
        when(agentRepository.findEnabledAgent(AGENT_ID))
                .thenReturn(Optional.of(agent("query_approval_detail")));
        when(tools.allowed(any())).thenReturn(List.of(readTool));
        when(triggerRepository.insert(any())).thenReturn(TRIGGER_ID);
        when(triggerRepository.markRunning(TRIGGER_ID, RUN_ID)).thenReturn(1);
        when(runService.start(any(), any(), anyString(), anyString())).thenReturn(new AgentRunService.StartedRun(
                RUN_ID, Flux.just(AgentRunEvent.meta(RUN_ID, "trigger-" + TRIGGER_ID, AGENT_ID, List.of()),
                        AgentRunEvent.token("分析完成"), AgentRunEvent.done("COMPLETED", 1, 1))));

        service.trigger(serviceContext(), "iboot-job", jobRequest());

        ArgumentCaptor<AgentTriggerRecord> record = ArgumentCaptor.forClass(AgentTriggerRecord.class);
        verify(triggerRepository).insert(record.capture());
        assertThat(record.getValue().userId()).isZero();
        assertThat(record.getValue().principalType()).isEqualTo("service");
        assertThat(record.getValue().principalId()).isEqualTo("iboot-job");
    }

    @Test
    @DisplayName("服务主体不能上报审批事件")
    void servicePrincipalCannotTriggerApprovalEvent() {
        assertThatThrownBy(() -> service.trigger(serviceContext(), "iboot-job",
                request("APPROVAL_APPROVED")))
                .isInstanceOf(AgentTriggerException.class);
        verify(triggerRepository, never()).insert(any());
    }

    @Test
    @DisplayName("job:log 用户可查询任务服务主体记录")
    void jobLogUserCanListServiceRecords() {
        AgentTriggerRecord record = serviceRecord();
        when(triggerRepository.findBySourceRef("job", "42", USER_ID, true))
                .thenReturn(List.of(record));

        List<com.iboot.ai.interfaces.dto.AgentTriggerView> views =
                service.list(contextWith("job:log"), "job", "42");

        assertThat(views).hasSize(1);
        assertThat(views.get(0).principalType()).isEqualTo("service");
        assertThat(views.get(0).principalId()).isEqualTo("iboot-job");
    }

    @Test
    @DisplayName("无 job:log 用户不能查看服务主体记录")
    void userWithoutJobLogCannotFindServiceRecord() {
        when(triggerRepository.findById(TRIGGER_ID)).thenReturn(Optional.of(serviceRecord()));

        assertThatThrownBy(() -> service.find(context(), TRIGGER_ID))
                .isInstanceOfSatisfying(AgentTriggerException.class,
                        exception -> assertThat(exception.getStatus()).isEqualTo(404));
    }

    private AgentContext context() {
        return AgentContext.start(USER_ID, "token", Set.of("ai:agent:use"), action -> { });
    }

    private AgentContext contextWith(String... permissions) {
        return AgentContext.start(USER_ID, "token", Set.of(permissions), action -> { });
    }

    private AgentContext serviceContext() {
        return AgentContext.start(0L, "service-token",
                Set.of("ai:agent:use", "job:list", "job:log"), action -> { });
    }

    private AgentTriggerRequest jobRequest() {
        return new AgentTriggerRequest("JOB_FAILED", "42", "job:failed:42:99",
                Map.of("jobId", "42", "logId", "99"));
    }

    private AgentTriggerRecord serviceRecord() {
        return new AgentTriggerRecord(TRIGGER_ID, "job:failed:42:99", "job", "JOB_FAILED", "42",
                AGENT_ID, 0L, "service", "iboot-job", RUN_ID, AgentTriggerStatus.COMPLETED,
                "分析完成", null, LocalDateTime.now(), LocalDateTime.now());
    }

    private AgentTriggerRequest request(String event) {
        return new AgentTriggerRequest(event, "42", "evt-1", Map.of("applicationId", "42"));
    }

    private AgentDefinition agent(String tool) {
        return new AgentDefinition(AGENT_ID, "测试智能体", "desc", "system", null, List.of(tool));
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
