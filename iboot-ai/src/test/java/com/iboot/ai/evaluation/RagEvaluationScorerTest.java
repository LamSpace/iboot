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

package com.iboot.ai.evaluation;

import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiClaimSource;
import com.iboot.ai.evaluation.RagEvaluationScorer.CitationScore;
import com.iboot.ai.evaluation.RagEvaluationScorer.ExpectedFact;
import com.iboot.ai.evaluation.RagEvaluationScorer.FactMatch;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 校验 RAG 评测确定性评分工具的边界行为。
 *
 * <p>覆盖中文标点与空白归一化、同义表述匹配、无效引用处理、空回答、Recall@5 窗口与
 * 延迟分位数等评分口径，不依赖网络与云端密钥。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class RagEvaluationScorerTest {

    /**
     * 校验归一化去除空白与中英文标点、统一小写并保留中文和字母数字。
     */
    @Test
    void normalizeRemovesPunctuationWhitespaceAndLowercases() {
        assertThat(RagEvaluationScorer.normalize("  年假：10 个工作日，OK！\n")).isEqualTo("年假10个工作日ok");
        assertThat(RagEvaluationScorer.normalize("ABC-123_测试。")).isEqualTo("abc123测试");
        assertThat(RagEvaluationScorer.normalize(null)).isEmpty();
        assertThat(RagEvaluationScorer.normalize("   ")).isEmpty();
    }

    /**
     * 校验要点匹配支持同义表述、大小写差异与空回答零分。
     */
    @Test
    void matchFactsSupportsSynonymsAndCountsEmptyAnswerAsZero() {
        List<ExpectedFact> facts = List.of(
                new ExpectedFact("时限", List.of("十个工作日", "10个工作日")),
                new ExpectedFact("金额", List.of("650元")),
                new ExpectedFact("状态", List.of("OK")));

        FactMatch full = RagEvaluationScorer.matchFacts(
                "员工应在 10 个工作日内提交，住宿标准为每晚 650 元，状态 ok。", facts);
        assertThat(full.matchedLabels()).containsExactly("时限", "金额", "状态");
        assertThat(full.missedLabels()).isEmpty();
        assertThat(full.coverage()).isEqualTo(1.0);

        FactMatch partial = RagEvaluationScorer.matchFacts("需在十个工作日内提交", facts);
        assertThat(partial.matchedLabels()).containsExactly("时限");
        assertThat(partial.missedLabels()).containsExactly("金额", "状态");
        assertThat(partial.coverage()).isCloseTo(1.0 / 3.0, org.assertj.core.data.Offset.offset(1e-9));

        FactMatch empty = RagEvaluationScorer.matchFacts("", facts);
        assertThat(empty.matchedLabels()).isEmpty();
        assertThat(empty.coverage()).isEqualTo(0.0);
        assertThat(RagEvaluationScorer.matchFacts(null, facts).coverage()).isEqualTo(0.0);
        assertThat(RagEvaluationScorer.matchFacts("任意回答", List.of()).coverage()).isEqualTo(0.0);
    }

    /**
     * 校验引用编号解析保留顺序并对重复、带空格编号生效。
     */
    @Test
    void parseCitationReferencesPreservesOrder() {
        assertThat(RagEvaluationScorer.parseCitationReferences("结论见[1][2]，另见[ 3 ]和[1]。"))
                .containsExactly(1, 2, 3, 1);
        assertThat(RagEvaluationScorer.parseCitationReferences("没有引用")).isEmpty();
        assertThat(RagEvaluationScorer.parseCitationReferences(null)).isEmpty();
        assertThat(RagEvaluationScorer.parseCitationReferences("[0] 与 [abc]"))
                .containsExactly(0);
    }

    /**
     * 校验越界引用计入分母、记为无效引用且不计入正确来源与来源覆盖率。
     */
    @Test
    void scoreCitationsTreatsOutOfRangeReferencesAsInvalid() {
        CitationScore score = RagEvaluationScorer.scoreCitations(
                List.of(1, 2, 9, 0), List.of(101L, 102L), List.of(101L, 103L));

        assertThat(score.referenceCount()).isEqualTo(4);
        assertThat(score.correctReferenceCount()).isEqualTo(1);
        assertThat(score.invalidReferences()).containsExactly(9, 0);
        assertThat(score.resolvedDocumentIds()).containsExactly(101L, 102L);
        assertThat(score.expectedDocumentCount()).isEqualTo(2);
        assertThat(score.coveredExpectedDocumentCount()).isEqualTo(1);
        assertThat(score.citationCorrectRate()).isEqualTo(0.25);
        assertThat(score.citationSourceCoverage()).isEqualTo(0.5);
    }

    /**
     * 校验空回答、空引用与重复引用时的引用指标边界。
     */
    @Test
    void scoreCitationsHandlesEmptyAndDuplicateReferences() {
        CitationScore empty = RagEvaluationScorer.scoreCitations(List.of(), List.of(101L), List.of(101L));
        assertThat(empty.citationCorrectRate()).isEqualTo(0.0);
        assertThat(empty.citationSourceCoverage()).isEqualTo(0.0);
        assertThat(empty.invalidReferences()).isEmpty();

        CitationScore duplicate = RagEvaluationScorer.scoreCitations(
                List.of(1, 1), List.of(101L), List.of(101L));
        assertThat(duplicate.correctReferenceCount()).isEqualTo(2);
        assertThat(duplicate.citationCorrectRate()).isEqualTo(1.0);
        assertThat(duplicate.citationSourceCoverage()).isEqualTo(1.0);

        CitationScore noExpected = RagEvaluationScorer.scoreCitations(
                List.of(1), List.of(101L), List.of());
        assertThat(noExpected.citationSourceCoverage()).isEqualTo(0.0);
        assertThat(noExpected.citationCorrectRate()).isEqualTo(0.0);

        CitationScore nullResolved = RagEvaluationScorer.scoreCitations(
                List.of(1), java.util.Arrays.asList((Long) null), List.of(101L));
        assertThat(nullResolved.invalidReferences()).containsExactly(1);
        assertThat(nullResolved.citationCorrectRate()).isEqualTo(0.0);
    }

    /**
     * 校验 Recall@5 只检查前 5 条检索结果且容忍重复文档。
     */
    @Test
    void recallAt5ChecksOnlyTopFiveResults() {
        assertThat(RagEvaluationScorer.recallAt5(7L, List.of(1L, 2L, 3L, 4L, 7L))).isTrue();
        assertThat(RagEvaluationScorer.recallAt5(7L, List.of(1L, 2L, 3L, 4L, 5L, 7L))).isFalse();
        assertThat(RagEvaluationScorer.recallAt5(7L, List.of(1L, 1L, 1L, 1L, 7L))).isTrue();
        assertThat(RagEvaluationScorer.recallAt5(7L, List.of())).isFalse();
        assertThat(RagEvaluationScorer.recallAt5(7L, null)).isFalse();
    }

    /**
     * 校验 p95 按升序第 ceil(n × 0.95) 个值计算并处理空列表。
     */
    @Test
    void p95UsesCeilPercentile() {
        assertThat(RagEvaluationScorer.p95(null)).isZero();
        assertThat(RagEvaluationScorer.p95(List.of())).isZero();
        assertThat(RagEvaluationScorer.p95(List.of(42L))).isEqualTo(42L);
        assertThat(RagEvaluationScorer.p95(List.of(10L, 20L, 30L, 40L, 50L))).isEqualTo(50L);
        List<Long> twenty = new java.util.ArrayList<>();
        for (long i = 20; i >= 1; i--) {
            twenty.add(i);
        }
        assertThat(RagEvaluationScorer.p95(twenty)).isEqualTo(19L);
    }

    /**
     * 校验算术平均对空列表与空值按 0 处理。
     */
    @Test
    void meanHandlesEmptyAndNullValues() {
        assertThat(RagEvaluationScorer.mean(List.of(0.5, 1.0, 0.0))).isEqualTo(0.5);
        assertThat(RagEvaluationScorer.mean(List.of())).isEqualTo(0.0);
        assertThat(RagEvaluationScorer.mean(null)).isEqualTo(0.0);
        assertThat(RagEvaluationScorer.mean(java.util.Arrays.asList(1.0, null))).isEqualTo(0.5);
    }

    /**
     * 多来源引用（Wiki 页面）按来源集合计算精度与来源覆盖率。
     */
    @Test
    void scoreCitationsWithSourcesHandlesWikiPageSourceSets() {
        CitationScore full = RagEvaluationScorer.scoreCitationsWithSources(
                List.of(1, 2),
                List.of(Set.of(101L, 102L), Set.of(103L)),
                List.of(101L, 102L, 103L));
        assertThat(full.referenceCount()).isEqualTo(2);
        assertThat(full.correctReferenceCount()).isEqualTo(2);
        assertThat(full.invalidReferences()).isEmpty();
        assertThat(full.citationCorrectRate()).isEqualTo(1.0);
        assertThat(full.citationSourceCoverage()).isEqualTo(1.0);
        assertThat(full.coveredExpectedDocumentCount()).isEqualTo(3);

        CitationScore partial = RagEvaluationScorer.scoreCitationsWithSources(
                List.of(1, 2, 9),
                List.of(Set.of(101L), Set.of(999L), Set.of(102L)),
                List.of(101L, 102L));
        assertThat(partial.referenceCount()).isEqualTo(3);
        assertThat(partial.correctReferenceCount()).isEqualTo(1);
        assertThat(partial.invalidReferences()).containsExactly(9);
        assertThat(partial.citationCorrectRate()).isCloseTo(1.0 / 3.0,
                org.assertj.core.data.Offset.offset(1e-9));
        assertThat(partial.citationSourceCoverage()).isEqualTo(0.5);

        CitationScore emptySources = RagEvaluationScorer.scoreCitationsWithSources(
                List.of(1), java.util.Arrays.asList((Set<Long>) null), List.of(101L));
        assertThat(emptySources.invalidReferences()).containsExactly(1);
        assertThat(emptySources.citationCorrectRate()).isEqualTo(0.0);
    }

    /**
     * 断链主张统计覆盖空来源、未知文档与未知分块。
     */
    @Test
    void countBrokenClaimsDetectsMissingOrInvalidSources() {
        Map<Long, Set<Integer>> chunks = Map.of(10L, Set.of(0, 1), 11L, Set.of(0));
        List<WikiClaim> claims = List.of(
                new WikiClaim("ok", "有效主张",
                        List.of(new WikiClaimSource(10L, 1L, 0, 1, "正文"))),
                new WikiClaim("empty", "无来源", List.of()),
                new WikiClaim("unknown-doc", "未知文档",
                        List.of(new WikiClaimSource(99L, 1L, 0, 1, "正文"))),
                new WikiClaim("unknown-chunk", "未知分块",
                        List.of(new WikiClaimSource(11L, 2L, 2, 1, "正文"))));
        assertThat(RagEvaluationScorer.countBrokenClaims(claims, chunks)).isEqualTo(3);
        assertThat(RagEvaluationScorer.countBrokenClaims(List.of(), chunks)).isZero();
    }
}
