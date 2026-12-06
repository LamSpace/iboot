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
import com.iboot.ai.infrastructure.config.AiProperties;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 图定义注册表校验测试。
 *
 * <p>覆盖合法定义、名称重复、入口缺失、未知边、多出边、环、不可达节点与节点数上限。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AgentGraphRegistryTest {

    private final AiProperties properties = properties(8);

    @Test
    void testDemoGraphIsRegistered() {
        AgentGraphDefinition demo = new AgentGraphTestConfig().testDemoGraph();
        AgentGraphRegistry registry = new AgentGraphRegistry(List.of(demo), properties);

        assertThat(registry.require(AgentGraphTestConfig.GRAPH_NAME).nodes()).hasSize(3);
    }

    @Test
    void acceptsValidSequentialGraph() {
        AgentGraphRegistry registry = new AgentGraphRegistry(List.of(valid("demo")), properties);

        assertThat(registry.list()).hasSize(1);
        assertThat(registry.find("demo")).isPresent();
        assertThat(registry.require("demo").next("read")).isEqualTo("write");
        assertThatThrownBy(() -> registry.require("missing"))
                .isInstanceOf(AgentGraphNotFoundException.class);
    }

    @Test
    void rejectsDuplicateGraphNames() {
        assertThatThrownBy(() -> new AgentGraphRegistry(List.of(valid("demo"), valid("demo")), properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("图名称重复");
    }

    @Test
    void rejectsMissingEntry() {
        AgentGraphDefinition graph = new AgentGraphDefinition("demo", "demo", "missing",
                List.of(AgentGraphNode.tool("read", "tool-read", Map.of(), false)), Map.of());

        assertThatThrownBy(() -> new AgentGraphRegistry(List.of(graph), properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("入口节点未登记");
    }

    @Test
    void rejectsUnknownEdgeTarget() {
        AgentGraphDefinition graph = new AgentGraphDefinition("demo", "demo", "read",
                List.of(AgentGraphNode.tool("read", "tool-read", Map.of(), false)),
                Map.of("read", List.of("missing")));

        assertThatThrownBy(() -> new AgentGraphRegistry(List.of(graph), properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("出边指向未登记节点");
    }

    @Test
    void rejectsMultipleOutgoingEdges() {
        AgentGraphDefinition graph = new AgentGraphDefinition("demo", "demo", "read",
                List.of(AgentGraphNode.tool("read", "tool-read", Map.of(), false),
                        AgentGraphNode.tool("write", "tool-write", Map.of(), false),
                        AgentGraphNode.tool("summary", "tool-summary", Map.of(), false)),
                Map.of("read", List.of("write", "summary")));

        assertThatThrownBy(() -> new AgentGraphRegistry(List.of(graph), properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("只能有一条出边");
    }

    @Test
    void rejectsCycle() {
        AgentGraphDefinition graph = new AgentGraphDefinition("demo", "demo", "a",
                List.of(AgentGraphNode.tool("a", "tool-a", Map.of(), false),
                        AgentGraphNode.tool("b", "tool-b", Map.of(), false)),
                Map.of("a", List.of("b"), "b", List.of("a")));

        assertThatThrownBy(() -> new AgentGraphRegistry(List.of(graph), properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("图存在环");
    }

    @Test
    void rejectsUnreachableNode() {
        AgentGraphDefinition graph = new AgentGraphDefinition("demo", "demo", "a",
                List.of(AgentGraphNode.tool("a", "tool-a", Map.of(), false),
                        AgentGraphNode.tool("b", "tool-b", Map.of(), false),
                        AgentGraphNode.tool("c", "tool-c", Map.of(), false)),
                Map.of("a", List.of("b")));

        assertThatThrownBy(() -> new AgentGraphRegistry(List.of(graph), properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("不可达");
    }

    @Test
    void rejectsTooManyNodes() {
        AgentGraphDefinition graph = new AgentGraphDefinition("demo", "demo", "a",
                List.of(AgentGraphNode.tool("a", "tool-a", Map.of(), false),
                        AgentGraphNode.tool("b", "tool-b", Map.of(), false)),
                Map.of("a", List.of("b")));

        assertThatThrownBy(() -> new AgentGraphRegistry(List.of(graph), properties(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("节点数超过上限");
    }

    @Test
    void rejectsDuplicateNodeNames() {
        AgentGraphDefinition graph = new AgentGraphDefinition("demo", "demo", "a",
                List.of(AgentGraphNode.tool("a", "tool-a", Map.of(), false),
                        AgentGraphNode.tool("a", "tool-b", Map.of(), false)),
                Map.of());

        assertThatThrownBy(() -> new AgentGraphRegistry(List.of(graph), properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("节点名称重复");
    }

    @Test
    void rejectsInvalidNodeTypeFields() {
        AgentGraphDefinition graph = new AgentGraphDefinition("demo", "demo", "a",
                List.of(new AgentGraphNode("a", null, "tool-a", null, Map.of(), false)),
                Map.of());

        assertThatThrownBy(() -> new AgentGraphRegistry(List.of(graph), properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("节点类型不能为空");
    }

    private AgentGraphDefinition valid(String name) {
        return new AgentGraphDefinition(name, "demo", "read",
                List.of(AgentGraphNode.tool("read", "tool-read", Map.of(), false),
                        AgentGraphNode.tool("write", "tool-write", Map.of(), false),
                        AgentGraphNode.agent("summary", 1L, false)),
                Map.of("read", List.of("write"), "write", List.of("summary")));
    }

    private AiProperties properties(int maxNodes) {
        AiProperties properties = new AiProperties();
        properties.getAgent().getGraph().setMaxNodes(maxNodes);
        return properties;
    }
}
