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

package com.iboot.ai.application.service.wiki;

import com.iboot.ai.application.service.ChatApplicationService;
import com.iboot.ai.interfaces.dto.UsageDto;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 基于现有 OpenAI 兼容对话客户端的 Wiki 编译模型实现。
 *
 * <p>复用 {@code spring.ai.openai.chat.*} 接入配置，关闭思考模式并固定低温度；
 * 不挂载会话记忆 advisor，避免编译内容进入用户会话。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@ConditionalOnProperty(prefix = "iboot.ai.wiki", name = "enabled", havingValue = "true")
public class OpenAiWikiCompileModel implements WikiCompileModel {

    private final ChatClient chatClient;

    private final String model;

    /**
     * 创建模型适配器。
     *
     * @param builder ChatClient 构建器
     * @param model   模型标识
     */
    public OpenAiWikiCompileModel(ChatClient.Builder builder,
                                  @Value("${spring.ai.openai.chat.options.model:qwen3.8-flash}") String model) {
        this.chatClient = builder.build();
        this.model = model;
    }

    /**
     * 调用模型生成编译输出。
     *
     * @param systemPrompt 系统提示词
     * @param userPrompt   文档与分块用户消息
     * @return 模型输出与用量
     */
    @Override
    public WikiCompileModelResult compile(String systemPrompt, String userPrompt) {
        OpenAiChatOptions.Builder optionsBuilder = OpenAiChatOptions.builder();
        optionsBuilder.temperature(0.0);
        optionsBuilder.extraBody(Map.of("enable_thinking", false));
        ChatResponse response = chatClient.prompt()
                .system(systemPrompt)
                .user(userPrompt)
                .options(optionsBuilder)
                .call()
                .chatResponse();
        UsageDto usage = ChatApplicationService.usageOf(response);
        return new WikiCompileModelResult(
                ChatApplicationService.textOf(response),
                usage == null ? 0 : usage.promptTokens(),
                usage == null ? 0 : usage.completionTokens(),
                model);
    }
}
