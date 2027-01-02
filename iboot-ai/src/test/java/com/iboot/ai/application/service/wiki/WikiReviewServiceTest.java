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

import com.iboot.ai.application.service.KnowledgeAccessService;
import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiClaimSource;
import com.iboot.ai.domain.wiki.WikiCompileTrigger;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageLink;
import com.iboot.ai.domain.wiki.WikiPageRevision;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.infrastructure.persistence.KnowledgeRepository;
import com.iboot.ai.infrastructure.persistence.WikiRepository;
import com.iboot.ai.infrastructure.search.IndexException;
import com.iboot.ai.infrastructure.search.WikiPageIndexer;
import com.iboot.ai.infrastructure.security.PermissionScope;
import com.iboot.ai.interfaces.dto.WikiCompileJobResponse;
import com.iboot.ai.interfaces.dto.WikiPageDetailResponse;
import com.iboot.ai.interfaces.dto.WikiPageSummaryResponse;
import com.iboot.dbinit.SchemaMigrator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link WikiReviewService} 的集成测试。
 *
 * <p>使用 Testcontainers MySQL 与 mock 索引器，覆盖权限过滤、页面详情来源与双向链接、
 * 发布/回滚、索引失败回滚与手动重编译权限。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class WikiReviewServiceTest {

    private static final int MYSQL_PORT = 3306;

    @Container
    static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:8.0.45")
            .withExposedPorts(MYSQL_PORT)
            .withEnv("MYSQL_ROOT_PASSWORD", "root")
            .withEnv("MYSQL_DATABASE", "iboot_ai_wiki_review")
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    private WikiRepository repository;

    private KnowledgeRepository knowledgeRepository;

    private WikiContentCodec codec;

    private WikiPageIndexer indexer;

    private WikiCompilationService compilationService;

    private WikiReviewService service;

    private long kbId;

    private long docDept2;

    private long docDept3;

    /**
     * 初始化数据源、仓储与 mock 索引/编译依赖。
     */
    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        dataSource.setUrl("jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MYSQL_PORT)
                + "/iboot_ai_wiki_review?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        dataSource.setUsername("root");
        dataSource.setPassword("root");
        migrateWithRetry(dataSource);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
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
        repository = new WikiRepository(named, jdbc);
        knowledgeRepository = new KnowledgeRepository(named, jdbc);
        codec = new WikiContentCodec();
        indexer = mock(WikiPageIndexer.class);
        compilationService = mock(WikiCompilationService.class);
        WikiAccessService accessService = new WikiAccessService(repository, knowledgeRepository,
                new KnowledgeAccessService());
        TransactionTemplate transactionTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        service = new WikiReviewService(repository, knowledgeRepository, accessService, codec,
                compilationService, indexer, transactionTemplate);
        kbId = knowledgeRepository.insertKnowledgeBase("wiki-kb", null, 1, 100L, 2L, "tester", List.of());
        docDept2 = createDocument("研发部差旅标准.txt", 200L, 2L);
        docDept3 = createDocument("财务部差旅标准.txt", 201L, 3L);
    }

    /**
     * 页面列表与详情按来源权限交集过滤并返回主张来源与双向链接。
     */
    @Test
    void listsDetailsAndFiltersPagesBySourcePermissionIntersection() {
        long pageA = createPage("travel", "差旅标准", List.of(docDept2), "研发部住宿650元");
        long pageB = createPage("finance", "财务规则", List.of(docDept3), "财务部住宿580元");
        repository.replaceOutgoingLinks(pageA, kbId, List.of(new WikiPageLink("finance", "related")));
        repository.resolveIncomingLinks(kbId, "finance", pageB);

        PermissionScope dept2 = scope(202L, "dept2", false, 3, 2L, List.of());
        List<WikiPageSummaryResponse> visible = service.listPages(dept2, kbId, null);
        assertThat(visible).extracting(WikiPageSummaryResponse::slug).containsExactly("travel");
        WikiPageDetailResponse detail = service.getPage(dept2, pageA);
        assertThat(detail.claims()).hasSize(1);
        assertThat(detail.claims().getFirst().sources().getFirst().docTitle()).isEqualTo("研发部差旅标准.txt");
        assertThat(detail.outgoingLinks()).hasSize(1);
        assertThat(detail.outgoingLinks().getFirst().targetTitle()).isEqualTo("财务规则");
        assertThatThrownBy(() -> service.getPage(dept2, pageB))
                .isInstanceOfSatisfying(WikiException.class, error -> {
                    assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(error.code()).isEqualTo("wiki_page_not_found");
                });

        PermissionScope superAdmin = scope(1L, "admin", true, 1, 1L, List.of());
        WikiPageDetailResponse financeDetail = service.getPage(superAdmin, pageB);
        assertThat(financeDetail.backlinks()).extracting("title").containsExactly("差旅标准");
        assertThat(service.listPages(superAdmin, null, WikiPageStatus.DRAFT)).hasSize(2);
    }

    /**
     * 发布、回滚追加不可变版本并更新发布指针；索引失败时保持原状态。
     */
    @Test
    void publishesRollsBackAndPreservesStateOnIndexFailure() {
        long pageId = createPage("travel", "差旅标准", List.of(docDept2), "研发部住宿650元");
        PermissionScope superAdmin = scope(1L, "admin", true, 1, 1L, List.of());
        service.publish(superAdmin, pageId, null, 9L);
        WikiPage published = repository.findPage(pageId).orElseThrow();
        assertThat(published.status()).isEqualTo(WikiPageStatus.PUBLISHED);
        assertThat(published.publishedRevisionNo()).isEqualTo(1);
        assertThat(published.publishedBy()).isEqualTo(9L);
        verify(indexer).indexPage(any(), any(), any());

        repository.insertRevision(pageId, 2, "差旅标准", "摘要2", "正文2",
                codec.claimsToJson(List.of(claim(docDept2, 0, "研发部住宿700元"))), "[]",
                "fake-model", "wiki-v1", 10, 5, null, null);
        repository.updateLatestRevision(pageId, 2, "差旅标准");
        service.publish(superAdmin, pageId, 2, 9L);
        assertThat(repository.findPage(pageId).orElseThrow().publishedRevisionNo()).isEqualTo(2);

        WikiPageSummaryResponse rolledBack = service.rollback(superAdmin, pageId, 1, 8L);
        assertThat(rolledBack.latestRevisionNo()).isEqualTo(3);
        assertThat(rolledBack.publishedRevisionNo()).isEqualTo(3);
        WikiPageRevision revision3 = repository.findRevision(pageId, 3).orElseThrow();
        assertThat(revision3.rollbackFromRevisionId()).isEqualTo(repository.findRevision(pageId, 1).orElseThrow().id());
        assertThat(revision3.claimsJson()).isEqualTo(repository.findRevision(pageId, 1).orElseThrow().claimsJson());

        long draftPage = createPage("draft", "草稿页", List.of(docDept2), "草稿主张");
        doThrow(new IndexException("WIKI_INDEX_FAILED", "索引失败", null))
                .when(indexer).indexPage(any(), any(), any());
        assertThatThrownBy(() -> service.publish(superAdmin, draftPage, null, 9L))
                .isInstanceOfSatisfying(WikiException.class, error -> {
                    assertThat(error.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(error.code()).isEqualTo("wiki_index_failed");
                });
        assertThat(repository.findPage(draftPage).orElseThrow().status()).isEqualTo(WikiPageStatus.DRAFT);
        assertThat(repository.findPage(draftPage).orElseThrow().publishedRevisionNo()).isNull();
    }

    /**
     * 手动重编译校验文档可见性并触发 MANUAL 任务。
     */
    @Test
    void recompileDocumentChecksVisibilityAndEnqueuesManualJob() {
        long jobId = repository.insertCompileJob(kbId, docDept2, WikiCompileTrigger.MANUAL.name());
        when(compilationService.enqueueDocument(anyLong(), anyLong(), any())).thenReturn(jobId);
        PermissionScope superAdmin = scope(1L, "admin", true, 1, 1L, List.of());

        WikiCompileJobResponse response = service.recompileDocument(superAdmin, docDept2, 7L);

        assertThat(response.id()).isEqualTo(jobId);
        assertThat(response.triggerType()).isEqualTo("MANUAL");
        verify(compilationService).enqueueDocument(kbId, docDept2, WikiCompileTrigger.MANUAL);

        PermissionScope dept2 = scope(202L, "dept2", false, 3, 2L, List.of());
        assertThatThrownBy(() -> service.recompileDocument(dept2, docDept3, 7L))
                .isInstanceOfSatisfying(WikiException.class, error -> {
                    assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(error.code()).isEqualTo("wiki_document_not_found");
                });
        assertThat(service.listCompileJobs(superAdmin, kbId, null)).hasSize(1);
    }

    private long createDocument(String fileName, long ownerUserId, long ownerDeptId) {
        long docId = knowledgeRepository.insertDocument(kbId, fileName, "txt", 12, "text/plain",
                "kb/" + fileName, "hash-" + fileName, ownerUserId, ownerDeptId);
        knowledgeRepository.markReady(docId, 1);
        return docId;
    }

    private long createPage(String slug, String title, List<Long> docIds, String claimText) {
        long pageId = repository.insertPage(kbId, slug, title, WikiPageStatus.DRAFT, 1);
        List<WikiClaim> claims = new java.util.ArrayList<>();
        for (int i = 0; i < docIds.size(); i++) {
            claims.add(claim(docIds.get(i), 0, claimText + (i == 0 ? "" : "-" + i)));
        }
        repository.insertRevision(pageId, 1, title, "摘要", codec.renderBody(claims, id -> "文档" + id),
                codec.claimsToJson(claims), "[]", "fake-model", "wiki-v1", 10, 5, null, null);
        for (Long docId : docIds) {
            repository.replacePageSourcesForDoc(pageId, docId, List.of(0));
        }
        return pageId;
    }

    private WikiClaim claim(long docId, int chunkIndex, String text) {
        return new WikiClaim("claim-" + docId + "-" + chunkIndex, text,
                List.of(new WikiClaimSource(docId, docId * 10 + chunkIndex, chunkIndex, 1, "正文")));
    }

    private PermissionScope scope(long userId, String username, boolean superAdmin, int dataScope, long deptId,
                                  List<Long> visibleDeptIds) {
        return new PermissionScope(userId, username, superAdmin, dataScope, deptId, visibleDeptIds,
                List.of(), List.of("ai:wiki:query", "ai:wiki:manage"), List.of());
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
