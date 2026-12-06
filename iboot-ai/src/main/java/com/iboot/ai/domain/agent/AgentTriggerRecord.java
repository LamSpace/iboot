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

package com.iboot.ai.domain.agent;

import java.time.LocalDateTime;

/**
 * 一次声明式触发的快照。
 *
 * <p>{@code eventId} 是跨服务幂等键；{@code resultText} 只保存截断后的最终输出，
 * 不保存 Prompt 变量原值或任何令牌。
 *
 * @param id         触发 ID
 * @param eventId    幂等键
 * @param source     业务来源
 * @param event      事件名
 * @param sourceRef  业务引用
 * @param agentId    目标智能体 ID
 * @param userId     发起用户 ID
 * @param principalType 主体类型：user/service
 * @param principalId 服务主体客户端标识；用户主体为空
 * @param runId      智能体运行 ID；未启动时为空
 * @param status     触发状态
 * @param resultText 最终输出（截断后）
 * @param errorCode  失败原因码
 * @param createTime 创建时间
 * @param finishedAt 结束时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentTriggerRecord(Long id,
                                 String eventId,
                                 String source,
                                 String event,
                                 String sourceRef,
                                 Long agentId,
                                 Long userId,
                                 String principalType,
                                 String principalId,
                                 Long runId,
                                 AgentTriggerStatus status,
                                 String resultText,
                                 String errorCode,
                                 LocalDateTime createTime,
                                 LocalDateTime finishedAt) {
}
