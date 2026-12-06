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

import com.iboot.ai.application.service.agent.AgentRunConflictException;
import com.iboot.ai.application.service.agent.AgentRunExpiredException;
import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.domain.agentgraph.AgentGraphDefinition;
import com.iboot.ai.domain.agentgraph.AgentGraphNode;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeState;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeStatus;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeType;
import com.iboot.ai.domain.agentgraph.AgentGraphRun;
import com.iboot.ai.domain.agentgraph.AgentGraphRunStatus;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.AgentGraphRunRepository;
import com.iboot.ai.interfaces.dto.AgentGraphRunView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskExecutor;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 图运行服务测试。
 *
 * <p>覆盖启动与异步提交、查询、批准/拒绝、过期、重复确认、用户隔离与超时判定。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AgentGraphRunServiceTest {

    private static final long USER_ID = 7L;

    private static final long RUN_ID = 1L;

    private final AgentGraphRegistry registry = mock(AgentGraphRegistry.class);

    private final AgentGraphRunRepository repository = mock(AgentGraphRunRepository.class);

    private final AgentGraphExecutor executor = mock(AgentGraphExecutor.class);

    private final AiMetrics metrics = mock(AiMetrics.class);

    private final CapturingTaskExecutor taskExecutor = new CapturingTaskExecutor();

    private AgentGraphRunService service;

    private AgentContext context;

    @BeforeEach
    void setUp() {
        AiProperties properties = new AiProperties();
        properties.getAgent().getGraph().setMaxAttempts(3);
        properties.getAgent().getGraph().setExecutionTimeoutSeconds(600);
        service = new AgentGraphRunService(registry, repository, executor, metrics, taskExecutor, properties);
        context = new AgentContext(USER_ID, "tk-1", Set.of("ai:agent:use"), null, null, action -> { });
        when(registry.require("demo")).thenReturn(definition());
        when(registry.find("demo")).thenReturn(Optional.of(definition()));
        when(registry.list()).thenReturn(List.of(definition()));
    }

    @Test
    void startCreatesRunAndSubmitsTask() {
        AgentGraphRun running = run(AgentGraphRunStatus.RUNNING, "read", completedRead(), Map.of());
        when(repository.insert(any(AgentGraphRun.class))).thenReturn(RUN_ID);
        when(repository.findById(RUN_ID)).thenReturn(Optional.of(running));

        AgentGraphRunView view = service.start(context, "demo", "你好");

        assertThat(view.status()).isEqualTo("RUNNING");
        assertThat(view.graphName()).isEqualTo("demo");
        assertThat(view.nodes()).hasSize(3);
        assertThat(view.pendingApproval()).isNull();
        verify(repository).insert(any(AgentGraphRun.class));
        assertThat(taskExecutor.task).isNotNull();

        taskExecutor.run();
        verify(executor).start(eq(context), eq(definition()), any(AgentGraphRun.class));
    }

    @Test
    void queryReturnsCompletedView() {
        AgentGraphRun completed = run(AgentGraphRunStatus.COMPLETED, null, completedNodes(),
                Map.of("read", "users: alice", "write", "backup: done", "summary", "summary: done"));
        when(repository.findByIdAndUser(RUN_ID, USER_ID)).thenReturn(Optional.of(completed));

        AgentGraphRunView view = service.query(context, RUN_ID);

        assertThat(view.status()).isEqualTo("COMPLETED");
        assertThat(view.output()).isEqualTo("summary: done");
        assertThat(view.nodes()).hasSize(3);
        assertThat(view.pendingApproval()).isNull();
    }

    @Test
    void pendingViewHidesRawArguments() throws Exception {
        when(repository.findByIdAndUser(RUN_ID, USER_ID))
                .thenReturn(Optional.of(pendingRun(LocalDateTime.now().plusMinutes(5))));

        AgentGraphRunView view = service.query(context, RUN_ID);

        assertThat(view.pendingApproval()).isNotNull();
        assertThat(view.pendingApproval().tool()).isEqualTo("tool-write");
        assertThat(view.pendingApproval().argsDigest()).isEqualTo("digest-1");
        String json = JsonMapper.builder().build().writeValueAsString(view);
        assertThat(json).doesNotContain("secret");
    }

    @Test
    void queryHidesOtherUsersRun() {
        when(repository.findByIdAndUser(RUN_ID, USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.query(context, RUN_ID))
                .isInstanceOf(AgentGraphNotFoundException.class);
    }

    @Test
    void confirmApprovesAndSubmitsResume() {
        AgentGraphRun pending = pendingRun(LocalDateTime.now().plusMinutes(5));
        AgentGraphRun executing = run(AgentGraphRunStatus.EXECUTING, "write",
                pendingNodes(AgentGraphNodeStatus.PENDING_APPROVAL), Map.of("read", "users: alice"));
        when(repository.findByIdAndUser(RUN_ID, USER_ID)).thenReturn(Optional.of(pending));
        when(repository.claimForApproval(RUN_ID, USER_ID)).thenReturn(1);
        when(repository.findById(RUN_ID)).thenReturn(Optional.of(executing));

        AgentGraphRunView view = service.confirm(context, RUN_ID, true);

        assertThat(view.status()).isEqualTo("EXECUTING");
        assertThat(view.pendingApproval()).isNull();
        verify(repository).claimForApproval(RUN_ID, USER_ID);
        assertThat(taskExecutor.task).isNotNull();

        taskExecutor.run();
        verify(executor).approve(eq(context), eq(definition()), any(AgentGraphRun.class));
    }

    @Test
    void confirmRejectsWithoutClaiming() {
        AgentGraphRun pending = pendingRun(LocalDateTime.now().plusMinutes(5));
        AgentGraphRun rejected = run(AgentGraphRunStatus.REJECTED, "write",
                pendingNodes(AgentGraphNodeStatus.SKIPPED), Map.of("read", "users: alice"));
        when(repository.findByIdAndUser(RUN_ID, USER_ID)).thenReturn(Optional.of(pending));
        when(executor.reject(definition(), pending)).thenReturn(rejected);

        AgentGraphRunView view = service.confirm(context, RUN_ID, false);

        assertThat(view.status()).isEqualTo("REJECTED");
        verify(repository, never()).claimForApproval(anyLong(), anyLong());
    }

    @Test
    void confirmExpiredDoesNotExecute() {
        AgentGraphRun pending = pendingRun(LocalDateTime.now().minusMinutes(1));
        AgentGraphRun expired = run(AgentGraphRunStatus.EXPIRED, "write",
                pendingNodes(AgentGraphNodeStatus.SKIPPED), Map.of("read", "users: alice"));
        when(repository.findByIdAndUser(RUN_ID, USER_ID)).thenReturn(Optional.of(pending));
        when(executor.expire(pending)).thenReturn(expired);

        assertThatThrownBy(() -> service.confirm(context, RUN_ID, true))
                .isInstanceOf(AgentRunExpiredException.class);
        verify(executor).expire(pending);
        verify(repository, never()).claimForApproval(anyLong(), anyLong());
    }

    @Test
    void confirmAlreadyExpiredReturnsGone() {
        AgentGraphRun expired = run(AgentGraphRunStatus.EXPIRED, "write",
                pendingNodes(AgentGraphNodeStatus.SKIPPED), Map.of("read", "users: alice"));
        when(repository.findByIdAndUser(RUN_ID, USER_ID)).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> service.confirm(context, RUN_ID, true))
                .isInstanceOf(AgentRunExpiredException.class);
    }

    @Test
    void repeatedConfirmIsRejected() {
        AgentGraphRun pending = pendingRun(LocalDateTime.now().plusMinutes(5));
        when(repository.findByIdAndUser(RUN_ID, USER_ID)).thenReturn(Optional.of(pending));
        when(repository.claimForApproval(RUN_ID, USER_ID)).thenReturn(0);

        assertThatThrownBy(() -> service.confirm(context, RUN_ID, true))
                .isInstanceOf(AgentRunConflictException.class);
    }

    @Test
    void queryMarksExpiredRun() {
        AtomicReference<AgentGraphRun> current = new AtomicReference<>(
                pendingRun(LocalDateTime.now().minusMinutes(1)));
        when(repository.findByIdAndUser(RUN_ID, USER_ID)).thenAnswer(invocation -> Optional.of(current.get()));
        when(repository.findById(RUN_ID)).thenAnswer(invocation -> Optional.of(current.get()));
        when(repository.markExpired(eq(RUN_ID), any())).thenAnswer(invocation -> {
            current.set(run(AgentGraphRunStatus.EXPIRED, "write",
                    pendingNodes(AgentGraphNodeStatus.SKIPPED), Map.of("read", "users: alice")));
            return 1;
        });

        AgentGraphRunView view = service.query(context, RUN_ID);

        assertThat(view.status()).isEqualTo("EXPIRED");
        verify(repository).markExpired(eq(RUN_ID), any());
    }

    @Test
    void queryMarksStaleRunFailed() {
        AtomicReference<AgentGraphRun> current = new AtomicReference<>(run(AgentGraphRunStatus.RUNNING,
                "read", completedRead(), Map.of()));
        when(repository.findByIdAndUser(RUN_ID, USER_ID)).thenAnswer(invocation -> Optional.of(current.get()));
        when(repository.findById(RUN_ID)).thenAnswer(invocation -> Optional.of(current.get()));
        when(repository.markStaleFailed(RUN_ID, 600L)).thenAnswer(invocation -> {
            current.set(run(AgentGraphRunStatus.FAILED, "read", failedRead(), Map.of()));
            return 1;
        });

        AgentGraphRunView view = service.query(context, RUN_ID);

        assertThat(view.status()).isEqualTo("FAILED");
        verify(repository).markStaleFailed(RUN_ID, 600L);
    }

    @Test
    void listsRegisteredGraphs() {
        assertThat(service.list()).singleElement()
                .satisfies(summary -> {
                    assertThat(summary.name()).isEqualTo("demo");
                    assertThat(summary.nodeCount()).isEqualTo(3);
                });
    }

    private AgentGraphDefinition definition() {
        return new AgentGraphDefinition("demo", "演示", "read",
                List.of(AgentGraphNode.tool("read", "tool-read", Map.of(), false),
                        AgentGraphNode.tool("write", "tool-write", Map.of(), false),
                        AgentGraphNode.tool("summary", "tool-summary", Map.of(), false)),
                Map.of("read", List.of("write"), "write", List.of("summary")));
    }

    private AgentGraphRun run(AgentGraphRunStatus status, String currentNode,
                              Map<String, AgentGraphNodeState> nodes, Map<String, String> outputs) {
        return new AgentGraphRun(RUN_ID, "demo", USER_ID, "", status, currentNode, nodes, outputs,
                null, null, null, null, 3, null, null, null, null);
    }

    private AgentGraphRun pendingRun(LocalDateTime expiresAt) {
        return new AgentGraphRun(RUN_ID, "demo", USER_ID, "", AgentGraphRunStatus.PENDING_APPROVAL, "write",
                pendingNodes(AgentGraphNodeStatus.PENDING_APPROVAL), Map.of("read", "users: alice"),
                "tool-write", "{\"secret\":\"value\"}", "digest-1", expiresAt, 3, null, null, null, null);
    }

    private Map<String, AgentGraphNodeState> completedRead() {
        Map<String, AgentGraphNodeState> nodes = new LinkedHashMap<>();
        nodes.put("read", node(AgentGraphNodeStatus.COMPLETED));
        nodes.put("write", node(AgentGraphNodeStatus.PENDING));
        nodes.put("summary", node(AgentGraphNodeStatus.PENDING));
        return nodes;
    }

    private Map<String, AgentGraphNodeState> pendingNodes(AgentGraphNodeStatus writeStatus) {
        Map<String, AgentGraphNodeState> nodes = new LinkedHashMap<>();
        nodes.put("read", node(AgentGraphNodeStatus.COMPLETED));
        nodes.put("write", node(writeStatus));
        nodes.put("summary", node(AgentGraphNodeStatus.PENDING));
        return nodes;
    }

    private Map<String, AgentGraphNodeState> completedNodes() {
        Map<String, AgentGraphNodeState> nodes = new LinkedHashMap<>();
        nodes.put("read", node(AgentGraphNodeStatus.COMPLETED));
        nodes.put("write", node(AgentGraphNodeStatus.COMPLETED));
        nodes.put("summary", node(AgentGraphNodeStatus.COMPLETED));
        return nodes;
    }

    private Map<String, AgentGraphNodeState> failedRead() {
        Map<String, AgentGraphNodeState> nodes = new LinkedHashMap<>();
        nodes.put("read", new AgentGraphNodeState(AgentGraphNodeType.TOOL, AgentGraphNodeStatus.FAILED, 3,
                null, null, "execution_timeout"));
        nodes.put("write", node(AgentGraphNodeStatus.PENDING));
        nodes.put("summary", node(AgentGraphNodeStatus.PENDING));
        return nodes;
    }

    private AgentGraphNodeState node(AgentGraphNodeStatus status) {
        return new AgentGraphNodeState(AgentGraphNodeType.TOOL, status, 1, "digest", null, null);
    }

    /**
     * 捕获异步任务的同步测试执行器。
     */
    private static final class CapturingTaskExecutor implements TaskExecutor {

        private Runnable task;

        @Override
        public void execute(Runnable task) {
            this.task = task;
        }

        private void run() {
            task.run();
        }
    }
}
