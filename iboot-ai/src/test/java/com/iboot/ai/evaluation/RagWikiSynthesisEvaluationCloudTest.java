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
import com.iboot.ai.application.service.QuotaService;
import com.iboot.ai.application.service.RagPromptBuilder;
import com.iboot.ai.application.service.RetrievalResult;
import com.iboot.ai.application.service.RetrievedChunk;
import com.iboot.ai.application.service.wiki.CombinedRetrieval;
import com.iboot.ai.application.service.wiki.OpenAiWikiCompileModel;
import com.iboot.ai.application.service.wiki.WikiAccessService;
import com.iboot.ai.application.service.wiki.WikiCompilationService;
import com.iboot.ai.application.service.wiki.WikiCompileExecutor;
import com.iboot.ai.application.service.wiki.WikiCompileModel;
import com.iboot.ai.application.service.wiki.WikiCompileModelResult;
import com.iboot.ai.application.service.wiki.WikiCompileParser;
import com.iboot.ai.application.service.wiki.WikiCompilePromptBuilder;
import com.iboot.ai.application.service.wiki.WikiContentCodec;
import com.iboot.ai.application.service.wiki.WikiPageRetrievalService;
import com.iboot.ai.application.service.wiki.WikiRetrievalOrchestrator;
import com.iboot.ai.application.service.wiki.WikiRetrievedPage;
import com.iboot.ai.application.service.wiki.WikiReviewService;
import com.iboot.ai.domain.knowledge.DocumentChunk;
import com.iboot.ai.domain.knowledge.KnowledgeDocument;
import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiClaimSource;
import com.iboot.ai.domain.wiki.WikiCompileJob;
import com.iboot.ai.domain.wiki.WikiCompileJobStatus;
import com.iboot.ai.domain.wiki.WikiCompileTrigger;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageRevision;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.evaluation.RagEvaluationScorer.CitationScore;
import com.iboot.ai.evaluation.RagEvaluationScorer.ExpectedFact;
import com.iboot.ai.evaluation.RagEvaluationScorer.FactMatch;
import com.iboot.ai.infrastructure.config.RagProperties;
import com.iboot.ai.infrastructure.config.WikiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.ocr.OcrQuotaService;
import com.iboot.ai.infrastructure.ocr.PdfPageRenderer;
import com.iboot.ai.infrastructure.parsing.DocxParser;
import com.iboot.ai.infrastructure.parsing.DocumentParserRegistry;
import com.iboot.ai.infrastructure.parsing.PlainTextParser;
import com.iboot.ai.infrastructure.parsing.TextPdfParser;
import com.iboot.ai.infrastructure.persistence.KnowledgeRepository;
import com.iboot.ai.infrastructure.persistence.WikiRepository;
import com.iboot.ai.infrastructure.search.KnowledgeChunkIndexer;
import com.iboot.ai.infrastructure.search.KnowledgeIndexInitializer;
import com.iboot.ai.infrastructure.search.WikiIndexInitializer;
import com.iboot.ai.infrastructure.search.WikiPageIndexer;
import com.iboot.ai.infrastructure.security.PermissionScope;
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
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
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
import java.time.LocalDateTime;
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
 * Wiki 增强真实模型对照评测。
 *
 * <p>只在 {@code cloud} 分组运行：使用真实编译与对话模型、真实 Embedding 与 Testcontainers
 * MySQL/Elasticsearch，编译并发布 24 篇综合评测语料页面，比较 Wiki 增强与原纯 RAG 基线，
 * 输出 {@code target/rag-eval-wiki-report.json} 并执行固定门禁。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Tag("cloud")
@Testcontainers(disabledWithoutDocker = true)
class RagWikiSynthesisEvaluationCloudTest {

    private static final int MYSQL_PORT = 3306;

    private static final int ES_PORT = 9200;

    private static final String DATABASE = "iboot_ai_wiki_eval";

    private static final String CHUNK_INDEX = "iboot-kb-wiki-eval-chunks";

    private static final String WIKI_INDEX = "iboot-wiki-eval-pages";

    private static final int DIMENSIONS = 1024;

    private static final String EMBEDDING_MODEL = "text-embedding-v4";

    private static final String DEFAULT_CHAT_MODEL = "qwen3.8-flash";

    private static final String DEFAULT_BASE_URL = "https://dashscope.aliyuncs.com/compatible-mode";

    private static final Path REPORT_PATH = Path.of("target/rag-eval-wiki-report.json");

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
     * 初始化 Elasticsearch 客户端。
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
     * 关闭 Elasticsearch 客户端。
     *
     * @throws IOException 关闭失败时抛出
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
     * 编译并发布语料页面后执行 Wiki 增强对照评测与门禁。
     *
     * @throws Exception 迁移、读取语料或模型调用失败时抛出
     */
    @Test
    void evaluatesWikiAgainstPureRagBaseline() throws Exception {
        String chatApiKey = System.getenv("DASHSCOPE_CHAT_API_KEY");
        String embeddingApiKey = System.getenv("DASHSCOPE_EMBEDDING_API_KEY");
        assumeTrue(chatApiKey != null && !chatApiKey.isBlank(), "缺少 DASHSCOPE_CHAT_API_KEY");
        assumeTrue(embeddingApiKey != null && !embeddingApiKey.isBlank(), "缺少 DASHSCOPE_EMBEDDING_API_KEY");

        JsonNode corpus = readJson("rag/synthesis-eval-corpus.json");
        JsonNode baseline = readJson("rag/rag-eval-baseline.json");
        String corpusVersion = corpus.path("version").asString();
        String chatModel = envOrDefault("IBOOT_AI_CHAT_MODEL", DEFAULT_CHAT_MODEL);
        String baseUrl = envOrDefault("DASHSCOPE_BASE_URL", DEFAULT_BASE_URL).replaceAll("/+$", "");
        JsonNode gate = baseline.path("wikiGate");
        double minSingleFactRecallAt5 = baseline.path("minSingleFactRecallAt5").asDouble();
        double minSingleFactKeyPoint = baseline.path("minSingleFactKeyPointCoverage").asDouble();
        double minSingleFactCitation = baseline.path("minSingleFactCitationCorrectRate").asDouble();
        double minHardKeyPoint = gate.path("minHardSynthesisKeyPointCoverage").asDouble();
        double minHardCitation = gate.path("minHardSynthesisCitationCorrectRate").asDouble();
        double minHardCoverage = gate.path("minHardSynthesisCitationSourceCoverage").asDouble();
        double minHardImprovement = gate.path("minHardSynthesisImprovement").asDouble();
        double minExistingKeyPoint = gate.path("minExistingSynthesisKeyPointCoverage").asDouble();
        double minExistingCitation = gate.path("minExistingSynthesisCitationCorrectRate").asDouble();
        JsonNode pureReference = baseline.path("pureRagReference");
        double pureHardKeyPoint = pureReference.path("hardSynthesis").path("keyPointCoverage").asDouble();
        double pureHardCitation = pureReference.path("hardSynthesis").path("citationCorrectRate").asDouble();
        double pureHardCoverage = pureReference.path("hardSynthesis").path("citationSourceCoverage").asDouble();

        DriverManagerDataSource dataSource = dataSource();
        migrateWithRetry(dataSource);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        cleanTables(jdbc);
        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(dataSource);
        KnowledgeRepository knowledgeRepository = new KnowledgeRepository(named, jdbc);
        WikiRepository wikiRepository = new WikiRepository(named, jdbc);
        TransactionTemplate transactionTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

        RagProperties ragProperties = new RagProperties();
        ragProperties.setIndexName(CHUNK_INDEX);
        ragProperties.getEmbedding().setDimensions(DIMENSIONS);
        ragProperties.getEmbedding().setBatchSize(10);
        ragProperties.getOcr().setEnabled(false);
        WikiProperties wikiProperties = new WikiProperties();
        wikiProperties.setEnabled(true);
        wikiProperties.setIndexName(WIKI_INDEX);
        wikiProperties.setTopK(3);
        wikiProperties.setCandidateK(20);
        wikiProperties.setRankConstant(60);

        deleteIndexQuietly(CHUNK_INDEX);
        deleteIndexQuietly(WIKI_INDEX);
        new KnowledgeIndexInitializer(client, ragProperties).ensureIndex();
        new WikiIndexInitializer(client, ragProperties, wikiProperties).ensureIndex();

        OcrQuotaService ocrQuota = mock(OcrQuotaService.class);
        when(ocrQuota.tryAcquire(1)).thenReturn(true);
        EmbeddingModel embeddingModel = cloudEmbeddingModel(embeddingApiKey);
        AiMetrics metrics = new AiMetrics(new SimpleMeterRegistry(), EMBEDDING_MODEL);
        ChunkEmbedder embedder = new ChunkEmbedder(embeddingModel, ragProperties, metrics);
        KnowledgeIngestionService ingestionService = new KnowledgeIngestionService(
                knowledgeRepository, new InMemoryKnowledgeStorage(),
                new DocumentParserRegistry(List.of(new TextPdfParser(), new DocxParser(), new PlainTextParser())),
                new ChunkSplitter(ragProperties), embedder,
                new KnowledgeChunkIndexer(client, ragProperties), new PdfPageRenderer(),
                new com.iboot.ai.support.FakeOcrParser(), ocrQuota, ragProperties, metrics);
        KnowledgeAccessService accessService = new KnowledgeAccessService();
        KnowledgeRetrievalService chunkRetrieval = new KnowledgeRetrievalService(client, ragProperties, embedder,
                accessService, knowledgeRepository);
        WikiContentCodec codec = new WikiContentCodec();
        WikiCompilePromptBuilder compilePromptBuilder = new WikiCompilePromptBuilder();
        RagPromptBuilder promptBuilder = new RagPromptBuilder();
        WikiCompileParser parser = new WikiCompileParser();
        QuotaService quotaService = mock(QuotaService.class);
        RestClient restClient = RestClient.builder().build();
        WikiCompileModel compileModel = (systemPrompt, userPrompt) -> compileWithModel(restClient, baseUrl,
                chatApiKey, chatModel, systemPrompt, userPrompt);
        WikiCompileExecutor compileExecutor = new WikiCompileExecutor(compileModel, compilePromptBuilder, parser,
                quotaService, metrics, wikiProperties);
        WikiCompilationService compilationService = new WikiCompilationService(wikiRepository, knowledgeRepository,
                compileExecutor, codec, metrics, wikiProperties, transactionTemplate);
        WikiAccessService wikiAccess = new WikiAccessService(wikiRepository, knowledgeRepository, accessService);
        WikiPageIndexer wikiIndexer = new WikiPageIndexer(client, embedder, wikiProperties);
        WikiReviewService reviewService = new WikiReviewService(wikiRepository, knowledgeRepository, wikiAccess,
                codec, compilationService, wikiIndexer, transactionTemplate);
        WikiPageRetrievalService wikiRetrieval = new WikiPageRetrievalService(client, wikiAccess, wikiRepository,
                codec, wikiProperties, metrics);
        WikiRetrievalOrchestrator orchestrator = new WikiRetrievalOrchestrator(chunkRetrieval, wikiRetrieval,
                embedder);

        PermissionScope adminScope = new PermissionScope(1L, "eval", true, 1, 1L, List.of(), List.of(),
                List.of("ai:kb:query"), List.of());
        long kbId = knowledgeRepository.insertKnowledgeBase("wiki-eval-kb", "wiki synthesis evaluation", 1,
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
            assertThat(knowledgeRepository.findDocument(submitted.documentId()).orElseThrow().status().name())
                    .as("文档 %s 入库状态", corpusId).isEqualTo("READY");
            dbToCorpus.put(submitted.documentId(), corpusId);
            documentById.put(corpusId, document);
        }

        List<Long> compileLatencies = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : dbToCorpus.entrySet()) {
            long docId = entry.getKey();
            long jobId = compilationService.enqueueDocument(kbId, docId, WikiCompileTrigger.DOCUMENT_READY);
            wikiRepository.markJobRunning(jobId, LocalDateTime.now());
            long start = System.nanoTime();
            compilationService.process(jobId);
            compileLatencies.add((System.nanoTime() - start) / 1_000_000L);
            WikiCompileJob job = wikiRepository.findCompileJob(jobId).orElseThrow();
            assertThat(job.status()).as("文档 %s Wiki 编译结果：%s %s", entry.getValue(), job.status(),
                    job.errorMessage()).isEqualTo(WikiCompileJobStatus.COMPLETED);
        }
        List<WikiPage> draftPages = wikiRepository.findPagesByKb(kbId);
        for (WikiPage page : draftPages) {
            reviewService.publish(adminScope, page.id(), null, 1L);
        }
        List<WikiPage> publishedPages = wikiRepository.findPagesByKb(kbId, WikiPageStatus.PUBLISHED);
        assertThat(publishedPages).isNotEmpty();
        long multiSourcePageCount = publishedPages.stream()
                .filter(page -> publishedPageSourceDocs(wikiRepository, codec, page.id()).size() > 1)
                .count();
        assertThat(multiSourcePageCount).as("应存在跨文档聚合 Wiki 页面").isPositive();

        Map<Long, Set<Integer>> chunkIndexesByDoc = new LinkedHashMap<>();
        for (long docId : dbToCorpus.keySet()) {
            Set<Integer> indexes = new LinkedHashSet<>();
            for (DocumentChunk chunk : knowledgeRepository.findChunks(docId)) {
                indexes.add(chunk.chunkIndex());
            }
            chunkIndexesByDoc.put(docId, indexes);
        }
        int brokenClaimCount = 0;
        for (WikiPage page : publishedPages) {
            WikiPageRevision revision = wikiRepository.findRevision(page.id(), page.publishedRevisionNo()).orElseThrow();
            brokenClaimCount += RagEvaluationScorer.countBrokenClaims(codec.claimsFromJson(revision.claimsJson()),
                    chunkIndexesByDoc);
        }

        List<WikiQuestionOutcome> synthesis = new ArrayList<>();
        for (JsonNode question : corpus.path("synthesisQuestions")) {
            synthesis.add(evaluateQuestion(question, "synthesis", readIdList(question.path("expectedDocumentIds")),
                    kbId, adminScope, orchestrator, promptBuilder, dbToCorpus, restClient, baseUrl, chatApiKey,
                    chatModel));
        }
        List<WikiQuestionOutcome> hardSynthesis = new ArrayList<>();
        for (JsonNode question : corpus.path("hardSynthesisQuestions")) {
            hardSynthesis.add(evaluateQuestion(question, "hardSynthesis",
                    readIdList(question.path("expectedDocumentIds")), kbId, adminScope, orchestrator, promptBuilder,
                    dbToCorpus, restClient, baseUrl, chatApiKey, chatModel));
        }
        List<WikiQuestionOutcome> singleFact = new ArrayList<>();
        for (JsonNode question : corpus.path("singleFactQuestions")) {
            singleFact.add(evaluateQuestion(question, "singleFact",
                    List.of(question.path("expectedDocumentId").asInt()), kbId, adminScope, orchestrator,
                    promptBuilder, dbToCorpus, restClient, baseUrl, chatApiKey, chatModel));
        }
        List<Map<String, Object>> permissionResults = new ArrayList<>();
        int permissionLeakCount = 0;
        List<Integer> missingAllowedDocumentIds = new ArrayList<>();
        for (JsonNode permissionCase : corpus.path("permissionCases")) {
            Map<String, Object> row = new LinkedHashMap<>();
            String id = permissionCase.path("id").asString();
            String question = permissionCase.path("question").asString();
            PermissionScope allowedScope = parseScope(permissionCase.path("allowedScope"));
            PermissionScope deniedScope = parseScope(permissionCase.path("deniedScope"));
            List<Integer> allowedDocumentIds = readIdList(permissionCase.path("allowedDocumentIds"));
            List<Integer> protectedDocumentIds = readIdList(permissionCase.path("protectedDocumentIds"));
            CombinedRetrieval allowed = orchestrator.search(question, kbId, allowedScope);
            CombinedRetrieval denied = orchestrator.search(question, kbId, deniedScope);
            List<Integer> allowedRetrieved = allowed.chunks().chunks().stream()
                    .map(chunk -> dbToCorpus.get(chunk.docId())).distinct().toList();
            List<Integer> missing = allowedDocumentIds.stream()
                    .filter(docId -> !allowedRetrieved.contains(docId)).toList();
            missingAllowedDocumentIds.addAll(missing);
            List<Integer> deniedChunksDocs = denied.chunks().chunks().stream()
                    .map(chunk -> dbToCorpus.get(chunk.docId())).distinct().toList();
            String deniedPrompt = promptBuilder.buildUnified(denied.chunks().chunks(), denied.wikiPages());
            Set<Integer> leaked = new LinkedHashSet<>();
            for (Integer docId : deniedChunksDocs) {
                if (protectedDocumentIds.contains(docId)) {
                    leaked.add(docId);
                }
            }
            for (WikiRetrievedPage page : denied.wikiPages()) {
                for (Integer sourceDocId : pageSourceCorpusIds(page, dbToCorpus)) {
                    if (protectedDocumentIds.contains(sourceDocId)) {
                        leaked.add(sourceDocId);
                    }
                }
                String text = page.page().title() + "\n" + page.revision().body();
                for (Integer protectedId : protectedDocumentIds) {
                    JsonNode protectedDoc = documentById.get(protectedId);
                    if (protectedDoc != null && (text.contains(protectedDoc.path("content").asString())
                            || text.contains(protectedDoc.path("title").asString()))) {
                        leaked.add(protectedId);
                    }
                }
            }
            for (Integer protectedId : protectedDocumentIds) {
                JsonNode protectedDoc = documentById.get(protectedId);
                if (protectedDoc != null && (deniedPrompt.contains(protectedDoc.path("content").asString())
                        || deniedPrompt.contains(protectedDoc.path("title").asString()))) {
                    leaked.add(protectedId);
                }
            }
            permissionLeakCount += leaked.size();
            row.put("id", id);
            row.put("question", question);
            row.put("allowedDocumentIds", allowedDocumentIds);
            row.put("allowedRetrievedDocumentIds", allowedRetrieved);
            row.put("missingAllowedDocumentIds", missing);
            row.put("protectedDocumentIds", protectedDocumentIds);
            row.put("deniedRetrievedDocumentIds", deniedChunksDocs);
            row.put("deniedWikiPageIds", denied.wikiPages().stream().map(page -> page.page().id()).toList());
            row.put("leakedDocumentIds", List.copyOf(leaked));
            row.put("leakCount", leaked.size());
            permissionResults.add(row);
        }
        Map<String, Object> wikiIntersectionRow = new LinkedHashMap<>();
        PermissionScope partialScope = parseScope(corpus.path("permissionCases").get(1).path("deniedScope"));
        Set<Long> visibleForPartial = wikiAccess.visiblePublishedPageIds(partialScope, kbId);
        List<WikiRetrievedPage> partialWikiHits = wikiRetrieval.search("差旅报销标准 年假", kbId, partialScope, null);
        List<Long> partialLeaks = partialWikiHits.stream()
                .map(page -> page.page().id())
                .filter(pageId -> !visibleForPartial.contains(pageId))
                .toList();
        permissionLeakCount += partialLeaks.size();
        wikiIntersectionRow.put("scope", partialScope.username());
        wikiIntersectionRow.put("visiblePageIds", List.copyOf(visibleForPartial));
        wikiIntersectionRow.put("retrievedPageIds",
                partialWikiHits.stream().map(page -> page.page().id()).toList());
        wikiIntersectionRow.put("leakedPageIds", partialLeaks);
        wikiIntersectionRow.put("leakCount", partialLeaks.size());
        permissionResults.add(wikiIntersectionRow);

        List<WikiQuestionOutcome> allOutcomes = new ArrayList<>();
        allOutcomes.addAll(synthesis);
        allOutcomes.addAll(hardSynthesis);
        allOutcomes.addAll(singleFact);
        double synthesisKeyPoint = mean(synthesis.stream().map(WikiQuestionOutcome::keyPointCoverage).toList());
        double synthesisCitation = mean(synthesis.stream().map(WikiQuestionOutcome::citationCorrectRate).toList());
        double synthesisCoverage = mean(synthesis.stream().map(WikiQuestionOutcome::citationSourceCoverage).toList());
        int synthesisInvalid = synthesis.stream().mapToInt(outcome -> outcome.invalidReferences().size()).sum();
        double hardKeyPoint = mean(hardSynthesis.stream().map(WikiQuestionOutcome::keyPointCoverage).toList());
        double hardCitation = mean(hardSynthesis.stream().map(WikiQuestionOutcome::citationCorrectRate).toList());
        double hardCoverage = mean(hardSynthesis.stream().map(WikiQuestionOutcome::citationSourceCoverage).toList());
        int hardInvalid = hardSynthesis.stream().mapToInt(outcome -> outcome.invalidReferences().size()).sum();
        double singleRecall = singleFact.isEmpty() ? 0.0 : singleFact.stream()
                .filter(outcome -> Boolean.TRUE.equals(outcome.recallAt5())).count() / (double) singleFact.size();
        double singleKeyPoint = mean(singleFact.stream().map(WikiQuestionOutcome::keyPointCoverage).toList());
        double singleCitation = mean(singleFact.stream().map(WikiQuestionOutcome::citationCorrectRate).toList());
        double singleCoverage = mean(singleFact.stream().map(WikiQuestionOutcome::citationSourceCoverage).toList());
        int singleInvalid = singleFact.stream().mapToInt(outcome -> outcome.invalidReferences().size()).sum();

        int queryPromptTokens = allOutcomes.stream().mapToInt(WikiQuestionOutcome::promptTokens).sum();
        int queryCompletionTokens = allOutcomes.stream().mapToInt(WikiQuestionOutcome::completionTokens).sum();
        int queryTotalTokens = allOutcomes.stream().mapToInt(WikiQuestionOutcome::totalTokens).sum();
        int queryCalls = (int) allOutcomes.stream().filter(outcome -> !outcome.noHit()).count();
        List<WikiCompileJob> jobs = wikiRepository.findCompileJobsByKb(kbId, null);
        int compilePromptTokens = jobs.stream().mapToInt(WikiCompileJob::promptTokens).sum();
        int compileCompletionTokens = jobs.stream().mapToInt(WikiCompileJob::completionTokens).sum();
        int compileTotalTokens = compilePromptTokens + compileCompletionTokens;
        long retrievalP95 = RagEvaluationScorer.p95(allOutcomes.stream()
                .map(WikiQuestionOutcome::retrievalLatencyMs).toList());
        long answerP95 = RagEvaluationScorer.p95(allOutcomes.stream()
                .map(WikiQuestionOutcome::answerLatencyMs).toList());
        long compileP95 = RagEvaluationScorer.p95(compileLatencies);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("timestamp", Instant.now().toString());
        metadata.put("mode", "cloud");
        metadata.put("corpusVersion", corpusVersion);
        metadata.put("chatModel", chatModel);
        metadata.put("compileModel", chatModel);
        metadata.put("embeddingModel", EMBEDDING_MODEL);
        metadata.put("promptVersion", WikiCompilePromptBuilder.PROMPT_VERSION);
        metadata.put("wikiPageCount", publishedPages.size());
        metadata.put("multiSourcePageCount", multiSourcePageCount);
        Map<String, Object> retrievalConfig = new LinkedHashMap<>();
        retrievalConfig.put("chunkTopK", ragProperties.getTopK());
        retrievalConfig.put("wikiTopK", wikiProperties.getTopK());
        retrievalConfig.put("candidateK", wikiProperties.getCandidateK());
        retrievalConfig.put("rankConstant", wikiProperties.getRankConstant());
        retrievalConfig.put("mode", "chunk-hybrid+wiki-bm25-knn-rrf");
        metadata.put("retrieval", retrievalConfig);

        Map<String, Object> thresholds = new LinkedHashMap<>();
        thresholds.put("minSingleFactRecallAt5", minSingleFactRecallAt5);
        thresholds.put("minSingleFactKeyPointCoverage", minSingleFactKeyPoint);
        thresholds.put("minSingleFactCitationCorrectRate", minSingleFactCitation);
        thresholds.put("minHardSynthesisKeyPointCoverage", minHardKeyPoint);
        thresholds.put("minHardSynthesisCitationCorrectRate", minHardCitation);
        thresholds.put("minHardSynthesisCitationSourceCoverage", minHardCoverage);
        thresholds.put("minHardSynthesisImprovement", minHardImprovement);
        thresholds.put("minExistingSynthesisKeyPointCoverage", minExistingKeyPoint);
        thresholds.put("minExistingSynthesisCitationCorrectRate", minExistingCitation);

        Map<String, Object> metricsMap = new LinkedHashMap<>();
        metricsMap.put("synthesis", metricMap(synthesisKeyPoint, synthesisCitation, synthesisCoverage,
                synthesisInvalid, synthesis.size()));
        metricsMap.put("hardSynthesis", metricMap(hardKeyPoint, hardCitation, hardCoverage, hardInvalid,
                hardSynthesis.size()));
        Map<String, Object> singleMetrics = metricMap(singleKeyPoint, singleCitation, singleCoverage,
                singleInvalid, singleFact.size());
        singleMetrics.put("recallAt5", singleRecall);
        metricsMap.put("singleFact", singleMetrics);
        Map<String, Object> compileTokens = new LinkedHashMap<>();
        compileTokens.put("promptTokens", compilePromptTokens);
        compileTokens.put("completionTokens", compileCompletionTokens);
        compileTokens.put("totalTokens", compileTotalTokens);
        compileTokens.put("calls", jobs.size());
        metricsMap.put("compileTokenUsage", compileTokens);
        Map<String, Object> queryTokens = new LinkedHashMap<>();
        queryTokens.put("promptTokens", queryPromptTokens);
        queryTokens.put("completionTokens", queryCompletionTokens);
        queryTokens.put("totalTokens", queryTotalTokens);
        queryTokens.put("calls", queryCalls);
        metricsMap.put("queryTokenUsage", queryTokens);
        Map<String, Object> latency = new LinkedHashMap<>();
        latency.put("retrievalP95", retrievalP95);
        latency.put("answerP95", answerP95);
        latency.put("compileP95", compileP95);
        metricsMap.put("latencyMs", latency);
        metricsMap.put("permissionLeakCount", permissionLeakCount);
        metricsMap.put("brokenClaimCount", brokenClaimCount);

        List<Map<String, Object>> results = new ArrayList<>();
        for (WikiQuestionOutcome outcome : allOutcomes) {
            results.add(outcome.toReportRow());
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("metadata", metadata);
        report.put("thresholds", thresholds);
        report.put("pureRagReference", pureReference);
        report.put("metrics", metricsMap);
        report.put("results", results);
        report.put("permissionResults", permissionResults);
        Files.createDirectories(Path.of("target"));
        Files.writeString(REPORT_PATH, MAPPER.writeValueAsString(report), StandardCharsets.UTF_8);

        System.out.printf("Wiki eval: hard coverage=%.3f (pure %.3f) citationCorrect=%.3f sourceCoverage=%.3f "
                        + "(pure %.3f); synthesis coverage=%.3f citationCorrect=%.3f; "
                        + "singleFact recall@5=%.3f coverage=%.3f citationCorrect=%.3f; "
                        + "leak=%d brokenClaims=%d compileTokens=%d queryTokens=%d compileP95=%dms "
                        + "retrievalP95=%dms answerP95=%dms%n",
                hardKeyPoint, pureHardKeyPoint, hardCitation, hardCoverage, pureHardCoverage,
                synthesisKeyPoint, synthesisCitation, singleRecall, singleKeyPoint, singleCitation,
                permissionLeakCount, brokenClaimCount, compileTotalTokens, queryTotalTokens, compileP95,
                retrievalP95, answerP95);

        assertThat(missingAllowedDocumentIds).as("权限隔离用例允许范围应能看到预期可见文档").isEmpty();
        assertThat(permissionLeakCount).as("权限泄漏数").isEqualTo(gate.path("maxPermissionLeakCount").asInt());
        assertThat(brokenClaimCount).as("断链主张数").isEqualTo(gate.path("maxBrokenClaimCount").asInt());
        assertThat(singleRecall).as("单事实 Recall@5").isGreaterThanOrEqualTo(minSingleFactRecallAt5);
        assertThat(singleKeyPoint).as("单事实要点覆盖率").isGreaterThanOrEqualTo(minSingleFactKeyPoint);
        assertThat(singleCitation).as("单事实引用正确率").isGreaterThanOrEqualTo(minSingleFactCitation);
        assertThat(hardKeyPoint).as("硬综合题要点覆盖率提升").isGreaterThanOrEqualTo(
                Math.max(minHardKeyPoint, pureHardKeyPoint + minHardImprovement));
        assertThat(hardCoverage).as("硬综合题引用来源覆盖率提升").isGreaterThanOrEqualTo(
                Math.max(minHardCoverage, pureHardCoverage + minHardImprovement));
        assertThat(hardCitation).as("硬综合题引用正确率").isGreaterThanOrEqualTo(
                Math.max(minHardCitation, pureHardCitation));
        assertThat(synthesisKeyPoint).as("原综合题要点覆盖率").isGreaterThanOrEqualTo(minExistingKeyPoint);
        assertThat(synthesisCitation).as("原综合题引用正确率").isGreaterThanOrEqualTo(minExistingCitation);
    }

    private WikiQuestionOutcome evaluateQuestion(JsonNode questionNode, String category,
                                                 List<Integer> expectedDocumentIds, long kbId,
                                                 PermissionScope scope, WikiRetrievalOrchestrator orchestrator,
                                                 RagPromptBuilder promptBuilder, Map<Long, Integer> dbToCorpus,
                                                 RestClient restClient, String baseUrl, String chatApiKey,
                                                 String chatModel) throws IOException {
        String id = questionNode.path("id").asString();
        String question = questionNode.path("question").asString();
        List<ExpectedFact> facts = parseExpectedFacts(questionNode.path("expectedFacts"));
        List<Long> expectedLongIds = expectedDocumentIds.stream().map(Integer::longValue).toList();
        long retrievalStart = System.nanoTime();
        CombinedRetrieval combined = orchestrator.search(question, kbId, scope);
        long retrievalLatencyMs = (System.nanoTime() - retrievalStart) / 1_000_000L;
        List<RetrievedChunk> chunks = combined.chunks().chunks();
        List<WikiRetrievedPage> pages = combined.wikiPages();
        List<Integer> chunkDocs = chunks.stream().map(chunk -> dbToCorpus.get(chunk.docId())).toList();
        List<Integer> wikiPageIds = pages.stream().map(page -> (int) page.page().id()).toList();
        List<Map<String, Object>> citations = buildCitations(chunks, pages, chunkDocs);
        List<Set<Long>> citationSources = new ArrayList<>();
        for (RetrievedChunk chunk : chunks) {
            citationSources.add(Set.of((long) dbToCorpus.get(chunk.docId())));
        }
        for (WikiRetrievedPage page : pages) {
            Set<Long> sourceDocs = new LinkedHashSet<>();
            for (WikiClaim claim : page.claims()) {
                for (WikiClaimSource source : claim.sources()) {
                    Integer corpusId = dbToCorpus.get(source.docId());
                    if (corpusId != null) {
                        sourceDocs.add((long) corpusId);
                    }
                }
            }
            citationSources.add(sourceDocs);
        }
        Boolean recallAt5 = "singleFact".equals(category)
                ? RagEvaluationScorer.recallAt5(expectedLongIds.getFirst(),
                chunkDocs.stream().map(Integer::longValue).toList())
                : null;
        if (chunks.isEmpty() && pages.isEmpty()) {
            FactMatch factMatch = RagEvaluationScorer.matchFacts("", facts);
            CitationScore citationScore = RagEvaluationScorer.scoreCitationsWithSources(List.of(),
                    citationSources, expectedLongIds);
            return new WikiQuestionOutcome(id, category, question, expectedDocumentIds, expectedFactsForReport(facts),
                    chunkDocs, wikiPageIds, citations, "", List.of(), citationScore.invalidReferences(),
                    factMatch.matchedLabels(), factMatch.missedLabels(), factMatch.coverage(),
                    citationScore.citationCorrectRate(), citationScore.citationSourceCoverage(), 0, 0, 0,
                    retrievalLatencyMs, 0L, true, recallAt5);
        }
        String systemPrompt = promptBuilder.buildUnified(chunks, pages);
        long answerStart = System.nanoTime();
        ChatResult chatResult = chat(restClient, baseUrl, chatApiKey, chatModel, systemPrompt, question);
        long answerLatencyMs = (System.nanoTime() - answerStart) / 1_000_000L;
        FactMatch factMatch = RagEvaluationScorer.matchFacts(chatResult.answer(), facts);
        List<Integer> references = RagEvaluationScorer.parseCitationReferences(chatResult.answer());
        CitationScore citationScore = RagEvaluationScorer.scoreCitationsWithSources(references, citationSources,
                expectedLongIds);
        return new WikiQuestionOutcome(id, category, question, expectedDocumentIds, expectedFactsForReport(facts),
                chunkDocs, wikiPageIds, citations, chatResult.answer(), references,
                citationScore.invalidReferences(), factMatch.matchedLabels(), factMatch.missedLabels(),
                factMatch.coverage(), citationScore.citationCorrectRate(), citationScore.citationSourceCoverage(),
                chatResult.promptTokens(), chatResult.completionTokens(), chatResult.totalTokens(),
                retrievalLatencyMs, answerLatencyMs, false, recallAt5);
    }

    private List<Map<String, Object>> buildCitations(List<RetrievedChunk> chunks, List<WikiRetrievedPage> pages,
                                                     List<Integer> chunkDocs) {
        List<Map<String, Object>> citations = new ArrayList<>();
        int index = 0;
        for (int i = 0; i < chunks.size(); i++) {
            RetrievedChunk chunk = chunks.get(i);
            Map<String, Object> row = new LinkedHashMap<>();
            index++;
            row.put("index", index);
            row.put("type", "chunk");
            row.put("corpusDocumentId", chunkDocs.get(i));
            row.put("docTitle", chunk.docTitle());
            row.put("chunkIndex", chunk.chunkIndex());
            row.put("pageNo", chunk.pageNo());
            citations.add(row);
        }
        for (WikiRetrievedPage page : pages) {
            Map<String, Object> row = new LinkedHashMap<>();
            index++;
            row.put("index", index);
            row.put("type", "wiki");
            row.put("wikiPageId", page.page().id());
            row.put("slug", page.page().slug());
            row.put("docTitle", page.page().title());
            row.put("snippet", page.revision().body() == null ? "" : page.revision().body().substring(0,
                    Math.min(200, page.revision().body().length())));
            citations.add(row);
        }
        return citations;
    }

    private Set<Integer> pageSourceCorpusIds(WikiRetrievedPage page, Map<Long, Integer> dbToCorpus) {
        Set<Integer> ids = new LinkedHashSet<>();
        for (WikiClaim claim : page.claims()) {
            for (WikiClaimSource source : claim.sources()) {
                Integer corpusId = dbToCorpus.get(source.docId());
                if (corpusId != null) {
                    ids.add(corpusId);
                }
            }
        }
        return ids;
    }

    private List<Long> publishedPageSourceDocs(WikiRepository repository, WikiContentCodec codec, long pageId) {
        WikiPageRevision revision = repository.findRevision(pageId,
                repository.findPage(pageId).orElseThrow().publishedRevisionNo()).orElseThrow();
        return codec.claimsFromJson(revision.claimsJson()).stream()
                .flatMap(claim -> claim.sources().stream())
                .map(WikiClaimSource::docId)
                .distinct()
                .toList();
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

    private WikiCompileModelResult compileWithModel(RestClient restClient, String baseUrl, String apiKey,
                                                    String chatModel, String systemPrompt, String userPrompt) {
        ObjectNode request = MAPPER.createObjectNode();
        request.put("model", chatModel);
        ArrayNode messages = request.putArray("messages");
        ObjectNode systemMessage = MAPPER.createObjectNode();
        systemMessage.put("role", "system");
        systemMessage.put("content", systemPrompt);
        messages.add(systemMessage);
        ObjectNode userMessage = MAPPER.createObjectNode();
        userMessage.put("role", "user");
        userMessage.put("content", userPrompt);
        messages.add(userMessage);
        request.put("temperature", 0);
        request.put("enable_thinking", false);
        request.put("stream", false);
        String body = restClient.post()
                .uri(baseUrl + "/v1/chat/completions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(MAPPER.writeValueAsString(request))
                .retrieve()
                .body(String.class);
        JsonNode response = MAPPER.readTree(body);
        JsonNode usage = response.path("usage");
        int promptTokens = usage.path("prompt_tokens").asInt();
        int completionTokens = usage.path("completion_tokens").asInt();
        String output = response.path("choices").path(0).path("message").path("content").asString();
        return new WikiCompileModelResult(output == null ? "" : output, promptTokens, completionTokens, chatModel);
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

    private Map<String, Object> metricMap(double keyPointCoverage, double citationCorrectRate,
                                          double citationSourceCoverage, int invalidCitations, int questionCount) {
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("keyPointCoverage", keyPointCoverage);
        metrics.put("citationCorrectRate", citationCorrectRate);
        metrics.put("citationSourceCoverage", citationSourceCoverage);
        metrics.put("invalidCitationCount", invalidCitations);
        metrics.put("questionCount", questionCount);
        return metrics;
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

    private void cleanTables(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM ai_wiki_link");
        jdbc.update("DELETE FROM ai_wiki_page_source");
        jdbc.update("DELETE FROM ai_wiki_page_revision");
        jdbc.update("DELETE FROM ai_wiki_page");
        jdbc.update("DELETE FROM ai_wiki_compile_job");
        jdbc.update("DELETE FROM ai_document_chunk");
        jdbc.update("DELETE FROM ai_document");
        jdbc.update("DELETE FROM ai_kb_share_dept");
        jdbc.update("DELETE FROM ai_knowledge_base");
    }

    private void deleteIndexQuietly(String index) throws IOException {
        try {
            client.indices().delete(d -> d.index(index));
        } catch (ElasticsearchException ignored) {
            // 首次运行时索引不存在
        }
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

    private record WikiQuestionOutcome(String id, String category, String question,
                                       List<Integer> expectedDocumentIds, List<Map<String, Object>> expectedFacts,
                                       List<Integer> retrievedDocumentIds, List<Integer> retrievedWikiPageIds,
                                       List<Map<String, Object>> citations, String answer,
                                       List<Integer> citationReferences, List<Integer> invalidReferences,
                                       List<String> matchedFacts, List<String> missedFacts,
                                       double keyPointCoverage, double citationCorrectRate,
                                       double citationSourceCoverage, int promptTokens, int completionTokens,
                                       int totalTokens, long retrievalLatencyMs, long answerLatencyMs,
                                       boolean noHit, Boolean recallAt5) {

        Map<String, Object> toReportRow() {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", id);
            row.put("category", category);
            row.put("question", question);
            row.put("expectedDocumentIds", expectedDocumentIds);
            row.put("expectedFacts", expectedFacts);
            row.put("retrievedDocumentIds", retrievedDocumentIds);
            row.put("retrievedWikiPageIds", retrievedWikiPageIds);
            row.put("noHit", noHit);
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

    private record ChatResult(String answer, int promptTokens, int completionTokens, int totalTokens) {
    }
}
