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

import com.iboot.ai.application.service.KnowledgeAccessService;
import com.iboot.ai.domain.knowledge.DocumentScopeFilter;
import com.iboot.ai.infrastructure.security.PermissionScope;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 校验 RAG 跨文档综合评测语料与基线配置的结构完整性。
 *
 * <p>默认测试分组运行，不依赖 Docker、网络或云端密钥；用于在修改语料或基线时提前发现
 * 引用缺失、预期要点为空、权限用例不完备或语料版本不一致等问题。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class RagEvaluationCorpusTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final int EXPECTED_DOCUMENT_COUNT = 24;

    private static final int EXPECTED_SYNTHESIS_COUNT = 12;

    private static final int EXPECTED_HARD_SYNTHESIS_COUNT = 6;

    private static final int EXPECTED_HARD_SOURCE_DOCUMENTS = 8;

    private static final int EXPECTED_SINGLE_FACT_COUNT = 12;

    private static final int EXPECTED_PERMISSION_CASE_COUNT = 4;

    /**
     * 校验文档、综合题、单事实题、权限用例与基线骨架的字段及引用完整性。
     *
     * @throws IOException 读取测试资源失败时抛出
     */
    @Test
    void corpusAndBaselineAreCompleteAndConsistent() throws IOException {
        JsonNode corpus = readResource("rag/synthesis-eval-corpus.json");
        JsonNode baseline = readResource("rag/rag-eval-baseline.json");

        assertThat(corpus.path("version").asString()).isNotBlank();
        Map<Integer, JsonNode> documents = validateDocuments(corpus.path("documents"));
        Set<String> questionIds = new HashSet<>();
        validateSynthesisQuestions(corpus.path("synthesisQuestions"), documents, questionIds);
        validateHardSynthesisQuestions(corpus.path("hardSynthesisQuestions"), documents, questionIds);
        validateSingleFactQuestions(corpus.path("singleFactQuestions"), documents, questionIds);
        validatePermissionCases(corpus.path("permissionCases"), documents);

        assertThat(baseline.path("corpusVersion").asString())
                .as("基线语料版本应与语料一致")
                .isEqualTo(corpus.path("version").asString());
        assertThat(baseline.path("chatModel").asString()).isNotBlank();
        assertThat(baseline.path("embeddingModel").asString()).isNotBlank();
        assertThat(baseline.path("minSingleFactRecallAt5").asDouble()).isEqualTo(0.80);
        assertThat(baseline.has("minSingleFactKeyPointCoverage")).isTrue();
        assertThat(baseline.has("minSingleFactCitationCorrectRate")).isTrue();
        assertThat(baseline.path("pureRagReference").isObject())
                .as("pureRagReference 字段必须为对象")
                .isTrue();
    }

    private Map<Integer, JsonNode> validateDocuments(JsonNode documentsNode) {
        assertThat(documentsNode.isArray()).isTrue();
        List<JsonNode> documents = new ArrayList<>();
        documentsNode.forEach(documents::add);
        assertThat(documents).hasSize(EXPECTED_DOCUMENT_COUNT);

        Map<Integer, JsonNode> byId = new LinkedHashMap<>();
        Set<String> departments = new HashSet<>();
        Set<String> topics = new HashSet<>();
        for (JsonNode document : documents) {
            int id = document.path("id").asInt();
            assertThat(id).isPositive();
            assertThat(byId).as("文档 ID 不得重复：%s", id).doesNotContainKey(id);
            assertThat(document.path("title").asString()).isNotBlank();
            assertThat(document.path("department").asString()).isNotBlank();
            assertThat(document.path("topic").asString()).isNotBlank();
            assertThat(document.path("content").asString()).isNotBlank();
            assertThat(document.path("ownerUserId").asLong()).isPositive();
            assertThat(document.path("ownerDeptId").asLong()).isPositive();
            departments.add(document.path("department").asString());
            topics.add(document.path("topic").asString());
            byId.put(id, document);
        }
        assertThat(departments.size()).as("语料应覆盖至少 4 个部门").isGreaterThanOrEqualTo(4);
        assertThat(topics.size()).as("语料应覆盖至少 4 个主题").isGreaterThanOrEqualTo(4);
        return byId;
    }

    private void validateSynthesisQuestions(JsonNode questionsNode, Map<Integer, JsonNode> documents,
                                            Set<String> questionIds) {
        assertThat(questionsNode.isArray()).isTrue();
        List<JsonNode> questions = new ArrayList<>();
        questionsNode.forEach(questions::add);
        assertThat(questions).hasSize(EXPECTED_SYNTHESIS_COUNT);

        for (JsonNode question : questions) {
            String id = requireUniqueId(question, questionIds);
            assertThat(question.path("question").asString()).as("综合题 %s 题干", id).isNotBlank();
            JsonNode expectedDocsNode = question.path("expectedDocumentIds");
            assertThat(expectedDocsNode.isArray()).as("综合题 %s 预期文档必须为数组", id).isTrue();
            List<Integer> expectedDocs = new ArrayList<>();
            expectedDocsNode.forEach(node -> expectedDocs.add(node.asInt()));
            assertThat(expectedDocs).as("综合题 %s 至少依赖两篇文档", id).hasSizeGreaterThanOrEqualTo(2);
            assertThat(expectedDocs).as("综合题 %s 预期文档不得重复", id).doesNotHaveDuplicates();
            for (Integer documentId : expectedDocs) {
                assertThat(documents).as("综合题 %s 引用不存在的文档 %s", id, documentId)
                        .containsKey(documentId);
            }
            validateExpectedFacts(question.path("expectedFacts"), id);
        }
    }

    private void validateHardSynthesisQuestions(JsonNode questionsNode, Map<Integer, JsonNode> documents,
                                                Set<String> questionIds) {
        assertThat(questionsNode.isArray()).as("语料必须包含 hardSynthesisQuestions 数组").isTrue();
        List<JsonNode> questions = new ArrayList<>();
        questionsNode.forEach(questions::add);
        assertThat(questions).hasSize(EXPECTED_HARD_SYNTHESIS_COUNT);

        for (JsonNode question : questions) {
            String id = requireUniqueId(question, questionIds);
            assertThat(question.path("question").asString()).as("硬综合题 %s 题干", id).isNotBlank();
            List<Integer> expectedDocs = readIdList(question.path("expectedDocumentIds"));
            assertThat(expectedDocs).as("硬综合题 %s 至少依赖 8 篇文档", id)
                    .hasSizeGreaterThanOrEqualTo(EXPECTED_HARD_SOURCE_DOCUMENTS)
                    .doesNotHaveDuplicates();
            Set<String> departments = new HashSet<>();
            Set<String> topics = new HashSet<>();
            for (Integer documentId : expectedDocs) {
                JsonNode document = documents.get(documentId);
                assertThat(document).as("硬综合题 %s 引用不存在的文档 %s", id, documentId).isNotNull();
                departments.add(document.path("department").asString());
                topics.add(document.path("topic").asString());
            }
            assertThat(topics).as("硬综合题 %s 应跨至少两个主题", id).hasSizeGreaterThanOrEqualTo(2);
            assertThat(departments).as("硬综合题 %s 应覆盖至少四个部门", id).hasSizeGreaterThanOrEqualTo(4);
            validateExpectedFacts(question.path("expectedFacts"), id);
        }
    }

    private List<Integer> readIdList(JsonNode node) {
        List<Integer> ids = new ArrayList<>();
        node.forEach(element -> ids.add(element.asInt()));
        return ids;
    }

    private void validateSingleFactQuestions(JsonNode questionsNode, Map<Integer, JsonNode> documents,
                                             Set<String> questionIds) {
        assertThat(questionsNode.isArray()).isTrue();
        List<JsonNode> questions = new ArrayList<>();
        questionsNode.forEach(questions::add);
        assertThat(questions).hasSize(EXPECTED_SINGLE_FACT_COUNT);

        for (JsonNode question : questions) {
            String id = requireUniqueId(question, questionIds);
            assertThat(question.path("question").asString()).as("单事实题 %s 题干", id).isNotBlank();
            int expectedDocumentId = question.path("expectedDocumentId").asInt();
            assertThat(documents).as("单事实题 %s 引用不存在的文档 %s", id, expectedDocumentId)
                    .containsKey(expectedDocumentId);
            validateExpectedFacts(question.path("expectedFacts"), id);
        }
    }

    private void validatePermissionCases(JsonNode casesNode, Map<Integer, JsonNode> documents) {
        assertThat(casesNode.isArray()).isTrue();
        List<JsonNode> cases = new ArrayList<>();
        casesNode.forEach(cases::add);
        assertThat(cases).hasSize(EXPECTED_PERMISSION_CASE_COUNT);

        KnowledgeAccessService accessService = new KnowledgeAccessService();
        for (JsonNode permissionCase : cases) {
            String id = permissionCase.path("id").asString();
            assertThat(id).isNotBlank();
            assertThat(permissionCase.path("question").asString()).as("权限用例 %s 题干", id).isNotBlank();
            assertThat(permissionCase.has("allowedScope")).as("权限用例 %s 缺少 allowedScope", id).isTrue();
            assertThat(permissionCase.has("deniedScope")).as("权限用例 %s 缺少 deniedScope", id).isTrue();
            PermissionScope allowedScope = parseScope(permissionCase.path("allowedScope"), id + ".allowedScope");
            PermissionScope deniedScope = parseScope(permissionCase.path("deniedScope"), id + ".deniedScope");

            List<Integer> allowedDocumentIds = readIdList(permissionCase.path("allowedDocumentIds"), id,
                    "allowedDocumentIds");
            List<Integer> protectedDocumentIds = readIdList(permissionCase.path("protectedDocumentIds"), id,
                    "protectedDocumentIds");
            assertThat(allowedDocumentIds).as("权限用例 %s allowedDocumentIds 不得为空", id).isNotEmpty();
            assertThat(protectedDocumentIds).as("权限用例 %s protectedDocumentIds 不得为空", id).isNotEmpty();

            DocumentScopeFilter allowedFilter = accessService.documentScopeFilter(allowedScope);
            DocumentScopeFilter deniedFilter = accessService.documentScopeFilter(deniedScope);
            assertThat(accessService.visibleKnowledgeBaseIds(allowedScope, List.of(
                    new com.iboot.ai.domain.knowledge.KnowledgeBaseSummary(1L, 1, 1L, 1L, List.of()))))
                    .as("权限用例 %s 允许范围应能看到知识库", id).containsExactly(1L);
            for (Integer documentId : allowedDocumentIds) {
                JsonNode document = documents.get(documentId);
                assertThat(document).as("权限用例 %s allowedDocumentIds 引用不存在的文档 %s", id, documentId)
                        .isNotNull();
                assertThat(visible(allowedFilter, document))
                        .as("权限用例 %s 允许范围应可见文档 %s", id, documentId).isTrue();
            }
            for (Integer documentId : protectedDocumentIds) {
                assertThat(documents.get(documentId))
                        .as("权限用例 %s protectedDocumentIds 引用不存在的文档 %s", id, documentId).isNotNull();
                assertThat(visible(deniedFilter, documents.get(documentId)))
                        .as("权限用例 %s 拒绝范围不得可见受限文档 %s", id, documentId).isFalse();
            }
        }
    }

    private void validateExpectedFacts(JsonNode factsNode, String questionId) {
        assertThat(factsNode.isArray()).as("题目 %s expectedFacts 必须为数组", questionId).isTrue();
        List<JsonNode> facts = new ArrayList<>();
        factsNode.forEach(facts::add);
        assertThat(facts).as("题目 %s 预期要点不得为空", questionId).isNotEmpty();
        for (JsonNode fact : facts) {
            assertThat(fact.path("label").asString()).as("题目 %s 预期要点缺少 label", questionId).isNotBlank();
            JsonNode terms = fact.path("terms");
            assertThat(terms.isArray()).as("题目 %s 预期要点 terms 必须为数组", questionId).isTrue();
            List<String> values = new ArrayList<>();
            terms.forEach(term -> values.add(term.asString()));
            assertThat(values).as("题目 %s 预期要点 terms 不得为空", questionId).isNotEmpty();
            assertThat(values).as("题目 %s 预期要点 terms 不得包含空白", questionId)
                    .allSatisfy(term -> assertThat(term).isNotBlank());
        }
    }

    private String requireUniqueId(JsonNode question, Set<String> questionIds) {
        String id = question.path("id").asString();
        assertThat(id).isNotBlank();
        assertThat(questionIds.add(id)).as("题目 ID 不得重复：%s", id).isTrue();
        return id;
    }

    private List<Integer> readIdList(JsonNode node, String caseId, String field) {
        assertThat(node.isArray()).as("权限用例 %s %s 必须为数组", caseId, field).isTrue();
        List<Integer> ids = new ArrayList<>();
        node.forEach(element -> ids.add(element.asInt()));
        assertThat(ids).as("权限用例 %s %s 不得重复", caseId, field).doesNotHaveDuplicates();
        return ids;
    }

    private PermissionScope parseScope(JsonNode scopeNode, String label) {
        List<String> requiredFields = List.of("userId", "username", "superAdmin", "dataScope", "deptId",
                "visibleDeptIds", "kbVisibleDeptIds", "permissions", "roleCodes");
        for (String field : requiredFields) {
            assertThat(scopeNode.has(field)).as("%s 缺少字段 %s", label, field).isTrue();
        }
        return new PermissionScope(
                scopeNode.path("userId").asLong(),
                scopeNode.path("username").asString(),
                scopeNode.path("superAdmin").asBoolean(),
                scopeNode.hasNonNull("dataScope") ? scopeNode.path("dataScope").asInt() : null,
                scopeNode.hasNonNull("deptId") ? scopeNode.path("deptId").asLong() : null,
                readLongList(scopeNode.path("visibleDeptIds")),
                readLongList(scopeNode.path("kbVisibleDeptIds")),
                readStringList(scopeNode.path("permissions")),
                readStringList(scopeNode.path("roleCodes")));
    }

    private List<Long> readLongList(JsonNode array) {
        List<Long> values = new ArrayList<>();
        array.forEach(element -> values.add(element.asLong()));
        return values;
    }

    private List<String> readStringList(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(element -> values.add(element.asString()));
        return values;
    }

    private boolean visible(DocumentScopeFilter filter, JsonNode document) {
        return switch (filter.mode()) {
            case ALL -> true;
            case DENY -> false;
            case SELF -> filter.userId() != null && filter.userId() == document.path("ownerUserId").asLong();
            case DEPT -> filter.deptId() != null && filter.deptId() == document.path("ownerDeptId").asLong();
            case DEPTS -> filter.deptIds().contains(document.path("ownerDeptId").asLong());
        };
    }

    private JsonNode readResource(String resource) throws IOException {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
            if (input == null) {
                throw new IllegalStateException("缺少测试资源：" + resource);
            }
            return MAPPER.readTree(input.readAllBytes());
        }
    }
}
