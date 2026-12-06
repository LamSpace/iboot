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
import com.iboot.ai.domain.agentgraph.AgentGraphNodeState;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeStatus;
import com.iboot.ai.domain.agentgraph.AgentGraphRun;
import com.iboot.ai.domain.agentgraph.AgentGraphRunStatus;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.AgentGraphRunRepository;
import com.iboot.ai.infrastructure.persistence.AgentRepository;
import com.iboot.ai.infrastructure.tool.AgentToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 图执行器与节点处理器测试。
 *
 * <p>覆盖顺序执行、写操作暂停/确认/拒绝/过期、只读与写工具、权限与未知工具、
 * 重试与上限、Agent 节点只读限制、配额终止与子运行记录。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AgentGraphExecutorTest {

    private static final long USER_ID = 7L;

    private static final long AGENT_ID = 1L;

    private static final long RUN_ID = 99L;

    private final AgentGraphRunRepository repository = mock(AgentGraphRunRepository.class);

    private final AgentRepository agents = mock(AgentRepository.class);

    private final AgentRunService runService = mock(AgentRunService.class);

    private final AiMetrics metrics = mock(AiMetrics.class);

    private final List<String> sequence = new ArrayList<>();

    @BeforeEach
    void setUp() {
        sequence.clear();
    }

    @Test
    void executesSequentialGraphAndPausesAtWrite() {
        SequenceTool read = new SequenceTool("tool-read", "users: alice", sequence);
        StubTool write = new StubTool("tool-write", false, 0, "backup: done");
        SequenceTool summary = new SequenceTool("tool-summary", "summary: done", sequence);
        AgentToolRegistry registry = registry(read, write, summary);
        AgentGraphDefinition definition = sequentialGraph();
        GraphExecutorFixture fixture = fixture(registry);

        AgentGraphRun pending = fixture.executor().start(context(), definition, run(definition, "请处理"));

        assertThat(pending.status()).isEqualTo(AgentGraphRunStatus.PENDING_APPROVAL);
        assertThat(pending.currentNode()).isEqualTo("write");
        assertThat(pending.outputs()).containsEntry("read", "users: alice");
        assertThat(pending.pendingTool()).isEqualTo("tool-write");
        assertThat(write.calls.get()).isZero();
        assertThat(sequence).containsExactly("tool-read");

        AgentGraphRun completed = fixture.executor().approve(context(), definition,
                pending.withStatus(AgentGraphRunStatus.EXECUTING));

        assertThat(completed.status()).isEqualTo(AgentGraphRunStatus.COMPLETED);
        assertThat(completed.currentNode()).isNull();
        assertThat(completed.outputs()).containsEntry("write", "backup: done")
                .containsEntry("summary", "summary: done");
        assertThat(write.calls.get()).isEqualTo(1);
        assertThat(sequence).containsExactly("tool-read", "tool-summary");
        verify(repository).markPending(any());
        verify(repository).markCompleted(any());
        verify(metrics).agentGraphRun("pending");
        verify(metrics).agentGraphRun("completed");
        verify(metrics).agentGraphApproval("approved");
        verify(metrics, atLeastOnce()).agentGraphNode(anyString(), anyString(), any());
    }

    @Test
    void rejectAndExpireDoNotExecuteWrite() {
        StubTool read = new StubTool("tool-read", true, 0, "users: alice");
        StubTool write = new StubTool("tool-write", false, 0, "backup: done");
        AgentToolRegistry registry = registry(read, write);
        AgentGraphDefinition definition = sequentialGraph();
        GraphExecutorFixture fixture = fixture(registry);

        AgentGraphRun pending = fixture.executor().start(context(), definition, run(definition, "请处理"));
        AgentGraphRun rejected = fixture.executor().reject(definition, pending);
        assertThat(rejected.status()).isEqualTo(AgentGraphRunStatus.REJECTED);
        assertThat(write.calls.get()).isZero();

        AgentGraphRun pendingAgain = fixture.executor().start(context(), definition,
                run(definition, "请处理"));
        AgentGraphRun expired = fixture.executor().expire(pendingAgain);
        assertThat(expired.status()).isEqualTo(AgentGraphRunStatus.EXPIRED);
        assertThat(write.calls.get()).isZero();
    }

    @Test
    void retriesReadNodeUntilSuccess() {
        StubTool flaky = new StubTool("tool-flaky", true, 1, "ok");
        AgentGraphDefinition definition = singleToolNode("tool-flaky", true);
        GraphExecutorFixture fixture = fixture(registry(flaky));

        AgentGraphRun completed = fixture.executor().start(context(), definition,
                run(definition, "请处理"));

        assertThat(completed.status()).isEqualTo(AgentGraphRunStatus.COMPLETED);
        assertThat(completed.node("read").attempts()).isEqualTo(2);
        assertThat(flaky.calls.get()).isEqualTo(2);
    }

    @Test
    void stopsAfterRetryLimitAndNonRetryableFailure() {
        StubTool alwaysFails = new StubTool("tool-flaky", true, 99, "ok");
        AgentGraphDefinition retryable = singleToolNode("tool-flaky", true);
        GraphExecutorFixture fixture = fixture(registry(alwaysFails));

        AgentGraphRun failed = fixture.executor().start(context(), retryable, run(retryable, "请处理"));
        assertThat(failed.status()).isEqualTo(AgentGraphRunStatus.FAILED);
        assertThat(failed.node("read").attempts()).isEqualTo(3);
        assertThat(alwaysFails.calls.get()).isEqualTo(3);

        StubTool nonRetryable = new StubTool("tool-flaky", true, 99, "ok");
        AgentGraphDefinition noRetry = singleToolNode("tool-flaky", false);
        AgentGraphRun stopped = fixture(registry(nonRetryable)).executor()
                .start(context(), noRetry, run(noRetry, "请处理"));
        assertThat(stopped.status()).isEqualTo(AgentGraphRunStatus.FAILED);
        assertThat(nonRetryable.calls.get()).isEqualTo(1);
    }

    @Test
    void failsClosedForUnknownToolAndPermissionDenied() {
        AgentGraphDefinition unknown = singleToolNode("missing", false);
        AgentGraphRun failed = fixture(registry()).executor().start(context(), unknown,
                run(unknown, "请处理"));
        assertThat(failed.status()).isEqualTo(AgentGraphRunStatus.FAILED);
        assertThat(failed.node("read").errorCode()).isEqualTo("tool_unavailable");

        StubTool denied = new StubTool("tool-denied", true, 0, "x");
        denied.status = ToolOutcome.Status.DENIED;
        AgentGraphDefinition deniedGraph = singleToolNode("tool-denied", false);
        AgentGraphRun deniedRun = fixture(registry(denied)).executor().start(context(), deniedGraph,
                run(deniedGraph, "请处理"));
        assertThat(deniedRun.status()).isEqualTo(AgentGraphRunStatus.FAILED);
        assertThat(deniedRun.node("read").errorCode()).isEqualTo("permission_denied");
    }

    @Test
    void missingToolPermissionFailsBeforePending() {
        StubTool write = new StubTool("tool-write", false, 0, "backup: done");
        AgentGraphDefinition definition = new AgentGraphDefinition("demo", "demo", "write",
                List.of(AgentGraphNode.tool("write", "tool-write", Map.of(), false)), Map.of());
        AgentContext restricted = new AgentContext(USER_ID, "tk-1", Set.of("ai:graph:use"),
                null, null, action -> { });

        AgentGraphRun failed = fixture(registry(write)).executor().start(restricted, definition,
                run(definition, "请处理"));

        assertThat(failed.status()).isEqualTo(AgentGraphRunStatus.FAILED);
        assertThat(failed.node("write").errorCode()).isEqualTo("permission_denied");
        assertThat(write.calls.get()).isZero();
    }

    @Test
    void retriesWriteAfterApprovalOnlyWhenRetryable() {
        StubTool flaky = new StubTool("tool-write", false, 1, "backup: done");
        AgentGraphDefinition definition = new AgentGraphDefinition("demo", "demo", "write",
                List.of(AgentGraphNode.tool("write", "tool-write", Map.of(), true)), Map.of());
        GraphExecutorFixture fixture = fixture(registry(flaky));

        AgentGraphRun pending = fixture.executor().start(context(), definition, run(definition, "请处理"));
        AgentGraphRun completed = fixture.executor().approve(context(), definition,
                pending.withStatus(AgentGraphRunStatus.EXECUTING));

        assertThat(completed.status()).isEqualTo(AgentGraphRunStatus.COMPLETED);
        assertThat(completed.node("write").attempts()).isEqualTo(2);
        assertThat(flaky.calls.get()).isEqualTo(2);

        StubTool nonRetryable = new StubTool("tool-write", false, 1, "backup: done");
        AgentGraphDefinition noRetry = new AgentGraphDefinition("demo", "demo", "write",
                List.of(AgentGraphNode.tool("write", "tool-write", Map.of(), false)), Map.of());
        AgentGraphRun pendingAgain = fixture(registry(nonRetryable)).executor()
                .start(context(), noRetry, run(noRetry, "请处理"));
        AgentGraphRun failed = fixture(registry(nonRetryable)).executor()
                .approve(context(), noRetry, pendingAgain.withStatus(AgentGraphRunStatus.EXECUTING));
        assertThat(failed.status()).isEqualTo(AgentGraphRunStatus.FAILED);
        assertThat(nonRetryable.calls.get()).isEqualTo(1);
    }

    @Test
    void agentNodeExecutesReadOnlyAndRecordsSubRun() {
        StubTool read = new StubTool("tool-read", true, 0, "users: alice");
        when(agents.findEnabledAgent(AGENT_ID)).thenReturn(Optional.of(agentDefinition(List.of("tool-read"))));
        when(runService.stream(any(AgentContext.class), any(AgentDefinition.class), anyString(), anyString()))
                .thenReturn(Flux.just(
                        AgentRunEvent.meta(123L, "graph", AGENT_ID, List.of()),
                        AgentRunEvent.token("hello"),
                        AgentRunEvent.done("COMPLETED", 1L, 1L)));
        AgentGraphDefinition definition = agentGraph(true);

        AgentGraphRun completed = fixture(registry(read)).executor().start(context(), definition,
                run(definition, "你好"));

        assertThat(completed.status()).isEqualTo(AgentGraphRunStatus.COMPLETED);
        assertThat(completed.outputs()).containsEntry("agent", "hello");
        assertThat(completed.node("agent").agentRunId()).isEqualTo(123L);
        verify(runService).stream(any(AgentContext.class), any(AgentDefinition.class), anyString(), anyString());
    }

    @Test
    void agentNodeRejectsWriteToolsBeforeRunning() {
        StubTool write = new StubTool("tool-write", false, 0, "backup: done");
        when(agents.findEnabledAgent(AGENT_ID)).thenReturn(Optional.of(agentDefinition(List.of("tool-write"))));
        AgentGraphDefinition definition = agentGraph(true);

        AgentGraphRun failed = fixture(registry(write)).executor().start(context(), definition,
                run(definition, "你好"));

        assertThat(failed.status()).isEqualTo(AgentGraphRunStatus.FAILED);
        assertThat(failed.node("agent").errorCode()).isEqualTo("agent_write_blocked");
        verify(runService, never()).stream(any(AgentContext.class), any(AgentDefinition.class), anyString(),
                anyString());
    }

    @Test
    void agentNodeQuotaExhaustionIsNotRetried() {
        StubTool read = new StubTool("tool-read", true, 0, "users: alice");
        when(agents.findEnabledAgent(AGENT_ID)).thenReturn(Optional.of(agentDefinition(List.of("tool-read"))));
        when(runService.stream(any(AgentContext.class), any(AgentDefinition.class), anyString(), anyString()))
                .thenReturn(Flux.just(AgentRunEvent.error("quota_exceeded", "配额不足", true)));
        AgentGraphDefinition definition = agentGraph(true);

        AgentGraphRun failed = fixture(registry(read)).executor().start(context(), definition,
                run(definition, "你好"));

        assertThat(failed.status()).isEqualTo(AgentGraphRunStatus.FAILED);
        assertThat(failed.node("agent").errorCode()).isEqualTo("quota_exceeded");
        assertThat(failed.node("agent").attempts()).isEqualTo(1);
    }

    private GraphExecutorFixture fixture(AgentToolRegistry registry) {
        AiProperties properties = properties();
        AgentGraphToolNodeHandler toolHandler = new AgentGraphToolNodeHandler(registry, properties);
        AgentGraphAgentNodeHandler agentHandler = new AgentGraphAgentNodeHandler(agents, registry,
                runService, properties);
        AgentGraphExecutor executor = new AgentGraphExecutor(repository, registry, metrics,
                List.of(toolHandler, agentHandler), properties);
        return new GraphExecutorFixture(executor);
    }

    private AiProperties properties() {
        AiProperties properties = new AiProperties();
        properties.getAgent().setStepTimeoutSeconds(30);
        properties.getAgent().setMaxSteps(6);
        properties.getAgent().getGraph().setMaxAttempts(3);
        properties.getAgent().getGraph().setApprovalTtlSeconds(300);
        properties.getAgent().getGraph().setMaxOutputChars(1_000);
        return properties;
    }

    private AgentToolRegistry registry(AgentTool... tools) {
        return new AgentToolRegistry(List.of(tools));
    }

    private AgentContext context() {
        return new AgentContext(USER_ID, "tk-1", Set.of("ai:graph:use", "backup:record:create"),
                null, null, action -> { });
    }

    private AgentGraphDefinition sequentialGraph() {
        return new AgentGraphDefinition("demo", "demo", "read",
                List.of(AgentGraphNode.tool("read", "tool-read", Map.of(), false),
                        AgentGraphNode.tool("write", "tool-write", Map.of(), false),
                        AgentGraphNode.tool("summary", "tool-summary", Map.of(), false)),
                Map.of("read", List.of("write"), "write", List.of("summary")));
    }

    private AgentGraphDefinition singleToolNode(String toolName, boolean retryable) {
        return new AgentGraphDefinition("demo", "demo", "read",
                List.of(AgentGraphNode.tool("read", toolName, Map.of(), retryable)), Map.of());
    }

    private AgentGraphDefinition agentGraph(boolean retryable) {
        return new AgentGraphDefinition("demo", "demo", "agent",
                List.of(AgentGraphNode.agent("agent", AGENT_ID, retryable)), Map.of());
    }

    private AgentDefinition agentDefinition(List<String> allowlist) {
        return new AgentDefinition(AGENT_ID, "agent", "demo", "你是助手", null, allowlist, List.of());
    }

    private AgentGraphRun run(AgentGraphDefinition definition, String input) {
        Map<String, AgentGraphNodeState> nodes = new LinkedHashMap<>();
        for (AgentGraphNode node : definition.nodes()) {
            nodes.put(node.name(), AgentGraphNodeState.initial(node.type()));
        }
        return new AgentGraphRun(RUN_ID, definition.name(), USER_ID, input, AgentGraphRunStatus.RUNNING,
                definition.entry(), nodes, Map.of(), null, null, null, null, 3, null, null, null, null);
    }

    private record GraphExecutorFixture(AgentGraphExecutor executor) {
    }

    /**
     * 可配置成功/失败/无权限的测试工具。
     */
    private static final class StubTool implements AgentTool {

        private final String name;

        private final boolean readOnly;

        private final int failures;

        private final String content;

        private final AtomicInteger calls = new AtomicInteger();

        private ToolOutcome.Status status = ToolOutcome.Status.OK;

        private StubTool(String name, boolean readOnly, int failures, String content) {
            this.name = name;
            this.readOnly = readOnly;
            this.failures = failures;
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
            if (status == ToolOutcome.Status.DENIED) {
                return ToolOutcome.denied("无权限");
            }
            if (!readOnly && context.grant() == null) {
                return ToolOutcome.pending("需要确认");
            }
            if (calls.get() <= failures) {
                return ToolOutcome.failed("transient");
            }
            return ToolOutcome.ok(content);
        }
    }

    /**
     * 记录调用顺序的只读测试工具。
     */
    private static final class SequenceTool implements AgentTool {

        private final String name;

        private final String content;

        private final List<String> sequence;

        private SequenceTool(String name, String content, List<String> sequence) {
            this.name = name;
            this.content = content;
            this.sequence = sequence;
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
            return true;
        }

        @Override
        public String requiredPermission() {
            return "ai:graph:use";
        }

        @Override
        public ToolOutcome execute(AgentContext context, Map<String, Object> arguments) {
            sequence.add(name);
            return ToolOutcome.ok(content);
        }
    }
}
