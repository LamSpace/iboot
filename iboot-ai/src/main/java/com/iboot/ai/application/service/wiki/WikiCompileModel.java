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

/**
 * Wiki 编译模型调用端口。
 *
 * <p>抽象对话模型调用以便测试使用确定性假模型；生产实现复用现有 OpenAI 兼容配置，
 * 关闭思考模式并记录模型标识与 token 用量。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public interface WikiCompileModel {

    /**
     * 调用模型生成编译输出。
     *
     * @param systemPrompt 系统提示词
     * @param userPrompt   文档与分块用户消息
     * @return 模型输出与用量
     */
    WikiCompileModelResult compile(String systemPrompt, String userPrompt);
}
