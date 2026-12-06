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

import com.iboot.ai.domain.agentgraph.AgentGraphNodeStatus;

import java.util.Map;

/**
 * 图节点执行结果。
 *
 * <p>节点处理器返回完成、待确认或失败；失败是否可重试由图执行器按节点配置与上限处理。
 * Agent 节点可携带子运行 ID，写入检查点供审计关联。
 *
 * @param status      节点结果状态
 * @param output      完成后输出
 * @param errorCode   失败原因码
 * @param retryable   失败是否可重试
 * @param pendingTool 待确认工具名
 * @param pendingArgs 待确认参数
 * @param agentRunId  Agent 子运行 ID
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentGraphNodeResult(AgentGraphNodeStatus status, String output, String errorCode,
                                   boolean retryable, String pendingTool, Map<String, Object> pendingArgs,
                                   Long agentRunId) {

    /**
     * 创建完成结果。
     *
     * @param output     节点输出
     * @param agentRunId Agent 子运行 ID
     * @return 完成结果
     */
    public static AgentGraphNodeResult completed(String output, Long agentRunId) {
        return new AgentGraphNodeResult(AgentGraphNodeStatus.COMPLETED, output, null, false, null, null,
                agentRunId);
    }

    /**
     * 创建待确认结果。
     *
     * @param tool 写工具名
     * @param args 原始参数
     * @return 待确认结果
     */
    public static AgentGraphNodeResult pending(String tool, Map<String, Object> args) {
        return new AgentGraphNodeResult(AgentGraphNodeStatus.PENDING_APPROVAL, null, null, false, tool,
                args == null ? Map.of() : Map.copyOf(args), null);
    }

    /**
     * 创建失败结果。
     *
     * @param errorCode 失败原因码
     * @param retryable 是否可重试
     * @return 失败结果
     */
    public static AgentGraphNodeResult failed(String errorCode, boolean retryable) {
        return new AgentGraphNodeResult(AgentGraphNodeStatus.FAILED, null, errorCode, retryable, null, null,
                null);
    }
}
