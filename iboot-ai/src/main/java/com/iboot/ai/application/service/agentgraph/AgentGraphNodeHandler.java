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

import com.iboot.ai.domain.agentgraph.AgentGraphNode;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeType;
import com.iboot.ai.domain.agentgraph.AgentGraphRun;
import com.iboot.ai.domain.agent.AgentContext;

/**
 * 图节点处理器。
 *
 * <p>按节点类型执行；处理器必须通过既有工具或智能体运行链取得数据，
 * 不得自行绕过身份、权限、配额与确认模型。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public interface AgentGraphNodeHandler {

    /**
     * 返回处理的节点类型。
     *
     * @return 节点类型
     */
    AgentGraphNodeType type();

    /**
     * 执行节点。
     *
     * @param context 调用者上下文
     * @param run     当前图运行
     * @param node    节点定义
     * @return 节点结果
     */
    AgentGraphNodeResult execute(AgentContext context, AgentGraphRun run, AgentGraphNode node);
}
