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

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 智能体对话请求。
 *
 * @param agentId        智能体 ID
 * @param conversationId 会话 ID，可为空；为空时由服务端生成
 * @param content        用户消息
 * @param skillIds       本次运行选择的技能标识，可为空；为空时行为与旧请求一致
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentChatRequest(@NotNull(message = "智能体 ID 不能为空") Long agentId,
                               String conversationId,
                               @NotBlank(message = "消息内容不能为空") String content,
                               List<String> skillIds) {
}
