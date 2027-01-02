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

import com.iboot.ai.application.service.QuotaExceededException;
import com.iboot.ai.application.service.QuotaService;
import com.iboot.ai.domain.knowledge.DocumentChunk;
import com.iboot.ai.infrastructure.config.WikiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * {@link WikiCompileExecutor} 的单元测试。
 *
 * <p>验证配额前置检查、用量记账与解析失败时的 token 保留。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class WikiCompileExecutorTest {

    private final List<DocumentChunk> chunks = List.of(
            new DocumentChunk(1L, 9L, 0, 1, null, "研发部差旅住宿标准为每晚 650 元。", 20));

    private final WikiProperties properties = new WikiProperties();

    /**
     * 配额不足时不调用模型。
     */
    @Test
    void quotaExceededSkipsModelCall() {
        QuotaService quotaService = mock(QuotaService.class);
        doThrow(new QuotaExceededException("user", "今日个人 AI 配额已用尽")).when(quotaService)
                .assertWithinQuota(7L);
        AtomicBoolean called = new AtomicBoolean(false);
        WikiCompileModel model = (system, user) -> {
            called.set(true);
            return new WikiCompileModelResult("{}", 1, 1, "fake");
        };
        WikiCompileExecutor executor = new WikiCompileExecutor(model, new WikiCompilePromptBuilder(),
                new WikiCompileParser(), quotaService, new AiMetrics(new SimpleMeterRegistry(), "test-model"),
                properties);

        assertThatThrownBy(() -> executor.execute(7L, 9L, "doc.txt", chunks))
                .isInstanceOf(QuotaExceededException.class);
        assertThat(called).isFalse();
    }

    /**
     * 模型成功后按实际用量记账并返回校验后的草稿。
     */
    @Test
    void successRecordsUsageAndReturnsDraft() {
        QuotaService quotaService = mock(QuotaService.class);
        String output = """
                {"pages":[{"slug":"travel","title":"差旅标准","summary":"摘要",
                "claims":[{"text":"研发部住宿每晚650元","sources":[0]}]}]}
                """;
        WikiCompileModel model = (system, user) -> new WikiCompileModelResult(output, 11, 7, "fake-model");
        WikiCompileExecutor executor = new WikiCompileExecutor(model, new WikiCompilePromptBuilder(),
                new WikiCompileParser(), quotaService, new AiMetrics(new SimpleMeterRegistry(), "test-model"),
                properties);

        WikiCompileExecution execution = executor.execute(7L, 9L, "doc.txt", chunks);

        assertThat(execution.draft().pages()).hasSize(1);
        assertThat(execution.model()).isEqualTo("fake-model");
        assertThat(execution.promptVersion()).isEqualTo(WikiCompilePromptBuilder.PROMPT_VERSION);
        assertThat(execution.promptTokens()).isEqualTo(11);
        verify(quotaService).assertWithinQuota(7L);
        verify(quotaService).recordUsage(7L, 11, 7);
    }

    /**
     * 模型输出非法时仍记录实际用量并在异常中携带 token。
     */
    @Test
    void invalidOutputStillRecordsUsageAndCarriesTokens() {
        QuotaService quotaService = mock(QuotaService.class);
        WikiCompileModel model = (system, user) -> new WikiCompileModelResult("bad-output", 5, 3, "fake-model");
        WikiCompileExecutor executor = new WikiCompileExecutor(model, new WikiCompilePromptBuilder(),
                new WikiCompileParser(), quotaService, new AiMetrics(new SimpleMeterRegistry(), "test-model"),
                properties);

        assertThatThrownBy(() -> executor.execute(7L, 9L, "doc.txt", chunks))
                .isInstanceOfSatisfying(WikiCompileException.class, error -> {
                    assertThat(error.code()).isEqualTo("COMPILE_INVALID_OUTPUT");
                    assertThat(error.promptTokens()).isEqualTo(5);
                    assertThat(error.completionTokens()).isEqualTo(3);
                });
        verify(quotaService).recordUsage(7L, 5, 3);
    }
}
