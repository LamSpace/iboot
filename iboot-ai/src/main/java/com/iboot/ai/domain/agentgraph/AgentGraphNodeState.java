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
 * 图节点持久化状态。
 *
 * <p>{@code attempts} 记录执行尝试次数；{@code outputDigest} 只保存输出摘要；
 * Agent 节点额外保存 {@code agentRunId}，与 {@code ai_agent_run} 审计关联。
 *
 * @param type         节点类型
 * @param status       节点状态
 * @param attempts     执行尝试次数
 * @param outputDigest 输出 SHA-256 摘要
 * @param agentRunId   Agent 子运行 ID；工具节点为 {@code null}
 * @param errorCode    失败原因码
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentGraphNodeState(AgentGraphNodeType type, AgentGraphNodeStatus status, int attempts,
                                  String outputDigest, Long agentRunId, String errorCode) {

    /**
     * 创建初始状态。
     *
     * @param type 节点类型
     * @return 未执行的节点状态
     */
    public static AgentGraphNodeState initial(AgentGraphNodeType type) {
        return new AgentGraphNodeState(type, AgentGraphNodeStatus.PENDING, 0, null, null, null);
    }

    /**
     * 返回指定状态的新节点状态。
     *
     * @param next 新状态
     * @return 节点状态副本
     */
    public AgentGraphNodeState withStatus(AgentGraphNodeStatus next) {
        return new AgentGraphNodeState(type, next, attempts, outputDigest, agentRunId, errorCode);
    }

    /**
     * 返回指定尝试次数的新节点状态。
     *
     * @param nextAttempts 尝试次数
     * @return 节点状态副本
     */
    public AgentGraphNodeState withAttempts(int nextAttempts) {
        return new AgentGraphNodeState(type, status, nextAttempts, outputDigest, agentRunId, errorCode);
    }

    /**
     * 返回完成状态。
     *
     * @param nextAttempts 尝试次数
     * @param digest       输出摘要
     * @param runId        Agent 子运行 ID
     * @return 完成状态
     */
    public AgentGraphNodeState completed(int nextAttempts, String digest, Long runId) {
        return new AgentGraphNodeState(type, AgentGraphNodeStatus.COMPLETED, nextAttempts, digest, runId, null);
    }

    /**
     * 返回失败状态。
     *
     * @param nextAttempts 尝试次数
     * @param code         失败原因码
     * @return 失败状态
     */
    public AgentGraphNodeState failed(int nextAttempts, String code) {
        return new AgentGraphNodeState(type, AgentGraphNodeStatus.FAILED, nextAttempts, outputDigest,
                agentRunId, code);
    }
}
