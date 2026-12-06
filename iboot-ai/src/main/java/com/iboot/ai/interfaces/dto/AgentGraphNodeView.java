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

package com.iboot.ai.interfaces.dto;

/**
 * 图节点运行视图。
 *
 * <p>只暴露状态、尝试次数、输出摘要与子运行 ID，不返回节点完整输出。
 *
 * @param name         节点名
 * @param type         节点类型
 * @param status       节点状态
 * @param attempts     尝试次数
 * @param outputDigest 输出摘要
 * @param agentRunId   Agent 子运行 ID
 * @param errorCode    失败原因码
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentGraphNodeView(String name, String type, String status, int attempts,
                                 String outputDigest, Long agentRunId, String errorCode) {
}
