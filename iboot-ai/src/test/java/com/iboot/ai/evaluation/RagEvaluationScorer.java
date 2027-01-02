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

import java.text.Normalizer;
import com.iboot.ai.domain.wiki.WikiClaim;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * RAG 综合评测的确定性评分工具。
 *
 * <p>只包含纯函数：文本归一化、预期要点匹配、引用解析与聚合、Recall@5 及分位数计算。
 * 不依赖 Spring、网络、模型或 Docker，可在默认测试分组中独立验证评分口径。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public final class RagEvaluationScorer {

    private static final Pattern CITATION_PATTERN = Pattern.compile("\\[\\s*(\\d+)\\s*]");

    private static final int RECALL_LIMIT = 5;

    private RagEvaluationScorer() {
    }

    /**
     * 预期要点。
     *
     * @param label 要点标签，用于报告展示
     * @param terms 可接受表述列表，任一表述归一化后命中即视为覆盖
     */
    public record ExpectedFact(String label, List<String> terms) {

        /**
         * 复制可接受表述列表，避免外部修改影响评分。
         */
        public ExpectedFact {
            terms = terms == null ? List.of() : List.copyOf(terms);
        }
    }

    /**
     * 单题要点覆盖结果。
     *
     * @param matchedLabels   命中的要点标签
     * @param missedLabels    未命中的要点标签
     * @param coverage        覆盖比例，命中数 / 预期要点数；无要点时为 0
     */
    public record FactMatch(List<String> matchedLabels, List<String> missedLabels, double coverage) {

        /**
         * 复制结果列表，保持不可变。
         */
        public FactMatch {
            matchedLabels = matchedLabels == null ? List.of() : List.copyOf(matchedLabels);
            missedLabels = missedLabels == null ? List.of() : List.copyOf(missedLabels);
        }
    }

    /**
     * 单题引用解析与评分结果。
     *
     * @param referenceCount              回答中出现的引用编号次数（含无效引用）
     * @param correctReferenceCount       解析到预期来源文档的引用次数
     * @param invalidReferences           无效引用编号（越界或无法解析）列表，按出现顺序保留
     * @param resolvedDocumentIds         有效引用解析到的文档 ID，按出现顺序保留
     * @param expectedDocumentCount       预期来源文档数
     * @param coveredExpectedDocumentCount 至少被有效引用一次的预期来源文档数
     * @param citationCorrectRate         正确引用数 / 全部被引用次数；无引用时为 0
     * @param citationSourceCoverage      被引用的预期来源文档数 / 预期来源文档数；无预期文档时为 0
     */
    public record CitationScore(int referenceCount, int correctReferenceCount, List<Integer> invalidReferences,
                                List<Long> resolvedDocumentIds, int expectedDocumentCount,
                                int coveredExpectedDocumentCount, double citationCorrectRate,
                                double citationSourceCoverage) {

        /**
         * 复制引用详情列表，保持结果不可变。
         */
        public CitationScore {
            invalidReferences = invalidReferences == null ? List.of() : List.copyOf(invalidReferences);
            resolvedDocumentIds = resolvedDocumentIds == null ? List.of() : List.copyOf(resolvedDocumentIds);
        }
    }

    /**
     * 归一化文本：去除空白与中英文标点，统一小写，只保留中文、字母与数字。
     *
     * @param text 原始文本，可为 {@code null}
     * @return 归一化文本；入参为空时返回空字符串
     */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String folded = Normalizer.normalize(text, Normalizer.Form.NFKC);
        StringBuilder builder = new StringBuilder(folded.length());
        for (int i = 0; i < folded.length(); i++) {
            char current = folded.charAt(i);
            if (Character.isLetterOrDigit(current)) {
                builder.append(Character.toLowerCase(current));
            }
        }
        return builder.toString();
    }

    /**
     * 计算回答对预期要点的覆盖情况。
     *
     * <p>任一条要点的任一可接受表述归一化后出现在归一化回答中，即视为命中。
     *
     * @param answer 模型回答，可为 {@code null}
     * @param facts  预期要点列表，可为 {@code null}
     * @return 要点覆盖结果；空回答或空要点时覆盖率为 0
     */
    public static FactMatch matchFacts(String answer, List<ExpectedFact> facts) {
        if (facts == null || facts.isEmpty()) {
            return new FactMatch(List.of(), List.of(), 0.0);
        }
        String normalizedAnswer = normalize(answer);
        List<String> matched = new ArrayList<>();
        List<String> missed = new ArrayList<>();
        for (ExpectedFact fact : facts) {
            if (fact != null && containsAnyTerm(normalizedAnswer, fact.terms())) {
                matched.add(fact.label());
            } else if (fact != null) {
                missed.add(fact.label());
            }
        }
        int scoredFacts = facts.size();
        double coverage = scoredFacts == 0 ? 0.0 : matched.size() / (double) scoredFacts;
        return new FactMatch(matched, missed, coverage);
    }

    /**
     * 解析回答中的 {@code [n]} 引用编号。
     *
     * @param answer 模型回答，可为 {@code null}
     * @return 按出现顺序排列的引用编号；空回答返回空列表
     */
    public static List<Integer> parseCitationReferences(String answer) {
        if (answer == null || answer.isEmpty()) {
            return List.of();
        }
        List<Integer> references = new ArrayList<>();
        Matcher matcher = CITATION_PATTERN.matcher(answer);
        while (matcher.find()) {
            String digits = matcher.group(1);
            try {
                references.add(Integer.parseInt(digits));
            } catch (NumberFormatException e) {
                references.add(Integer.MAX_VALUE);
            }
        }
        return references;
    }

    /**
     * 计算单题引用正确率与引用来源覆盖率。
     *
     * <p>编号只在有效范围内才映射到检索结果；无效引用计入总引用次数的分母但不计为正确来源。
     * 引用正确率与来源覆盖率在无引用或无预期文档时按 0 计。
     *
     * @param references           回答中解析出的引用编号列表
     * @param retrievedDocumentIds 检索结果分块对应的文档 ID，位置下标从 0 开始对应引用编号 1
     * @param expectedDocumentIds  预期来源文档 ID 集合
     * @return 引用评分结果
     */
    public static CitationScore scoreCitations(List<Integer> references, List<Long> retrievedDocumentIds,
                                               Collection<Long> expectedDocumentIds) {
        List<Set<Long>> sources = new ArrayList<>();
        if (retrievedDocumentIds != null) {
            for (Long documentId : retrievedDocumentIds) {
                sources.add(documentId == null ? null : Set.of(documentId));
            }
        }
        return scoreCitationsWithSources(references, sources, expectedDocumentIds);
    }

    /**
     * 计算支持多来源引用的单题引用指标。
     *
     * <p>每个引用编号对应一组来源文档（分块引用为单文档，Wiki 页面引用为页面全部来源文档）：
     * 来源集合非空且与预期来源文档有交集即计为正确引用，来源覆盖取被引用来源并集与预期集合的交集。
     *
     * @param references      回答中解析出的引用编号列表
     * @param citationSources 按引用编号顺序排列的来源文档集合列表；元素为空表示无效引用
     * @param expectedDocumentIds 预期来源文档集合
     * @return 引用评分结果
     */
    public static CitationScore scoreCitationsWithSources(List<Integer> references,
                                                          List<? extends Collection<Long>> citationSources,
                                                          Collection<Long> expectedDocumentIds) {
        List<Integer> safeReferences = references == null ? List.of() : references;
        List<? extends Collection<Long>> safeSources = citationSources == null ? List.of() : citationSources;
        Set<Long> expected = expectedDocumentIds == null
                ? Set.of()
                : new LinkedHashSet<>(expectedDocumentIds);
        int correct = 0;
        List<Integer> invalid = new ArrayList<>();
        Set<Long> resolved = new LinkedHashSet<>();
        Set<Long> coveredExpected = new LinkedHashSet<>();
        for (Integer reference : safeReferences) {
            if (reference == null || reference < 1 || reference > safeSources.size()) {
                invalid.add(reference == null ? 0 : reference);
                continue;
            }
            Collection<Long> sources = safeSources.get(reference - 1);
            Set<Long> validSources = new LinkedHashSet<>();
            if (sources != null) {
                for (Long documentId : sources) {
                    if (documentId != null) {
                        validSources.add(documentId);
                    }
                }
            }
            if (validSources.isEmpty()) {
                invalid.add(reference);
                continue;
            }
            resolved.addAll(validSources);
            Set<Long> matched = new LinkedHashSet<>(validSources);
            matched.retainAll(expected);
            if (!matched.isEmpty()) {
                correct++;
                coveredExpected.addAll(matched);
            }
        }
        int referenceCount = safeReferences.size();
        double correctRate = referenceCount == 0 ? 0.0 : correct / (double) referenceCount;
        double sourceCoverage = expected.isEmpty() ? 0.0 : coveredExpected.size() / (double) expected.size();
        return new CitationScore(referenceCount, correct, invalid, new ArrayList<>(resolved), expected.size(),
                coveredExpected.size(), correctRate, sourceCoverage);
    }

    /**
     * 统计无有效来源的断链主张数量。
     *
     * @param claims             页面主张集合
     * @param chunkIndexesByDoc  文档 ID 到真实分块序号集合的映射
     * @return 至少缺少一个真实来源分块的断链主张数
     */
    public static int countBrokenClaims(Collection<WikiClaim> claims,
                                        Map<Long, ? extends Set<Integer>> chunkIndexesByDoc) {
        if (claims == null || claims.isEmpty()) {
            return 0;
        }
        Map<Long, ? extends Set<Integer>> chunks = chunkIndexesByDoc == null ? Map.of() : chunkIndexesByDoc;
        int broken = 0;
        for (WikiClaim claim : claims) {
            if (claim == null || claim.sources().isEmpty()) {
                broken++;
                continue;
            }
            boolean valid = true;
            for (com.iboot.ai.domain.wiki.WikiClaimSource source : claim.sources()) {
                Set<Integer> indexes = chunks.get(source.docId());
                if (indexes == null || !indexes.contains(source.chunkIndex())) {
                    valid = false;
                    break;
                }
            }
            if (!valid) {
                broken++;
            }
        }
        return broken;
    }

    /**
     * 判断单事实题的预期文档是否出现在检索结果前 5 条内。
     *
     * @param expectedDocumentId   预期来源文档 ID
     * @param retrievedDocumentIds 按相关性排序的检索结果文档 ID 列表（允许重复）
     * @return 命中返回 {@code true}
     */
    public static boolean recallAt5(long expectedDocumentId, List<Long> retrievedDocumentIds) {
        if (retrievedDocumentIds == null || retrievedDocumentIds.isEmpty()) {
            return false;
        }
        int limit = Math.min(RECALL_LIMIT, retrievedDocumentIds.size());
        for (int i = 0; i < limit; i++) {
            Long documentId = retrievedDocumentIds.get(i);
            if (documentId != null && documentId == expectedDocumentId) {
                return true;
            }
        }
        return false;
    }

    /**
     * 计算延迟列表的 p95（升序第 ceil(n × 0.95) 个值）。
     *
     * @param latenciesMs 延迟（毫秒）列表，可为 {@code null} 或空
     * @return p95 延迟；空列表返回 0
     */
    public static long p95(List<Long> latenciesMs) {
        if (latenciesMs == null || latenciesMs.isEmpty()) {
            return 0L;
        }
        List<Long> sorted = new ArrayList<>(latenciesMs);
        sorted.sort(Long::compareTo);
        int index = Math.max(0, (int) Math.ceil(sorted.size() * 0.95) - 1);
        return sorted.get(index);
    }

    /**
     * 计算数值列表的算术平均值。
     *
     * @param values 数值列表，可为 {@code null} 或空
     * @return 平均值；空列表返回 0
     */
    public static double mean(List<Double> values) {
        if (values == null || values.isEmpty()) {
            return 0.0;
        }
        double sum = 0.0;
        for (Double value : values) {
            sum += value == null ? 0.0 : value;
        }
        return sum / values.size();
    }

    private static boolean containsAnyTerm(String normalizedAnswer, List<String> terms) {
        if (terms == null) {
            return false;
        }
        for (String term : terms) {
            String normalizedTerm = normalize(term);
            if (!normalizedTerm.isEmpty() && normalizedAnswer.contains(normalizedTerm)) {
                return true;
            }
        }
        return false;
    }
}
