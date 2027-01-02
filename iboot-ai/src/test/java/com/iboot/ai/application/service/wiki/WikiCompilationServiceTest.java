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
import com.iboot.ai.domain.knowledge.KnowledgeDocument;
import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiCompileJob;
import com.iboot.ai.domain.wiki.WikiCompileJobStatus;
import com.iboot.ai.domain.wiki.WikiCompileTrigger;
import com.iboot.ai.domain.wiki.WikiLinkRecord;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageRevision;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.infrastructure.config.WikiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.KnowledgeRepository;
import com.iboot.ai.infrastructure.persistence.WikiRepository;
import com.iboot.dbinit.SchemaMigrator;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/**
 * {@link WikiCompilationService} 与 {@link WikiCompileWorker} 的集成测试。
 *
 * <p>使用 Testcontainers MySQL 与确定性假模型，覆盖首次编译、失败不覆盖已发布版本、
 * 按文档增量合并、链接解析、文档删除与配额拒绝重试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class WikiCompilationServiceTest {

    private static final int MYSQL_PORT = 3306;

    @Container
    static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:8.0.45")
            .withExposedPorts(MYSQL_PORT)
            .withEnv("MYSQL_ROOT_PASSWORD", "root")
            .withEnv("MYSQL_DATABASE", "iboot_ai_wiki_compile")
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    private WikiRepository wikiRepository;

    private KnowledgeRepository knowledgeRepository;

    private WikiContentCodec codec;

    private WikiCompileParser parser;

    private QuotaService quotaService;

    private WikiProperties properties;

    private TransactionTemplate transactionTemplate;

    private JdbcTemplate jdbc;

    private final Map<String, String> outputs = new ConcurrentHashMap<>();

    private final AtomicInteger modelCalls = new AtomicInteger();

    private WikiCompileModel model;

    private WikiCompilationService service;

    private WikiCompileWorker worker;

    private long kbId;

    /**
     * 初始化数据源、迁移与确定性假模型。
     */
    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        dataSource.setUrl("jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MYSQL_PORT)
                + "/iboot_ai_wiki_compile?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        dataSource.setUsername("root");
        dataSource.setPassword("root");
        migrateWithRetry(dataSource);
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM ai_wiki_link");
        jdbc.update("DELETE FROM ai_wiki_page_source");
        jdbc.update("DELETE FROM ai_wiki_page_revision");
        jdbc.update("DELETE FROM ai_wiki_page");
        jdbc.update("DELETE FROM ai_wiki_compile_job");
        jdbc.update("DELETE FROM ai_document_chunk");
        jdbc.update("DELETE FROM ai_document");
        jdbc.update("DELETE FROM ai_kb_share_dept");
        jdbc.update("DELETE FROM ai_knowledge_base");
        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(dataSource);
        wikiRepository = new WikiRepository(named, jdbc);
        knowledgeRepository = new KnowledgeRepository(named, jdbc);
        codec = new WikiContentCodec();
        parser = new WikiCompileParser();
        quotaService = mock(QuotaService.class);
        properties = new WikiProperties();
        transactionTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        outputs.clear();
        modelCalls.set(0);
        model = (system, user) -> {
            modelCalls.incrementAndGet();
            String title = user.lines().findFirst().orElse("").replace("文档标题：", "").trim();
            String output = outputs.getOrDefault(title, "{}");
            return new WikiCompileModelResult(output, 10, 5, "fake-model");
        };
        WikiCompileExecutor executor = new WikiCompileExecutor(model, new WikiCompilePromptBuilder(), parser,
                quotaService, new AiMetrics(new SimpleMeterRegistry(), "test-model"), properties);
        service = new WikiCompilationService(wikiRepository, knowledgeRepository, executor, codec,
                new AiMetrics(new SimpleMeterRegistry(), "test-model"), properties, transactionTemplate);
        worker = new WikiCompileWorker(wikiRepository, service, properties, transactionTemplate);
        kbId = knowledgeRepository.insertKnowledgeBase("wiki-kb", null, 1, 100L, 2L, "tester", List.of());
    }

    /**
     * 首次编译创建草稿；来源变化后非法输出不覆盖已发布版本；配额耗尽不调用模型。
     */
    @Test
    void compilesDraftAndProtectsPublishedRevisionOnFailure() {
        long docId = createDocument("doc-a.txt", 200L);
        outputs.put("doc-a.txt", pageOutput("travel", "差旅标准",
                "[{\"text\":\"研发部差旅住宿650元\",\"sources\":[0]}]", "[]"));

        long jobId = service.enqueueDocument(kbId, docId, WikiCompileTrigger.DOCUMENT_READY);
        worker.poll();

        WikiCompileJob job = wikiRepository.findCompileJob(jobId).orElseThrow();
        assertThat(job.status()).isEqualTo(WikiCompileJobStatus.COMPLETED);
        assertThat(job.promptTokens()).isEqualTo(10);
        assertThat(job.completionTokens()).isEqualTo(5);
        WikiPage page = wikiRepository.findActivePageBySlug(kbId, "travel").orElseThrow();
        assertThat(page.status()).isEqualTo(WikiPageStatus.DRAFT);
        WikiPageRevision rev1 = wikiRepository.findRevision(page.id(), 1).orElseThrow();
        assertThat(rev1.model()).isEqualTo("fake-model");
        assertThat(rev1.promptVersion()).isEqualTo("wiki-v1");
        assertThat(codec.claimsFromJson(rev1.claimsJson())).hasSize(1);
        List<Long> chunkIds = knowledgeRepository.findChunks(docId).stream().map(DocumentChunk::id).toList();
        assertThat(codec.claimsFromJson(rev1.claimsJson()).getFirst().sources().getFirst().chunkId())
                .isIn(chunkIds);
        assertThat(wikiRepository.findSourcesByPage(page.id())).hasSize(1);

        wikiRepository.markPublished(page.id(), 1, "差旅标准", 1L, LocalDateTime.now());
        service.onDocumentReindexRequested(docId);
        outputs.put("doc-a.txt", "not-json");
        long failedJob = service.enqueueDocument(kbId, docId, WikiCompileTrigger.MANUAL);
        worker.poll();

        WikiCompileJob failed = wikiRepository.findCompileJob(failedJob).orElseThrow();
        assertThat(failed.status()).isEqualTo(WikiCompileJobStatus.FAILED);
        assertThat(failed.errorCode()).isEqualTo("COMPILE_INVALID_OUTPUT");
        assertThat(failed.promptTokens()).isEqualTo(10);
        WikiPage stale = wikiRepository.findPage(page.id()).orElseThrow();
        assertThat(stale.status()).isEqualTo(WikiPageStatus.STALE);
        assertThat(stale.publishedRevisionNo()).isEqualTo(1);
        assertThat(wikiRepository.findRevisions(page.id())).hasSize(1);
        assertThat(wikiRepository.findLatestRevision(page.id()).orElseThrow().claimsJson())
                .isEqualTo(rev1.claimsJson());

        doThrow(new QuotaExceededException("user", "今日个人 AI 配额已用尽")).when(quotaService)
                .assertWithinQuota(200L);
        int callsBefore = modelCalls.get();
        long quotaJobId = service.enqueueDocument(kbId, docId, WikiCompileTrigger.MANUAL);
        worker.poll();
        assertThat(modelCalls.get()).isEqualTo(callsBefore);
        WikiCompileJob quotaFailed = wikiRepository.findCompileJob(quotaJobId).orElseThrow();
        assertThat(quotaFailed.status()).isEqualTo(WikiCompileJobStatus.FAILED);
        assertThat(quotaFailed.errorCode()).isEqualTo("QUOTA_EXCEEDED");
    }

    /**
     * 新增文档按 slug 增量合并，重建只替换当前文档主张并保留其他文档来源与其他页面不变。
     */
    @Test
    void mergesIncrementallyAndOnlyUpdatesAffectedPages() {
        long docA = createDocument("doc-a.txt", 200L);
        long docB = createDocument("doc-b.txt", 201L);
        outputs.put("doc-a.txt", """
                {"pages":[
                  {"slug":"travel","title":"差旅标准","summary":"摘要",
                   "claims":[{"text":"研发部住宿650元","sources":[0]}]},
                  {"slug":"other","title":"其他","summary":"其他摘要",
                   "claims":[{"text":"研发部其他规定","sources":[0]}]}
                ]}
                """);
        compile(docA);
        WikiPage travel = wikiRepository.findActivePageBySlug(kbId, "travel").orElseThrow();
        WikiPage other = wikiRepository.findActivePageBySlug(kbId, "other").orElseThrow();
        wikiRepository.markPublished(travel.id(), 1, "差旅标准", 1L, LocalDateTime.now());

        outputs.put("doc-b.txt", pageOutput("travel", "差旅标准",
                "[{\"text\":\"财务部住宿580元\",\"sources\":[0]}]", "[]"));
        int callsBefore = modelCalls.get();
        compile(docB);
        assertThat(modelCalls.get()).isEqualTo(callsBefore + 1);

        assertThat(wikiRepository.findActivePageBySlug(kbId, "other").orElseThrow().latestRevisionNo())
                .isEqualTo(1);
        assertThat(wikiRepository.findRevisions(other.id())).hasSize(1);
        WikiPage merged = wikiRepository.findPage(travel.id()).orElseThrow();
        assertThat(merged.status()).isEqualTo(WikiPageStatus.STALE);
        assertThat(merged.latestRevisionNo()).isEqualTo(2);
        assertThat(merged.publishedRevisionNo()).isEqualTo(1);
        List<WikiClaim> mergedClaims = codec.claimsFromJson(
                wikiRepository.findLatestRevision(travel.id()).orElseThrow().claimsJson());
        assertThat(mergedClaims).hasSize(2);
        assertThat(mergedClaims).extracting(WikiClaim::text)
                .containsExactlyInAnyOrder("研发部住宿650元", "财务部住宿580元");
        assertThat(wikiRepository.findSourcesByPage(travel.id())).hasSize(2);

        outputs.put("doc-a.txt", pageOutput("travel", "差旅标准",
                "[{\"text\":\"研发部住宿标准调整为700元\",\"sources\":[0]}]", "[]"));
        compile(docA);
        WikiPage updated = wikiRepository.findPage(travel.id()).orElseThrow();
        assertThat(updated.latestRevisionNo()).isEqualTo(3);
        List<WikiClaim> updatedClaims = codec.claimsFromJson(
                wikiRepository.findLatestRevision(travel.id()).orElseThrow().claimsJson());
        assertThat(updatedClaims).extracting(WikiClaim::text)
                .containsExactlyInAnyOrder("研发部住宿标准调整为700元", "财务部住宿580元");
        WikiPage removed = wikiRepository.findPage(other.id()).orElseThrow();
        assertThat(removed.status()).isEqualTo(WikiPageStatus.STALE);
        assertThat(removed.latestRevisionNo()).isEqualTo(2);
        assertThat(codec.claimsFromJson(wikiRepository.findLatestRevision(other.id()).orElseThrow().claimsJson()))
                .isEmpty();
    }

    /**
     * 删除文档移除其主张与来源，页面转为陈旧且不影响其他页面。
     */
    @Test
    void deletionRemovesClaimsAndRetiresAffectedPages() {
        long docA = createDocument("doc-a.txt", 200L);
        long docB = createDocument("doc-b.txt", 201L);
        outputs.put("doc-a.txt", pageOutput("travel", "差旅标准",
                "[{\"text\":\"研发部住宿650元\",\"sources\":[0]}]", "[]"));
        outputs.put("doc-b.txt", pageOutput("travel", "差旅标准",
                "[{\"text\":\"财务部住宿580元\",\"sources\":[0]}]", "[]"));
        compile(docA);
        compile(docB);
        WikiPage page = wikiRepository.findActivePageBySlug(kbId, "travel").orElseThrow();

        service.onDocumentDeleted(docB);
        WikiPage afterDeleteB = wikiRepository.findPage(page.id()).orElseThrow();
        assertThat(afterDeleteB.status()).isEqualTo(WikiPageStatus.STALE);
        List<WikiClaim> claimsAfterB = codec.claimsFromJson(
                wikiRepository.findLatestRevision(page.id()).orElseThrow().claimsJson());
        assertThat(claimsAfterB).extracting(WikiClaim::text).containsExactly("研发部住宿650元");
        assertThat(wikiRepository.findSourcesByPage(page.id()))
                .allMatch(source -> source.docId() == docA);

        service.onDocumentDeleted(docA);
        assertThat(wikiRepository.findPage(page.id()).orElseThrow().status()).isEqualTo(WikiPageStatus.STALE);
        assertThat(codec.claimsFromJson(wikiRepository.findLatestRevision(page.id()).orElseThrow().claimsJson()))
                .isEmpty();
        assertThat(wikiRepository.findSourcesByPage(page.id())).isEmpty();
    }

    /**
     * 同知识库内链接在目标页面出现后回填双向关系。
     */
    @Test
    void resolvesLinksAcrossDocumentsInSameKnowledgeBase() {
        long docA = createDocument("doc-a.txt", 200L);
        long docB = createDocument("doc-b.txt", 201L);
        outputs.put("doc-a.txt", pageOutput("travel", "差旅标准",
                "[{\"text\":\"研发部住宿650元\",\"sources\":[0]}]",
                "[{\"targetSlug\":\"annual-leave\",\"relation\":\"related\"}]"));
        compile(docA);
        WikiPage travel = wikiRepository.findActivePageBySlug(kbId, "travel").orElseThrow();
        assertThat(wikiRepository.findOutgoingLinks(travel.id()).getFirst().targetPageId()).isNull();

        outputs.put("doc-b.txt", pageOutput("annual-leave", "年假规则",
                "[{\"text\":\"研发部年假8天\",\"sources\":[0]}]", "[]"));
        compile(docB);
        WikiPage leave = wikiRepository.findActivePageBySlug(kbId, "annual-leave").orElseThrow();
        List<WikiLinkRecord> outgoing = wikiRepository.findOutgoingLinks(travel.id());
        assertThat(outgoing.getFirst().targetPageId()).isEqualTo(leave.id());
        assertThat(wikiRepository.findBacklinks(leave.id())).extracting(WikiLinkRecord::fromPageId)
                .containsExactly(travel.id());
    }

    private void compile(long docId) {
        long jobId = service.enqueueDocument(kbId, docId, WikiCompileTrigger.DOCUMENT_READY);
        wikiRepository.markJobRunning(jobId, LocalDateTime.now());
        service.process(jobId);
    }

    private long createDocument(String fileName, long ownerUserId) {
        long docId = knowledgeRepository.insertDocument(kbId, fileName, "txt", 12, "text/plain",
                "kb/" + fileName, "hash-" + fileName, ownerUserId, 3L);
        knowledgeRepository.markReady(docId, 1);
        knowledgeRepository.saveChunks(docId, List.of(
                new DocumentChunk(null, docId, 0, 1, "正文", "文档 " + fileName + " 的唯一事实内容。", 20)));
        return docId;
    }

    private String pageOutput(String slug, String title, String claimsJson, String linksJson) {
        return "{\"pages\":[{\"slug\":\"" + slug + "\",\"title\":\"" + title + "\",\"summary\":\"摘要\","
                + "\"claims\":" + claimsJson + ",\"links\":" + linksJson + "}]}";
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

}
