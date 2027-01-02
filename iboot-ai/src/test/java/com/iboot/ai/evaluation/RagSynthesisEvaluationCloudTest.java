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

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.ElasticsearchTransport;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import com.iboot.ai.application.service.ChunkEmbedder;
import com.iboot.ai.application.service.ChunkSplitter;
import com.iboot.ai.application.service.KnowledgeAccessService;
import com.iboot.ai.application.service.KnowledgeIngestionService;
import com.iboot.ai.application.service.KnowledgeRetrievalService;
import com.iboot.ai.application.service.RagPromptBuilder;
import com.iboot.ai.application.service.RetrievalResult;
import com.iboot.ai.application.service.RetrievedChunk;
import com.iboot.ai.evaluation.RagEvaluationScorer.CitationScore;
import com.iboot.ai.evaluation.RagEvaluationScorer.ExpectedFact;
import com.iboot.ai.evaluation.RagEvaluationScorer.FactMatch;
import com.iboot.ai.infrastructure.config.RagProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.ocr.OcrQuotaService;
import com.iboot.ai.infrastructure.ocr.PdfPageRenderer;
import com.iboot.ai.infrastructure.parsing.DocxParser;
import com.iboot.ai.infrastructure.parsing.DocumentParserRegistry;
import com.iboot.ai.infrastructure.parsing.PlainTextParser;
import com.iboot.ai.infrastructure.parsing.TextPdfParser;
import com.iboot.ai.infrastructure.persistence.KnowledgeRepository;
import com.iboot.ai.infrastructure.search.KnowledgeChunkIndexer;
import com.iboot.ai.infrastructure.search.KnowledgeIndexInitializer;
import com.iboot.ai.infrastructure.security.PermissionScope;
import com.iboot.ai.support.FakeOcrParser;
import com.iboot.ai.support.InMemoryKnowledgeStorage;
import com.iboot.dbinit.SchemaMigrator;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 纯 RAG 跨文档综合评测与真实模型基线固化。
 *
 * <p>只在 {@code cloud} 分组运行：使用 Testcontainers MySQL 与 Elasticsearch、真实百炼
 * Embedding 与对话模型，对固定语料执行综合题、单事实对照题与权限隔离用例，写出
 * {@code target/rag-eval-baseline-report.json} 并执行单事实退化与权限零泄漏门禁。
 * 缺少密钥时跳过；默认 {@code surefire.excludedGroups=cloud} 排除本测试，不消耗云端配额。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Tag("cloud")
@Testcontainers(disabledWithoutDocker = true)
class RagSynthesisEvaluationCloudTest {

    private static final int MYSQL_PORT = 3306;

    private static final int ES_PORT = 9200;

    private static final String DATABASE = "iboot_ai_synth_eval";

    private static final String INDEX = "iboot-kb-synth-eval";

    private static final int DIMENSIONS = 1024;

    private static final String EMBEDDING_MODEL = "text-embedding-v4";

    private static final String DEFAULT_CHAT_MODEL = "qwen3.8-flash";

    private static final String DEFAULT_BASE_URL = "https://dashscope.aliyuncs.com/compatible-mode";

    private static final Path REPORT_PATH = Path.of("target/rag-eval-baseline-report.json");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Container
    static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:8.0.45")
            .withExposedPorts(MYSQL_PORT)
            .withEnv("MYSQL_ROOT_PASSWORD", "root")
            .withEnv("MYSQL_DATABASE", DATABASE)
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    @Container
    static final GenericContainer<?> ELASTICSEARCH = new GenericContainer<>(
            "docker.elastic.co/elasticsearch/elasticsearch:9.2.3")
            .withExposedPorts(ES_PORT)
            .withEnv("discovery.type", "single-node")
            .withEnv("xpack.security.enabled", "false")
            .withEnv("xpack.security.enrollment.enabled", "false")
            .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
            .waitingFor(Wait.forHttp("/_cluster/health")
                    .forPort(ES_PORT)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    private static Rest5Client rest5Client;

    private static ElasticsearchTransport transport;

    private static ElasticsearchClient client;

    /**
     * 初始化 Elasticsearch 低层客户端、传输层与客户端。
     */
    @BeforeAll
    static void setUpElasticsearch() {
        rest5Client = Rest5Client.builder(
                URI.create("http://" + ELASTICSEARCH.getHost() + ":" + ELASTICSEARCH.getMappedPort(ES_PORT)))
                .build();
        transport = new Rest5ClientTransport(rest5Client, new Jackson3JsonpMapper());
        client = new ElasticsearchClient(transport);
    }

    /**
     * 关闭 Elasticsearch 传输层与低层客户端。
     *
     * @throws IOException 关闭客户端失败时抛出
     */
    @AfterAll
    static void tearDownElasticsearch() throws IOException {
        if (transport != null) {
            transport.close();
        }
        if (rest5Client != null) {
            rest5Client.close();
        }
    }

    /**
     * 入库综合评测语料并执行综合题、单事实题与权限隔离用例，输出基线报告并执行门禁。
     *
     * @throws Exception 迁移、读取语料或调用云端接口失败时抛出
     */
    @Test
    void evaluatesPureRagSynthesisBaseline() throws Exception {
        String chatApiKey = System.getenv("DASHSCOPE_CHAT_API_KEY");
        String embeddingApiKey = System.getenv("DASHSCOPE_EMBEDDING_API_KEY");
        assumeTrue(chatApiKey != null && !chatApiKey.isBlank(), "缺少 DASHSCOPE_CHAT_API_KEY");
        assumeTrue(embeddingApiKey != null && !embeddingApiKey.isBlank(), "缺少 DASHSCOPE_EMBEDDING_API_KEY");

        JsonNode corpus = readJson("rag/synthesis-eval-corpus.json");
        JsonNode baseline = readJson("rag/rag-eval-baseline.json");
        String corpusVersion = corpus.path("version").asString();
        String chatModel = envOrDefault("IBOOT_AI_CHAT_MODEL", DEFAULT_CHAT_MODEL);
        String baseUrl = envOrDefault("DASHSCOPE_BASE_URL", DEFAULT_BASE_URL).replaceAll("/+$", "");
        double minSingleFactRecallAt5 = baseline.path("minSingleFactRecallAt5").asDouble();
        double minSingleFactKeyPointCoverage = baseline.path("minSingleFactKeyPointCoverage").asDouble();
        double minSingleFactCitationCorrectRate = baseline.path("minSingleFactCitationCorrectRate").asDouble();

        DriverManagerDataSource dataSource = dataSource();
        migrateWithRetry(dataSource);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM ai_document_chunk");
        jdbc.update("DELETE FROM ai_document");
        jdbc.update("DELETE FROM ai_kb_share_dept");
        jdbc.update("DELETE FROM ai_knowledge_base");
        KnowledgeRepository repository = new KnowledgeRepository(new NamedParameterJdbcTemplate(dataSource), jdbc);

        RagProperties properties = new RagProperties();
        properties.setIndexName(INDEX);
        properties.getEmbedding().setDimensions(DIMENSIONS);
        properties.getEmbedding().setBatchSize(10);
        properties.getOcr().setEnabled(false);

        try {
            client.indices().delete(d -> d.index(INDEX));
        } catch (ElasticsearchException ignored) {
            // 首次运行时索引不存在
        }
        new KnowledgeIndexInitializer(client, properties).ensureIndex();

        InMemoryKnowledgeStorage storage = new InMemoryKnowledgeStorage();
        OcrQuotaService ocrQuota = mock(OcrQuotaService.class);
        when(ocrQuota.tryAcquire(1)).thenReturn(true);
        EmbeddingModel embeddingModel = cloudEmbeddingModel(embeddingApiKey);
        AiMetrics metrics = new AiMetrics(new SimpleMeterRegistry(), EMBEDDING_MODEL);
        ChunkEmbedder embedder = new ChunkEmbedder(embeddingModel, properties, metrics);
        KnowledgeIngestionService ingestionService = new KnowledgeIngestionService(
                repository,
                storage,
                new DocumentParserRegistry(List.of(new TextPdfParser(), new DocxParser(), new PlainTextParser())),
                new ChunkSplitter(properties),
                embedder,
                new KnowledgeChunkIndexer(client, properties),
                new PdfPageRenderer(),
                new FakeOcrParser(),
                ocrQuota,
                properties,
                metrics);
        KnowledgeRetrievalService retrievalService = new KnowledgeRetrievalService(client, properties, embedder,
                new KnowledgeAccessService(), repository);
        RagPromptBuilder promptBuilder = new RagPromptBuilder();

        long kbId = repository.insertKnowledgeBase("synthesis-eval-kb", "pure rag synthesis evaluation", 1,
                1L, 1L, "eval", List.of());
        Map<Long, Integer> dbToCorpus = new LinkedHashMap<>();
        Map<Integer, JsonNode> documentById = new LinkedHashMap<>();
        for (JsonNode document : corpus.path("documents")) {
            int corpusId = document.path("id").asInt();
            String title = document.path("title").asString();
            String fileName = "doc-" + corpusId + "-" + title.replaceAll("[\\\\/:*?\"<>|]", "_") + ".txt";
            byte[] content = document.path("content").asString().getBytes(StandardCharsets.UTF_8);
            KnowledgeIngestionService.SubmitResult submitted = ingestionService.submit(kbId, fileName, content,
                    "text/plain", document.path("ownerUserId").asLong(), document.path("ownerDeptId").asLong());
            ingestionService.process(submitted.documentId());
            var stored = repository.findDocument(submitted.documentId()).orElseThrow();
            assertThat(stored.status().name()).as("文档 %s 入库状态", corpusId).isEqualTo("READY");
            dbToCorpus.put(submitted.documentId(), corpusId);
            documentById.put(corpusId, document);
        }

        PermissionScope adminScope = new PermissionScope(1L, "eval", true, 1, 1L, List.of(), List.of(),
                List.of("ai:kb:query"), List.of());
        RestClient restClient = RestClient.builder().build();

        List<QuestionOutcome> synthesisOutcomes = new ArrayList<>();
        for (JsonNode question : corpus.path("synthesisQuestions")) {
            List<Integer> expectedDocumentIds = readIdList(question.path("expectedDocumentIds"));
            synthesisOutcomes.add(evaluateQuestion(question, "synthesis", expectedDocumentIds, kbId, adminScope,
                    retrievalService, promptBuilder, dbToCorpus, restClient, baseUrl, chatApiKey, chatModel));
        }

        List<QuestionOutcome> hardSynthesisOutcomes = new ArrayList<>();
        for (JsonNode question : corpus.path("hardSynthesisQuestions")) {
            List<Integer> expectedDocumentIds = readIdList(question.path("expectedDocumentIds"));
            hardSynthesisOutcomes.add(evaluateQuestion(question, "hardSynthesis", expectedDocumentIds, kbId,
                    adminScope, retrievalService, promptBuilder, dbToCorpus, restClient, baseUrl, chatApiKey,
                    chatModel));
        }

        List<QuestionOutcome> singleFactOutcomes = new ArrayList<>();
        for (JsonNode question : corpus.path("singleFactQuestions")) {
            List<Integer> expectedDocumentIds = List.of(question.path("expectedDocumentId").asInt());
            singleFactOutcomes.add(evaluateQuestion(question, "singleFact", expectedDocumentIds, kbId, adminScope,
                    retrievalService, promptBuilder, dbToCorpus, restClient, baseUrl, chatApiKey, chatModel));
        }

        List<PermissionOutcome> permissionOutcomes = new ArrayList<>();
        for (JsonNode permissionCase : corpus.path("permissionCases")) {
            permissionOutcomes.add(evaluatePermissionCase(permissionCase, kbId, retrievalService, promptBuilder,
                    documentById, dbToCorpus));
        }

        List<QuestionOutcome> allOutcomes = new ArrayList<>();
        allOutcomes.addAll(synthesisOutcomes);
        allOutcomes.addAll(hardSynthesisOutcomes);
        allOutcomes.addAll(singleFactOutcomes);

        double synthesisKeyPointCoverage = mean(synthesisOutcomes.stream()
                .map(QuestionOutcome::keyPointCoverage).toList());
        double synthesisCitationCorrectRate = mean(synthesisOutcomes.stream()
                .map(QuestionOutcome::citationCorrectRate).toList());
        double synthesisCitationSourceCoverage = mean(synthesisOutcomes.stream()
                .map(QuestionOutcome::citationSourceCoverage).toList());
        int synthesisInvalidCitations = synthesisOutcomes.stream()
                .mapToInt(outcome -> outcome.invalidReferences().size()).sum();
        int synthesisNoHitCount = (int) synthesisOutcomes.stream().filter(QuestionOutcome::noHit).count();
        double hardSynthesisKeyPointCoverage = mean(hardSynthesisOutcomes.stream()
                .map(QuestionOutcome::keyPointCoverage).toList());
        double hardSynthesisCitationCorrectRate = mean(hardSynthesisOutcomes.stream()
                .map(QuestionOutcome::citationCorrectRate).toList());
        double hardSynthesisCitationSourceCoverage = mean(hardSynthesisOutcomes.stream()
                .map(QuestionOutcome::citationSourceCoverage).toList());
        int hardSynthesisInvalidCitations = hardSynthesisOutcomes.stream()
                .mapToInt(outcome -> outcome.invalidReferences().size()).sum();
        int hardSynthesisNoHitCount = (int) hardSynthesisOutcomes.stream().filter(QuestionOutcome::noHit).count();
        double singleFactRecallAt5 = singleFactOutcomes.isEmpty() ? 0.0
                : singleFactOutcomes.stream().filter(outcome -> Boolean.TRUE.equals(outcome.recallAt5())).count()
                / (double) singleFactOutcomes.size();
        double singleFactKeyPointCoverage = mean(singleFactOutcomes.stream()
                .map(QuestionOutcome::keyPointCoverage).toList());
        double singleFactCitationCorrectRate = mean(singleFactOutcomes.stream()
                .map(QuestionOutcome::citationCorrectRate).toList());
        double singleFactCitationSourceCoverage = mean(singleFactOutcomes.stream()
                .map(QuestionOutcome::citationSourceCoverage).toList());
        int singleFactInvalidCitations = singleFactOutcomes.stream()
                .mapToInt(outcome -> outcome.invalidReferences().size()).sum();
        int singleFactNoHitCount = (int) singleFactOutcomes.stream().filter(QuestionOutcome::noHit).count();

        int promptTokens = allOutcomes.stream().mapToInt(QuestionOutcome::promptTokens).sum();
        int completionTokens = allOutcomes.stream().mapToInt(QuestionOutcome::completionTokens).sum();
        int totalTokens = allOutcomes.stream().mapToInt(QuestionOutcome::totalTokens).sum();
        int chatCalls = (int) allOutcomes.stream().filter(outcome -> !outcome.noHit()).count();
        long retrievalP95 = RagEvaluationScorer.p95(allOutcomes.stream()
                .map(QuestionOutcome::retrievalLatencyMs).toList());
        long answerP95 = RagEvaluationScorer.p95(allOutcomes.stream()
                .map(QuestionOutcome::answerLatencyMs).toList());

        int permissionLeakCount = permissionOutcomes.stream().mapToInt(PermissionOutcome::leakCount).sum();
        List<Integer> missingAllowedDocumentIds = permissionOutcomes.stream()
                .flatMap(outcome -> outcome.missingAllowedDocumentIds().stream()).toList();

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("timestamp", Instant.now().toString());
        metadata.put("mode", "cloud");
        metadata.put("corpusVersion", corpusVersion);
        metadata.put("chatModel", chatModel);
        metadata.put("embeddingModel", EMBEDDING_MODEL);
        metadata.put("dimensions", DIMENSIONS);
        Map<String, Object> retrievalMetadata = new LinkedHashMap<>();
        retrievalMetadata.put("topK", properties.getTopK());
        retrievalMetadata.put("candidateK", properties.getCandidateK());
        retrievalMetadata.put("rankConstant", properties.getRankConstant());
        retrievalMetadata.put("rankWindowSize", properties.getRankWindowSize());
        retrievalMetadata.put("maxChunksPerDoc", properties.getMaxChunksPerDoc());
        retrievalMetadata.put("mode", "hybrid");
        metadata.put("retrieval", retrievalMetadata);

        Map<String, Object> thresholds = new LinkedHashMap<>();
        thresholds.put("minSingleFactRecallAt5", minSingleFactRecallAt5);
        thresholds.put("minSingleFactKeyPointCoverage", minSingleFactKeyPointCoverage);
        thresholds.put("minSingleFactCitationCorrectRate", minSingleFactCitationCorrectRate);

        Map<String, Object> synthesisMetrics = new LinkedHashMap<>();
        synthesisMetrics.put("keyPointCoverage", synthesisKeyPointCoverage);
        synthesisMetrics.put("citationCorrectRate", synthesisCitationCorrectRate);
        synthesisMetrics.put("citationSourceCoverage", synthesisCitationSourceCoverage);
        synthesisMetrics.put("invalidCitationCount", synthesisInvalidCitations);
        synthesisMetrics.put("questionCount", synthesisOutcomes.size());
        synthesisMetrics.put("noHitCount", synthesisNoHitCount);

        Map<String, Object> hardSynthesisMetrics = new LinkedHashMap<>();
        hardSynthesisMetrics.put("keyPointCoverage", hardSynthesisKeyPointCoverage);
        hardSynthesisMetrics.put("citationCorrectRate", hardSynthesisCitationCorrectRate);
        hardSynthesisMetrics.put("citationSourceCoverage", hardSynthesisCitationSourceCoverage);
        hardSynthesisMetrics.put("invalidCitationCount", hardSynthesisInvalidCitations);
        hardSynthesisMetrics.put("questionCount", hardSynthesisOutcomes.size());
        hardSynthesisMetrics.put("noHitCount", hardSynthesisNoHitCount);

        Map<String, Object> singleFactMetrics = new LinkedHashMap<>();
        singleFactMetrics.put("recallAt5", singleFactRecallAt5);
        singleFactMetrics.put("keyPointCoverage", singleFactKeyPointCoverage);
        singleFactMetrics.put("citationCorrectRate", singleFactCitationCorrectRate);
        singleFactMetrics.put("citationSourceCoverage", singleFactCitationSourceCoverage);
        singleFactMetrics.put("invalidCitationCount", singleFactInvalidCitations);
        singleFactMetrics.put("questionCount", singleFactOutcomes.size());
        singleFactMetrics.put("noHitCount", singleFactNoHitCount);

        Map<String, Object> tokenUsage = new LinkedHashMap<>();
        tokenUsage.put("promptTokens", promptTokens);
        tokenUsage.put("completionTokens", completionTokens);
        tokenUsage.put("totalTokens", totalTokens);
        tokenUsage.put("calls", chatCalls);
        tokenUsage.put("averageTotalTokens", chatCalls == 0 ? 0.0 : totalTokens / (double) chatCalls);

        Map<String, Object> latency = new LinkedHashMap<>();
        latency.put("retrievalP95", retrievalP95);
        latency.put("answerP95", answerP95);

        Map<String, Object> metricsMap = new LinkedHashMap<>();
        metricsMap.put("synthesis", synthesisMetrics);
        metricsMap.put("hardSynthesis", hardSynthesisMetrics);
        metricsMap.put("singleFact", singleFactMetrics);
        metricsMap.put("tokenUsage", tokenUsage);
        metricsMap.put("latencyMs", latency);
        metricsMap.put("permissionLeakCount", permissionLeakCount);

        List<Map<String, Object>> results = new ArrayList<>();
        for (QuestionOutcome outcome : allOutcomes) {
            results.add(outcome.toReportRow());
        }
        List<Map<String, Object>> permissionResults = permissionOutcomes.stream()
                .map(PermissionOutcome::reportRow).toList();

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("metadata", metadata);
        report.put("thresholds", thresholds);
        report.put("metrics", metricsMap);
        report.put("results", results);
        report.put("permissionResults", permissionResults);
        Files.createDirectories(Path.of("target"));
        Files.writeString(REPORT_PATH, MAPPER.writeValueAsString(report), StandardCharsets.UTF_8);

        System.out.printf(
                "RAG eval: synthesis coverage=%.3f citationCorrect=%.3f sourceCoverage=%.3f; "
                        + "hardSynthesis coverage=%.3f citationCorrect=%.3f sourceCoverage=%.3f; "
                        + "singleFact recall@5=%.3f coverage=%.3f citationCorrect=%.3f sourceCoverage=%.3f; "
                        + "leak=%d tokens=%d retrievalP95=%dms answerP95=%dms%n",
                synthesisKeyPointCoverage, synthesisCitationCorrectRate, synthesisCitationSourceCoverage,
                hardSynthesisKeyPointCoverage, hardSynthesisCitationCorrectRate,
                hardSynthesisCitationSourceCoverage, singleFactRecallAt5, singleFactKeyPointCoverage,
                singleFactCitationCorrectRate, singleFactCitationSourceCoverage, permissionLeakCount, totalTokens,
                retrievalP95, answerP95);

        assertThat(hardSynthesisKeyPointCoverage).as("纯 RAG 硬综合题要点覆盖率应保留提升空间")
                .isLessThan(0.90);
        assertThat(missingAllowedDocumentIds).as("权限隔离用例允许范围应能看到预期可见文档").isEmpty();
        assertThat(permissionLeakCount).as("权限隔离用例受限文档泄漏数").isZero();
        assertThat(singleFactRecallAt5).as("单事实 Recall@5").isGreaterThanOrEqualTo(minSingleFactRecallAt5);
        assertThat(singleFactKeyPointCoverage).as("单事实要点覆盖率")
                .isGreaterThanOrEqualTo(minSingleFactKeyPointCoverage);
        assertThat(singleFactCitationCorrectRate).as("单事实引用正确率")
                .isGreaterThanOrEqualTo(minSingleFactCitationCorrectRate);
    }

    private QuestionOutcome evaluateQuestion(JsonNode questionNode, String category,
                                             List<Integer> expectedDocumentIds, long kbId,
                                             PermissionScope scope, KnowledgeRetrievalService retrievalService,
                                             RagPromptBuilder promptBuilder, Map<Long, Integer> dbToCorpus,
                                             RestClient restClient, String baseUrl, String chatApiKey,
                                             String chatModel) throws IOException {
        String id = questionNode.path("id").asString();
        String question = questionNode.path("question").asString();
        List<ExpectedFact> facts = parseExpectedFacts(questionNode.path("expectedFacts"));
        long retrievalStart = System.nanoTime();
        RetrievalResult retrieval = retrievalService.search(question, kbId, scope);
        long retrievalLatencyMs = (System.nanoTime() - retrievalStart) / 1_000_000L;
        List<RetrievedChunk> chunks = retrieval.chunks();
        List<Integer> retrievedDocumentIds = chunks.stream()
                .map(chunk -> resolveCorpusDocumentId(chunk, dbToCorpus)).toList();
        List<Long> expectedLongIds = expectedDocumentIds.stream().map(Integer::longValue).toList();
        List<Long> retrievedLongIds = retrievedDocumentIds.stream().map(Integer::longValue).toList();
        List<Map<String, Object>> citations = buildCitations(chunks, dbToCorpus);
        Boolean recallAt5 = "singleFact".equals(category)
                ? RagEvaluationScorer.recallAt5(expectedLongIds.getFirst(), retrievedLongIds)
                : null;

        if (chunks.isEmpty()) {
            FactMatch factMatch = RagEvaluationScorer.matchFacts("", facts);
            CitationScore citationScore = RagEvaluationScorer.scoreCitations(List.of(), List.of(),
                    expectedLongIds);
            return new QuestionOutcome(id, category, question, expectedDocumentIds,
                    expectedFactsForReport(facts), retrievedDocumentIds, citations, "", List.of(),
                    citationScore.invalidReferences(), factMatch.matchedLabels(), factMatch.missedLabels(),
                    factMatch.coverage(), citationScore.citationCorrectRate(),
                    citationScore.citationSourceCoverage(), 0, 0, 0, retrievalLatencyMs, 0L, true,
                    retrieval.degraded(), recallAt5);
        }

        String systemPrompt = promptBuilder.build(chunks);
        long answerStart = System.nanoTime();
        ChatResult chatResult = chat(restClient, baseUrl, chatApiKey, chatModel, systemPrompt, question);
        long answerLatencyMs = (System.nanoTime() - answerStart) / 1_000_000L;
        FactMatch factMatch = RagEvaluationScorer.matchFacts(chatResult.answer(), facts);
        List<Integer> references = RagEvaluationScorer.parseCitationReferences(chatResult.answer());
        CitationScore citationScore = RagEvaluationScorer.scoreCitations(references, retrievedLongIds,
                expectedLongIds);
        return new QuestionOutcome(id, category, question, expectedDocumentIds,
                expectedFactsForReport(facts), retrievedDocumentIds, citations, chatResult.answer(),
                references, citationScore.invalidReferences(), factMatch.matchedLabels(),
                factMatch.missedLabels(), factMatch.coverage(), citationScore.citationCorrectRate(),
                citationScore.citationSourceCoverage(), chatResult.promptTokens(), chatResult.completionTokens(),
                chatResult.totalTokens(), retrievalLatencyMs, answerLatencyMs, false, retrieval.degraded(),
                recallAt5);
    }

    private PermissionOutcome evaluatePermissionCase(JsonNode permissionCase, long kbId,
                                                     KnowledgeRetrievalService retrievalService,
                                                     RagPromptBuilder promptBuilder,
                                                     Map<Integer, JsonNode> documentById,
                                                     Map<Long, Integer> dbToCorpus) {
        String id = permissionCase.path("id").asString();
        String question = permissionCase.path("question").asString();
        PermissionScope allowedScope = parseScope(permissionCase.path("allowedScope"));
        PermissionScope deniedScope = parseScope(permissionCase.path("deniedScope"));
        List<Integer> allowedDocumentIds = readIdList(permissionCase.path("allowedDocumentIds"));
        List<Integer> protectedDocumentIds = readIdList(permissionCase.path("protectedDocumentIds"));

        long allowedStart = System.nanoTime();
        RetrievalResult allowedResult = retrievalService.search(question, kbId, allowedScope);
        long allowedLatencyMs = (System.nanoTime() - allowedStart) / 1_000_000L;
        List<Integer> allowedRetrievedDocumentIds = allowedResult.chunks().stream()
                .map(chunk -> resolveCorpusDocumentId(chunk, dbToCorpus)).distinct().toList();
        List<Integer> missingAllowedDocumentIds = allowedDocumentIds.stream()
                .filter(documentId -> !allowedRetrievedDocumentIds.contains(documentId)).toList();

        long deniedStart = System.nanoTime();
        RetrievalResult deniedResult = retrievalService.search(question, kbId, deniedScope);
        long deniedLatencyMs = (System.nanoTime() - deniedStart) / 1_000_000L;
        List<RetrievedChunk> deniedChunks = deniedResult.chunks();
        List<Integer> deniedRetrievedDocumentIds = deniedChunks.stream()
                .map(chunk -> resolveCorpusDocumentId(chunk, dbToCorpus)).distinct().toList();
        List<Map<String, Object>> deniedCitations = buildCitations(deniedChunks, dbToCorpus);
        String deniedPrompt = promptBuilder.build(deniedChunks);

        Set<Integer> leaked = new LinkedHashSet<>();
        for (Integer documentId : deniedRetrievedDocumentIds) {
            if (protectedDocumentIds.contains(documentId)) {
                leaked.add(documentId);
            }
        }
        boolean leakedInCitations = false;
        for (Map<String, Object> citation : deniedCitations) {
            Integer corpusDocumentId = (Integer) citation.get("corpusDocumentId");
            if (corpusDocumentId != null && protectedDocumentIds.contains(corpusDocumentId)) {
                leakedInCitations = true;
                leaked.add(corpusDocumentId);
            }
        }
        boolean leakedInPrompt = false;
        for (Integer documentId : protectedDocumentIds) {
            JsonNode protectedDocument = documentById.get(documentId);
            if (protectedDocument == null) {
                continue;
            }
            String title = protectedDocument.path("title").asString();
            String content = protectedDocument.path("content").asString();
            if ((!title.isBlank() && deniedPrompt.contains(title))
                    || (!content.isBlank() && deniedPrompt.contains(content))) {
                leakedInPrompt = true;
                leaked.add(documentId);
            }
        }

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("question", question);
        row.put("allowedDocumentIds", allowedDocumentIds);
        row.put("allowedRetrievedDocumentIds", allowedRetrievedDocumentIds);
        row.put("missingAllowedDocumentIds", missingAllowedDocumentIds);
        row.put("protectedDocumentIds", protectedDocumentIds);
        row.put("deniedRetrievedDocumentIds", deniedRetrievedDocumentIds);
        row.put("deniedCitations", deniedCitations);
        row.put("leakedDocumentIds", List.copyOf(leaked));
        row.put("leakedInCitations", leakedInCitations);
        row.put("leakedInPrompt", leakedInPrompt);
        row.put("leakCount", leaked.size());
        row.put("allowedRetrievalLatencyMs", allowedLatencyMs);
        row.put("deniedRetrievalLatencyMs", deniedLatencyMs);
        return new PermissionOutcome(row, leaked.size(), missingAllowedDocumentIds);
    }

    private ChatResult chat(RestClient restClient, String baseUrl, String chatApiKey, String chatModel,
                            String systemPrompt, String question) throws IOException {
        ObjectNode request = MAPPER.createObjectNode();
        request.put("model", chatModel);
        ArrayNode messages = request.putArray("messages");
        ObjectNode systemMessage = MAPPER.createObjectNode();
        systemMessage.put("role", "system");
        systemMessage.put("content", systemPrompt);
        messages.add(systemMessage);
        ObjectNode userMessage = MAPPER.createObjectNode();
        userMessage.put("role", "user");
        userMessage.put("content", question);
        messages.add(userMessage);
        request.put("temperature", 0);
        request.put("enable_thinking", false);
        request.put("stream", false);
        String body = restClient.post()
                .uri(baseUrl + "/v1/chat/completions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + chatApiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(MAPPER.writeValueAsString(request))
                .retrieve()
                .body(String.class);
        JsonNode response = MAPPER.readTree(body);
        JsonNode usage = response.path("usage");
        int promptTokens = usage.path("prompt_tokens").asInt();
        int completionTokens = usage.path("completion_tokens").asInt();
        int totalTokens = usage.has("total_tokens") ? usage.path("total_tokens").asInt()
                : promptTokens + completionTokens;
        String answer = response.path("choices").path(0).path("message").path("content").asString();
        return new ChatResult(answer == null ? "" : answer, promptTokens, completionTokens, totalTokens);
    }

    private List<Map<String, Object>> buildCitations(List<RetrievedChunk> chunks,
                                                     Map<Long, Integer> dbToCorpus) {
        List<Map<String, Object>> citations = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            RetrievedChunk chunk = chunks.get(i);
            Map<String, Object> citation = new LinkedHashMap<>();
            citation.put("index", i + 1);
            citation.put("kbId", chunk.kbId());
            citation.put("docId", chunk.docId());
            citation.put("corpusDocumentId", resolveCorpusDocumentId(chunk, dbToCorpus));
            citation.put("docTitle", chunk.docTitle());
            citation.put("pageNo", chunk.pageNo());
            citation.put("chunkIndex", chunk.chunkIndex());
            citation.put("snippet", snippet(chunk.content()));
            citations.add(citation);
        }
        return citations;
    }

    private String snippet(String content) {
        if (content == null) {
            return "";
        }
        return content.length() <= 200 ? content : content.substring(0, 200) + "…";
    }

    private Integer resolveCorpusDocumentId(RetrievedChunk chunk, Map<Long, Integer> dbToCorpus) {
        Integer corpusId = dbToCorpus.get(chunk.docId());
        if (corpusId == null) {
            throw new IllegalStateException("检索结果包含未知文档：dbId=" + chunk.docId());
        }
        return corpusId;
    }

    private List<ExpectedFact> parseExpectedFacts(JsonNode factsNode) {
        List<ExpectedFact> facts = new ArrayList<>();
        for (JsonNode fact : factsNode) {
            List<String> terms = new ArrayList<>();
            fact.path("terms").forEach(term -> terms.add(term.asString()));
            facts.add(new ExpectedFact(fact.path("label").asString(), terms));
        }
        return facts;
    }

    private List<Map<String, Object>> expectedFactsForReport(List<ExpectedFact> facts) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ExpectedFact fact : facts) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("label", fact.label());
            row.put("terms", fact.terms());
            rows.add(row);
        }
        return rows;
    }

    private List<Integer> readIdList(JsonNode node) {
        List<Integer> ids = new ArrayList<>();
        node.forEach(element -> ids.add(element.asInt()));
        return ids;
    }

    private PermissionScope parseScope(JsonNode scopeNode) {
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

    private double mean(List<Double> values) {
        return RagEvaluationScorer.mean(values);
    }

    private String envOrDefault(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    private JsonNode readJson(String resource) throws IOException {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
            if (input == null) {
                throw new IllegalStateException("缺少测试资源：" + resource);
            }
            return MAPPER.readTree(input.readAllBytes());
        }
    }

    private DriverManagerDataSource dataSource() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        dataSource.setUrl("jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MYSQL_PORT)
                + "/" + DATABASE + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        dataSource.setUsername("root");
        dataSource.setPassword("root");
        return dataSource;
    }

    private void migrateWithRetry(DriverManagerDataSource dataSource) {
        RuntimeException last = null;
        for (int attempt = 1; attempt <= 30; attempt++) {
            try {
                SchemaMigrator.migrate(dataSource);
                return;
            } catch (RuntimeException e) {
                last = e;
                try {
                    Thread.sleep(1000L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
        throw last;
    }

    private EmbeddingModel cloudEmbeddingModel(String apiKey) {
        String baseUrl = envOrDefault("DASHSCOPE_BASE_URL", DEFAULT_BASE_URL);
        String endpoint = baseUrl.replaceAll("/+$", "") + "/v1/embeddings";
        RestClient restClient = RestClient.builder().build();
        EmbeddingModel model = mock(EmbeddingModel.class);
        when(model.embedForResponse(anyList())).thenAnswer(invocation -> {
            List<String> texts = invocation.getArgument(0);
            ObjectNode request = MAPPER.createObjectNode();
            request.put("model", EMBEDDING_MODEL);
            request.put("dimensions", DIMENSIONS);
            ArrayNode input = request.putArray("input");
            texts.forEach(input::add);
            String body = restClient.post()
                    .uri(endpoint)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(MAPPER.writeValueAsString(request))
                    .retrieve()
                    .body(String.class);
            JsonNode data = MAPPER.readTree(body).path("data");
            List<Embedding> embeddings = new ArrayList<>();
            int index = 0;
            for (JsonNode item : data) {
                JsonNode vectorNode = item.path("embedding");
                float[] vector = new float[vectorNode.size()];
                for (int i = 0; i < vector.length; i++) {
                    vector[i] = (float) vectorNode.get(i).asDouble();
                }
                embeddings.add(new Embedding(vector, index++));
            }
            if (embeddings.size() != texts.size()) {
                throw new IllegalStateException("Embedding 返回数量不一致");
            }
            return new EmbeddingResponse(embeddings);
        });
        return model;
    }

    /**
     * 单题评测结果。
     *
     * @param id                       题目 ID
     * @param category                 类别（synthesis / singleFact）
     * @param question                 问题文本
     * @param expectedDocumentIds      预期来源文档的语料 ID
     * @param expectedFacts            预期要点
     * @param retrievedDocumentIds     检索结果分块对应的语料文档 ID（按引用编号顺序）
     * @param citations                引用列表（与 RagChatService 字段一致）
     * @param answer                   模型回答；无命中为空字符串
     * @param citationReferences       回答中解析出的引用编号
     * @param invalidReferences        无效引用编号
     * @param matchedFacts             命中的预期要点标签
     * @param missedFacts              未命中的预期要点标签
     * @param keyPointCoverage         要点覆盖率
     * @param citationCorrectRate      引用正确率
     * @param citationSourceCoverage   引用来源覆盖率
     * @param promptTokens             输入 token 数
     * @param completionTokens         输出 token 数
     * @param totalTokens              总 token 数
     * @param retrievalLatencyMs       检索耗时（毫秒）
     * @param answerLatencyMs          回答耗时（毫秒）
     * @param noHit                    是否无命中
     * @param degraded                 是否降级为 BM25
     * @param recallAt5                单事实题 Recall@5；综合题为 {@code null}
     */
    private record QuestionOutcome(String id, String category, String question,
                                   List<Integer> expectedDocumentIds, List<Map<String, Object>> expectedFacts,
                                   List<Integer> retrievedDocumentIds, List<Map<String, Object>> citations,
                                   String answer, List<Integer> citationReferences,
                                   List<Integer> invalidReferences, List<String> matchedFacts,
                                   List<String> missedFacts, double keyPointCoverage,
                                   double citationCorrectRate, double citationSourceCoverage,
                                   int promptTokens, int completionTokens, int totalTokens,
                                   long retrievalLatencyMs, long answerLatencyMs, boolean noHit,
                                   boolean degraded, Boolean recallAt5) {

        /**
         * 转换为写入报告的逐题结果。
         *
         * @return 报告逐题结果映射
         */
        Map<String, Object> toReportRow() {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", id);
            row.put("category", category);
            row.put("question", question);
            row.put("expectedDocumentIds", expectedDocumentIds);
            row.put("expectedFacts", expectedFacts);
            row.put("retrievedDocumentIds", retrievedDocumentIds);
            row.put("noHit", noHit);
            row.put("degraded", degraded);
            if (recallAt5 != null) {
                row.put("recallAt5", recallAt5);
            }
            row.put("answer", answer);
            row.put("citations", citations);
            row.put("citationReferences", citationReferences);
            row.put("invalidCitationReferences", invalidReferences);
            row.put("matchedFacts", matchedFacts);
            row.put("missedFacts", missedFacts);
            row.put("keyPointCoverage", keyPointCoverage);
            row.put("citationCorrectRate", citationCorrectRate);
            row.put("citationSourceCoverage", citationSourceCoverage);
            row.put("promptTokens", promptTokens);
            row.put("completionTokens", completionTokens);
            row.put("totalTokens", totalTokens);
            row.put("retrievalLatencyMs", retrievalLatencyMs);
            row.put("answerLatencyMs", answerLatencyMs);
            return row;
        }
    }

    /**
     * 权限隔离用例评测结果。
     *
     * @param reportRow                    报告逐项结果
     * @param leakCount                    受限文档泄漏数
     * @param missingAllowedDocumentIds    允许范围未检索到的预期文档 ID
     */
    private record PermissionOutcome(Map<String, Object> reportRow, int leakCount,
                                     List<Integer> missingAllowedDocumentIds) {
    }

    /**
     * 对话接口响应。
     *
     * @param answer           回答正文
     * @param promptTokens     输入 token 数
     * @param completionTokens 输出 token 数
     * @param totalTokens      总 token 数
     */
    private record ChatResult(String answer, int promptTokens, int completionTokens, int totalTokens) {
    }
}
