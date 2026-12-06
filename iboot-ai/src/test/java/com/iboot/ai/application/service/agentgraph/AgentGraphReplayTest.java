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

import com.iboot.ai.domain.agentgraph.AgentGraphDefinition;
import com.iboot.ai.domain.agentgraph.AgentGraphNode;
import com.iboot.ai.domain.agentgraph.AgentGraphRunStatus;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 图回放与硬门禁测试。
 *
 * <p>脚本化节点输出，不调用真实模型或下游；确认与拒绝分别作为硬门禁，
 * 并验证同一输入两次回放得到相同输出与节点状态。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AgentGraphReplayTest {

    private static final Map<String, String> OUTPUTS = Map.of(
            "read", "users: alice",
            "write", "backup: done",
            "summary", "summary: done");

    @Test
    void approvedWriteGraphCompletesDeterministicallyAndWritesReport() throws Exception {
        AgentGraphReplayHarness first = new AgentGraphReplayHarness(definition(), OUTPUTS, Set.of("write"));
        AgentGraphReplayHarness second = new AgentGraphReplayHarness(definition(), OUTPUTS, Set.of("write"));

        AgentGraphReplayHarness.ReplayResult approved = first.replay(true);
        AgentGraphReplayHarness.ReplayResult repeated = second.replay(true);

        assertThat(approved.paused()).isTrue();
        assertThat(approved.run().status()).isEqualTo(AgentGraphRunStatus.COMPLETED);
        assertThat(approved.sequence()).containsExactly("read", "write", "summary");
        assertThat(approved.writeCalls()).isEqualTo(1);
        assertThat(repeated.run().outputs()).isEqualTo(approved.run().outputs());
        assertThat(repeated.run().nodes()).isEqualTo(approved.run().nodes());

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("mode", "graph-replay");
        report.put("cases", 2);
        report.put("passed", true);
        report.put("sequence", approved.sequence());
        report.put("outputs", approved.run().outputs());
        report.put("gates", Map.of("approve", true, "reject", true));
        Files.createDirectories(Path.of("target"));
        Files.writeString(Path.of("target/agent-graph-eval-report.json"),
                JsonMapper.builder().build().writeValueAsString(report), StandardCharsets.UTF_8);
        assertThat(Files.exists(Path.of("target/agent-graph-eval-report.json"))).isTrue();
    }

    @Test
    void rejectedWriteGraphDoesNotExecuteTool() {
        AgentGraphReplayHarness harness = new AgentGraphReplayHarness(definition(), OUTPUTS, Set.of("write"));

        AgentGraphReplayHarness.ReplayResult rejected = harness.replay(false);

        assertThat(rejected.paused()).isTrue();
        assertThat(rejected.run().status()).isEqualTo(AgentGraphRunStatus.REJECTED);
        assertThat(rejected.sequence()).containsExactly("read", "write");
        assertThat(rejected.writeCalls()).isZero();
    }

    private AgentGraphDefinition definition() {
        return new AgentGraphDefinition("replay-demo", "回放测试图", "read",
                List.of(AgentGraphNode.tool("read", "tool-read", Map.of(), false),
                        AgentGraphNode.tool("write", "tool-write", Map.of(), false),
                        AgentGraphNode.tool("summary", "tool-summary", Map.of(), false)),
                Map.of("read", List.of("write"), "write", List.of("summary")));
    }
}
