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

package com.iboot.ai.domain.agentgraph;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 图定义。
 *
 * <p>由代码注册；{@code edges} 的键是源节点，值是有序的下一节点列表。
 * v1 只允许每个节点至多一条出边；注册表负责校验入口、边、环与节点数上限。
 *
 * @param name        图名称
 * @param description 图描述
 * @param entry       入口节点
 * @param nodes       节点列表
 * @param edges       节点到下一节点列表的映射
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentGraphDefinition(String name, String description, String entry,
                                   List<AgentGraphNode> nodes, Map<String, List<String>> edges) {

    /**
     * 复制节点与边集合，避免调用方修改定义。
     */
    public AgentGraphDefinition {
        nodes = List.copyOf(nodes);
        Map<String, List<String>> copy = new LinkedHashMap<>();
        if (edges != null) {
            edges.forEach((key, value) -> copy.put(key, List.copyOf(value)));
        }
        edges = Map.copyOf(copy);
    }

    /**
     * 返回节点名到节点的映射。
     *
     * @return 有序节点映射
     */
    public Map<String, AgentGraphNode> nodeMap() {
        Map<String, AgentGraphNode> map = new LinkedHashMap<>();
        for (AgentGraphNode node : nodes) {
            map.put(node.name(), node);
        }
        return map;
    }

    /**
     * 按名称查找节点。
     *
     * @param nodeName 节点名
     * @return 节点；不存在时为空
     */
    public Optional<AgentGraphNode> node(String nodeName) {
        return nodes.stream().filter(node -> node.name().equals(nodeName)).findFirst();
    }

    /**
     * 返回指定节点的下一节点。
     *
     * @param nodeName 节点名
     * @return 下一节点名；终点或节点不存在时为 {@code null}
     */
    public String next(String nodeName) {
        List<String> next = edges.get(nodeName);
        if (next == null || next.isEmpty()) {
            return null;
        }
        return next.getFirst();
    }

    /**
     * 返回指定节点的全部出边。
     *
     * @param nodeName 节点名
     * @return 出边列表；没有出边时为空列表
     */
    public List<String> outgoing(String nodeName) {
        return edges.getOrDefault(nodeName, List.of());
    }

    /**
     * 返回终点节点。
     *
     * @return 从入口沿单出边到达的最后一个节点；定义非法时可能返回入口
     */
    public String terminal() {
        String current = entry;
        String next = next(current);
        while (next != null) {
            current = next;
            next = next(current);
        }
        return current;
    }

}
