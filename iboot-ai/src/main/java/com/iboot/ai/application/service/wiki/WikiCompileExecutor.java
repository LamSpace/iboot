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

import com.iboot.ai.application.service.QuotaService;
import com.iboot.ai.domain.knowledge.DocumentChunk;
import com.iboot.ai.infrastructure.config.WikiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * Wiki 编译模型调用执行器。
 *
 * <p>负责调用模型前的配额检查、提示词构造、模型调用后的用量记账与指标，以及输出解析校验；
 * 配额耗尽或模型失败时不写入任何页面数据。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
@ConditionalOnProperty(prefix = "iboot.ai.wiki", name = "enabled", havingValue = "true")
public class WikiCompileExecutor {

    private final WikiCompileModel model;

    private final WikiCompilePromptBuilder promptBuilder;

    private final WikiCompileParser parser;

    private final QuotaService quotaService;

    private final AiMetrics aiMetrics;

    private final WikiProperties properties;

    /**
     * 创建执行器。
     *
     * @param model         编译模型
     * @param promptBuilder 提示词构造器
     * @param parser        输出解析校验器
     * @param quotaService  配额服务
     * @param aiMetrics     指标
     * @param properties    Wiki 配置
     */
    public WikiCompileExecutor(WikiCompileModel model, WikiCompilePromptBuilder promptBuilder,
                               WikiCompileParser parser, QuotaService quotaService, AiMetrics aiMetrics,
                               WikiProperties properties) {
        this.model = model;
        this.promptBuilder = promptBuilder;
        this.parser = parser;
        this.quotaService = quotaService;
        this.aiMetrics = aiMetrics;
        this.properties = properties;
    }

    /**
     * 执行一次文档编译模型调用。
     *
     * @param ownerUserId   文档所有者用户 ID
     * @param docId         文档 ID
     * @param documentTitle 文档标题
     * @param chunks        文档分块
     * @return 已校验编译结果
     * @throws com.iboot.ai.application.service.QuotaExceededException 配额不足时抛出且不调用模型
     * @throws WikiCompileException 输入超限、模型失败或输出非法时抛出
     */
    public WikiCompileExecution execute(long ownerUserId, long docId, String documentTitle,
                                        List<DocumentChunk> chunks) {
        quotaService.assertWithinQuota(ownerUserId);
        String systemPrompt = promptBuilder.systemPrompt(properties);
        String userPrompt = promptBuilder.userPrompt(documentTitle, chunks, properties);
        long start = System.nanoTime();
        WikiCompileModelResult result;
        try {
            result = model.compile(systemPrompt, userPrompt);
        } catch (RuntimeException e) {
            aiMetrics.wikiCompileDuration(Duration.ofNanos(System.nanoTime() - start), "failure");
            throw new WikiCompileException("COMPILE_MODEL_FAILED", "Wiki 编译模型调用失败：" + e.getMessage(), e);
        }
        int promptTokens = Math.max(0, result.promptTokens());
        int completionTokens = Math.max(0, result.completionTokens());
        if (promptTokens > 0 || completionTokens > 0) {
            quotaService.recordUsage(ownerUserId, promptTokens, completionTokens);
            aiMetrics.tokens(promptTokens, completionTokens);
        }
        try {
            WikiCompileDraft draft = parser.parse(result.output(), docId, chunks, properties);
            aiMetrics.wikiCompileDuration(Duration.ofNanos(System.nanoTime() - start), "success");
            return new WikiCompileExecution(draft, promptTokens, completionTokens,
                    result.model() == null ? "" : result.model(), WikiCompilePromptBuilder.PROMPT_VERSION);
        } catch (RuntimeException e) {
            aiMetrics.wikiCompileDuration(Duration.ofNanos(System.nanoTime() - start), "failure");
            if (e instanceof WikiCompileException compileException) {
                throw new WikiCompileException(compileException.code(), compileException.getMessage(),
                        compileException.getCause(), promptTokens, completionTokens);
            }
            throw new WikiCompileException("COMPILE_INVALID_OUTPUT", "Wiki 编译输出解析失败", e,
                    promptTokens, completionTokens);
        }
    }
}
