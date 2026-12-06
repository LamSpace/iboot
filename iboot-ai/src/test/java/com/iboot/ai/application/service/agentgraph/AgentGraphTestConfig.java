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
import com.iboot.ai.infrastructure.tool.admin.QueryUsersTool;
import com.iboot.ai.infrastructure.tool.admin.TriggerBackupTool;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.List;
import java.util.Map;

/**
 * 图编排测试定义。
 *
 * <p>注册一个三节点示例图：只读查询用户 → 写操作触发备份 → Agent 汇总。
 * 只用于测试作用域，不进入生产注册表。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@TestConfiguration
public class AgentGraphTestConfig {

    /** 示例图名称。 */
    public static final String GRAPH_NAME = "test-demo";

    /** 示例 Agent ID。 */
    public static final long AGENT_ID = 1L;

    /**
     * 注册示例图。
     *
     * @return 三节点图定义
     */
    @Bean
    public AgentGraphDefinition testDemoGraph() {
        return new AgentGraphDefinition(GRAPH_NAME, "图编排测试图", "read",
                List.of(AgentGraphNode.tool("read", QueryUsersTool.NAME, Map.of(), false),
                        AgentGraphNode.tool("write", TriggerBackupTool.NAME, Map.of(), false),
                        AgentGraphNode.agent("summary", AGENT_ID, false)),
                Map.of("read", List.of("write"), "write", List.of("summary")));
    }
}
