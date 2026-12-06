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

/**
 * 图节点类型。
 *
 * <p>工具节点直接调用登记过的 {@code AgentTool}；Agent 节点复用现有智能体运行链。
 * v1 的 Agent 节点只允许只读工具，写操作由图级工具节点承载。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public enum AgentGraphNodeType {

    /** 工具节点。 */
    TOOL,

    /** Agent 节点。 */
    AGENT
}
