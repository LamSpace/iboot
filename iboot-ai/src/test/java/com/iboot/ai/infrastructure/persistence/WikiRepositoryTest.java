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

package com.iboot.ai.infrastructure.persistence;

import com.iboot.ai.domain.wiki.WikiCompileJob;
import com.iboot.ai.domain.wiki.WikiCompileJobStatus;
import com.iboot.ai.domain.wiki.WikiLinkRecord;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageLink;
import com.iboot.ai.domain.wiki.WikiPageRevision;
import com.iboot.ai.domain.wiki.WikiPageSourceRow;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.dbinit.SchemaMigrator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link WikiRepository} 的集成测试。
 *
 * <p>使用 Testcontainers MySQL 8.0.45 与真实 Flyway 迁移，验证页面/版本/来源/链接与编译任务
 * 的持久化行为。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class WikiRepositoryTest {

    private static final int MYSQL_PORT = 3306;

    @Container
    static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:8.0.45")
            .withExposedPorts(MYSQL_PORT)
            .withEnv("MYSQL_ROOT_PASSWORD", "root")
            .withEnv("MYSQL_DATABASE", "iboot_ai_wiki_repo")
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    private WikiRepository repository;

    private KnowledgeRepository knowledgeRepository;

    private JdbcTemplate jdbc;

    /**
     * 初始化数据源、迁移与清空 Wiki 相关表。
     */
    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        dataSource.setUrl("jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MYSQL_PORT)
                + "/iboot_ai_wiki_repo?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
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
        repository = new WikiRepository(new NamedParameterJdbcTemplate(dataSource), jdbc);
        knowledgeRepository = new KnowledgeRepository(new NamedParameterJdbcTemplate(dataSource), jdbc);
    }

    /**
     * 页面、版本、来源、发布与陈旧状态可正确读写。
     */
    @Test
    void persistsPageRevisionsSourcesAndStatus() {
        long kbId = knowledgeRepository.insertKnowledgeBase("wiki-kb", null, 1, 100L, 2L, "tester", List.of());
        long docId = knowledgeRepository.insertDocument(kbId, "doc.txt", "txt", 10, "text/plain", "key", "hash",
                200L, 3L);
        knowledgeRepository.markReady(docId, 1);

        long pageId = repository.insertPage(kbId, "travel", "差旅标准", WikiPageStatus.DRAFT, 1);
        long revisionId = repository.insertRevision(pageId, 1, "差旅标准", "摘要", "正文", "[]", "[]", "model",
                "v1", 10, 20, null, null);
        assertThat(revisionId).isPositive();
        repository.replacePageSourcesForDoc(pageId, docId, List.of(0, 1));
        repository.updateLatestRevision(pageId, 1, "差旅标准");

        WikiPage draft = repository.findPage(pageId).orElseThrow();
        assertThat(draft.status()).isEqualTo(WikiPageStatus.DRAFT);
        assertThat(repository.findPagesBySourceDoc(docId)).extracting(WikiPage::id).containsExactly(pageId);
        assertThat(repository.findRevisions(pageId)).hasSize(1);
        WikiPageRevision revision = repository.findLatestRevision(pageId).orElseThrow();
        assertThat(revision.revisionNo()).isEqualTo(1);
        assertThat(revision.promptTokens()).isEqualTo(10);

        repository.markPublished(pageId, 1, "差旅标准", 1L, LocalDateTime.now());
        WikiPage published = repository.findPage(pageId).orElseThrow();
        assertThat(published.status()).isEqualTo(WikiPageStatus.PUBLISHED);
        assertThat(published.publishedRevisionNo()).isEqualTo(1);
        List<WikiPageSourceRow> sources = repository.findPublishedPageSources();
        assertThat(sources).hasSize(2);
        assertThat(sources.getFirst().ownerUserId()).isEqualTo(200L);
        assertThat(repository.countPagesByStatus().get(WikiPageStatus.PUBLISHED)).isEqualTo(1);

        repository.markStaleBySourceDoc(docId);
        assertThat(repository.findPage(pageId).orElseThrow().status()).isEqualTo(WikiPageStatus.STALE);

        repository.softDeletePage(pageId);
        assertThat(repository.findPage(pageId)).isEmpty();
        assertThat(repository.findActivePageBySlug(kbId, "travel")).isEmpty();
    }

    /**
     * 出链与反链可双向解析，未解析链接保留待后续回填。
     */
    @Test
    void resolvesBidirectionalLinksWithinKnowledgeBase() {
        long kbId = knowledgeRepository.insertKnowledgeBase("wiki-kb", null, 1, 100L, 2L, "tester", List.of());
        long pageA = repository.insertPage(kbId, "a", "页面 A", WikiPageStatus.DRAFT, 1);
        long pageB = repository.insertPage(kbId, "b", "页面 B", WikiPageStatus.DRAFT, 1);

        repository.replaceOutgoingLinks(pageA, kbId, List.of(
                new WikiPageLink("b", "related"), new WikiPageLink("missing", "related")));
        List<WikiLinkRecord> outgoing = repository.findOutgoingLinks(pageA);
        assertThat(outgoing).extracting(WikiLinkRecord::targetSlug).containsExactly("b", "missing");
        assertThat(outgoing.stream().filter(link -> "b".equals(link.targetSlug())).findFirst().orElseThrow()
                .targetPageId()).isEqualTo(pageB);
        assertThat(outgoing.stream().filter(link -> "missing".equals(link.targetSlug())).findFirst().orElseThrow()
                .targetPageId()).isNull();
        assertThat(repository.findBacklinks(pageB)).extracting(WikiLinkRecord::fromPageId).containsExactly(pageA);

        long latePage = repository.insertPage(kbId, "late", "后建页面", WikiPageStatus.DRAFT, 1);
        repository.replaceOutgoingLinks(pageA, kbId, List.of(new WikiPageLink("late", "related")));
        repository.resolveIncomingLinks(kbId, "late", latePage);
        assertThat(repository.findBacklinks(latePage)).extracting(WikiLinkRecord::fromPageId).containsExactly(pageA);
    }

    /**
     * 编译任务支持认领、失败重试与完成记账。
     */
    @Test
    void managesCompileJobLifecycle() {
        long kbId = knowledgeRepository.insertKnowledgeBase("wiki-kb", null, 1, 100L, 2L, "tester", List.of());
        long docId = knowledgeRepository.insertDocument(kbId, "doc.txt", "txt", 10, "text/plain", "key", "hash",
                200L, 3L);
        long jobId = repository.insertCompileJob(kbId, docId, "DOCUMENT_READY");
        assertThat(repository.findActiveCompileJob(docId)).isPresent();

        LocalDateTime now = LocalDateTime.now();
        List<WikiCompileJob> claimable = repository.findClaimableJobs(now, now.minusMinutes(15), 3, 5);
        assertThat(claimable).extracting(WikiCompileJob::id).containsExactly(jobId);
        assertThat(repository.markJobRunning(jobId, now)).isTrue();
        assertThat(repository.findCompileJob(jobId).orElseThrow().attempts()).isEqualTo(1);

        repository.markJobFailed(jobId, "MODEL_FAILED", "模型失败", now.minusMinutes(1), 11, 7);
        WikiCompileJob failed = repository.findCompileJob(jobId).orElseThrow();
        assertThat(failed.status()).isEqualTo(WikiCompileJobStatus.FAILED);
        assertThat(failed.promptTokens()).isEqualTo(11);
        assertThat(repository.findCompileJobsByKb(kbId, WikiCompileJobStatus.FAILED)).hasSize(1);

        assertThat(repository.markJobRunning(jobId, now)).isTrue();
        repository.markJobCompleted(jobId, 30, 15);
        WikiCompileJob completed = repository.findCompileJob(jobId).orElseThrow();
        assertThat(completed.status()).isEqualTo(WikiCompileJobStatus.COMPLETED);
        assertThat(completed.promptTokens()).isEqualTo(41);
        assertThat(completed.completionTokens()).isEqualTo(22);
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
