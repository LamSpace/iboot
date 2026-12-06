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

import java.time.LocalDateTime;
import java.util.List;

/**
 * 图运行视图。
 *
 * @param runId           运行 ID
 * @param graphName       图名称
 * @param status          运行状态
 * @param currentNode     当前节点
 * @param nodes           节点视图
 * @param output          最终输出
 * @param pendingApproval 待确认动作
 * @param errorCode       失败原因码
 * @param createTime      创建时间
 * @param finishedAt      结束时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentGraphRunView(long runId, String graphName, String status, String currentNode,
                                List<AgentGraphNodeView> nodes, String output,
                                AgentGraphPendingView pendingApproval, String errorCode,
                                LocalDateTime createTime, LocalDateTime finishedAt) {
}
