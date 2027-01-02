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

import com.iboot.ai.domain.knowledge.DocumentChunk;
import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiClaimSource;
import com.iboot.ai.infrastructure.config.WikiProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link WikiCompileParser} 与 {@link WikiCompilePromptBuilder} 的单元测试。
 *
 * <p>覆盖合法输出、代码块包裹、来源引用校验、数量限制、非法 JSON 与输入超限等边界。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class WikiCompileParserTest {

    private final WikiCompileParser parser = new WikiCompileParser();

    private final WikiCompilePromptBuilder promptBuilder = new WikiCompilePromptBuilder();

    private final WikiProperties properties = new WikiProperties();

    private final List<DocumentChunk> chunks = List.of(
            new DocumentChunk(11L, 5L, 0, 1, "总则", "研发部差旅住宿标准为每晚 650 元。", 20),
            new DocumentChunk(12L, 5L, 1, 1, "流程", "出差结束后应在 10 个工作日内提交报销申请。", 20));

    /**
     * 合法 JSON 输出解析为页面、主张与来源定位。
     */
    @Test
    void parsesValidOutputWithSourceReferences() {
        String output = """
                ```json
                {"pages":[{"slug":"travel-reimbursement","title":"差旅报销标准","summary":"差旅政策",
                "claims":[{"text":"研发部差旅住宿标准为每晚650元","sources":[0,0]},
                {"text":"报销申请需在10个工作日内提交","sources":[1]}],
                "links":[{"targetSlug":"annual-leave","relation":"related"}]}]}
                ```
                """;

        WikiCompileDraft draft = parser.parse(output, 5L, chunks, properties);

        assertThat(draft.pages()).hasSize(1);
        WikiCompileDraftPage page = draft.pages().getFirst();
        assertThat(page.slug()).isEqualTo("travel-reimbursement");
        assertThat(page.title()).isEqualTo("差旅报销标准");
        assertThat(page.claims()).hasSize(2);
        WikiClaim claim = page.claims().getFirst();
        assertThat(claim.key()).startsWith("claim-");
        assertThat(claim.sources()).hasSize(1);
        WikiClaimSource source = claim.sources().getFirst();
        assertThat(source.docId()).isEqualTo(5L);
        assertThat(source.chunkId()).isEqualTo(11L);
        assertThat(source.chunkIndex()).isZero();
        assertThat(source.pageNo()).isEqualTo(1);
        assertThat(source.headingPath()).isEqualTo("总则");
        assertThat(page.links()).extracting("targetSlug").containsExactly("annual-leave");
    }

    /**
     * 缺少主张来源或引用不存在的分块时整批拒绝。
     */
    @Test
    void rejectsMissingOrInvalidSourceReferences() {
        String missingSource = """
                {"pages":[{"slug":"travel","title":"差旅","claims":[{"text":"住宿650元","sources":[]}]}]}
                """;
        assertThatThrownBy(() -> parser.parse(missingSource, 5L, chunks, properties))
                .isInstanceOf(WikiCompileException.class)
                .hasMessageContaining("来源");

        String unknownChunk = """
                {"pages":[{"slug":"travel","title":"差旅","claims":[{"text":"住宿650元","sources":[9]}]}]}
                """;
        assertThatThrownBy(() -> parser.parse(unknownChunk, 5L, chunks, properties))
                .isInstanceOf(WikiCompileException.class)
                .hasMessageContaining("不存在的分块");
    }

    /**
     * 非法 JSON、重复 slug、超限与自链接均被拒绝。
     */
    @Test
    void rejectsMalformedOrOverLimitOutput() {
        assertThatThrownBy(() -> parser.parse("not-json", 5L, chunks, properties))
                .isInstanceOf(WikiCompileException.class)
                .hasMessageContaining("JSON");

        String duplicateSlug = """
                {"pages":[
                  {"slug":"travel","title":"差旅","claims":[{"text":"住宿650元","sources":[0]}]},
                  {"slug":"travel","title":"差旅","claims":[{"text":"提交时限10天","sources":[1]}]}
                ]}
                """;
        assertThatThrownBy(() -> parser.parse(duplicateSlug, 5L, chunks, properties))
                .isInstanceOf(WikiCompileException.class)
                .hasMessageContaining("重复");

        WikiProperties onePage = new WikiProperties();
        onePage.setMaxPagesPerDocument(1);
        String twoPages = """
                {"pages":[
                  {"slug":"a","title":"A","claims":[{"text":"a","sources":[0]}]},
                  {"slug":"b","title":"B","claims":[{"text":"b","sources":[1]}]}
                ]}
                """;
        assertThatThrownBy(() -> parser.parse(twoPages, 5L, chunks, onePage))
                .isInstanceOf(WikiCompileException.class)
                .hasMessageContaining("页面数量");

        String selfLink = """
                {"pages":[{"slug":"travel","title":"差旅","claims":[{"text":"住宿650元","sources":[0]}],
                "links":[{"targetSlug":"travel","relation":"related"}]}]}
                """;
        assertThatThrownBy(() -> parser.parse(selfLink, 5L, chunks, properties))
                .isInstanceOf(WikiCompileException.class)
                .hasMessageContaining("自身");

        WikiProperties shortClaim = new WikiProperties();
        shortClaim.setMaxClaimChars(3);
        String longClaim = """
                {"pages":[{"slug":"travel","title":"差旅","claims":[{"text":"住宿650元","sources":[0]}]}]}
                """;
        assertThatThrownBy(() -> parser.parse(longClaim, 5L, chunks, shortClaim))
                .isInstanceOf(WikiCompileException.class)
                .hasMessageContaining("主张正文");
    }

    /**
     * 提示词固定版本并包含分块序号，输入超过字符限制时拒绝。
     */
    @Test
    void promptBuilderIncludesChunkIndexesAndEnforcesInputLimit() {
        assertThat(WikiCompilePromptBuilder.PROMPT_VERSION).isEqualTo("wiki-v1");
        assertThat(promptBuilder.systemPrompt(properties)).contains("JSON").contains("travel-reimbursement");
        String userPrompt = promptBuilder.userPrompt("研发部差旅报销标准", chunks, properties);
        assertThat(userPrompt).contains("[0]").contains("[1]").contains("650 元");

        WikiProperties tiny = new WikiProperties();
        tiny.setMaxInputChars(10);
        assertThatThrownBy(() -> promptBuilder.userPrompt("doc", chunks, tiny))
                .isInstanceOf(WikiCompileException.class)
                .hasMessageContaining("最大字符数");
    }
}
