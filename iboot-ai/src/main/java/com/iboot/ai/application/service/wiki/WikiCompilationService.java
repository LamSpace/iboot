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
import com.iboot.ai.domain.knowledge.DocumentChunk;
import com.iboot.ai.domain.knowledge.KnowledgeDocument;
import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiClaimSource;
import com.iboot.ai.domain.wiki.WikiCompileJob;
import com.iboot.ai.domain.wiki.WikiCompileTrigger;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageLink;
import com.iboot.ai.domain.wiki.WikiPageRevision;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.infrastructure.config.WikiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.KnowledgeRepository;
import com.iboot.ai.infrastructure.persistence.WikiRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Wiki 文档编译与增量合并应用服务。
 *
 * <p>按文档触发编译任务，校验模型输出后以 {@code kb_id + slug} 为键合并其他来源文档的既有主张
 * 与当前文档新主张；只替换当前文档来源主张并维护来源分块与双向链接。新增/重建/删除文档
 * 仅影响其来源页面，不触发全库重建。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
@ConditionalOnProperty(prefix = "iboot.ai.wiki", name = "enabled", havingValue = "true")
public class WikiCompilationService {

    private static final Logger log = LoggerFactory.getLogger(WikiCompilationService.class);

    private static final Set<String> PERMANENT_FAILURES = Set.of(
            "DOCUMENT_NOT_FOUND", "NO_CHUNKS", "COMPILE_INPUT_TOO_LARGE");

    private final WikiRepository repository;

    private final KnowledgeRepository knowledgeRepository;

    private final WikiCompileExecutor executor;

    private final WikiContentCodec codec;

    private final AiMetrics metrics;

    private final WikiProperties properties;

    private final TransactionTemplate transactionTemplate;

    /**
     * 创建编译服务。
     *
     * @param repository           Wiki 仓储
     * @param knowledgeRepository  知识库仓储
     * @param executor             模型编译执行器
     * @param codec                内容编解码器
     * @param metrics              指标
     * @param properties           Wiki 配置
     * @param transactionTemplate  事务模板
     */
    public WikiCompilationService(WikiRepository repository, KnowledgeRepository knowledgeRepository,
                                  WikiCompileExecutor executor, WikiContentCodec codec, AiMetrics metrics,
                                  WikiProperties properties, TransactionTemplate transactionTemplate) {
        this.repository = repository;
        this.knowledgeRepository = knowledgeRepository;
        this.executor = executor;
        this.codec = codec;
        this.metrics = metrics;
        this.properties = properties;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 为文档创建或复用编译任务。
     *
     * @param kbId    知识库 ID
     * @param docId   文档 ID
     * @param trigger 触发来源
     * @return 任务 ID
     */
    public long enqueueDocument(long kbId, long docId, WikiCompileTrigger trigger) {
        Optional<WikiCompileJob> active = repository.findActiveCompileJob(docId);
        if (active.isPresent()) {
            return active.get().id();
        }
        long jobId = repository.insertCompileJob(kbId, docId, trigger.name());
        log.info("已创建 Wiki 编译任务：jobId={}, kbId={}, docId={}, trigger={}", jobId, kbId, docId, trigger);
        return jobId;
    }

    /**
     * 文档入库就绪后触发编译。
     *
     * @param document 文档
     * @param trigger  触发来源
     */
    public void onDocumentReady(KnowledgeDocument document, WikiCompileTrigger trigger) {
        enqueueDocument(document.kbId(), document.id(), trigger);
    }

    /**
     * 文档重建索引请求：受影响页面立即转为陈旧并退出检索。
     *
     * @param docId 文档 ID
     */
    public void onDocumentReindexRequested(long docId) {
        repository.markStaleBySourceDoc(docId);
    }

    /**
     * 删除文档：受影响页面转为陈旧、移除该文档来源并清理其主张。
     *
     * @param docId 文档 ID
     */
    public void onDocumentDeleted(long docId) {
        List<WikiPage> pages = repository.findPagesBySourceDoc(docId);
        transactionTemplate.executeWithoutResult(status -> {
            for (WikiPage page : pages) {
                rewriteWithoutDoc(page, docId);
            }
            repository.deletePageSourcesByDoc(docId);
        });
    }

    /**
     * 删除知识库：逻辑删除其全部页面。
     *
     * @param kbId 知识库 ID
     */
    public void onKnowledgeBaseDeleted(long kbId) {
        repository.softDeletePagesByKb(kbId);
    }

    /**
     * 处理一条已认领的编译任务。
     *
     * @param jobId 任务 ID
     */
    public void process(long jobId) {
        WikiCompileJob job = repository.findCompileJob(jobId).orElse(null);
        if (job == null) {
            return;
        }
        KnowledgeDocument document = knowledgeRepository.findDocument(job.docId()).orElse(null);
        if (document == null) {
            failJob(job, "DOCUMENT_NOT_FOUND", "文档不存在或已删除", null, 0, 0);
            return;
        }
        List<DocumentChunk> chunks = knowledgeRepository.findChunks(job.docId());
        if (chunks.isEmpty()) {
            failJob(job, "NO_CHUNKS", "文档没有可编译分块", null, 0, 0);
            return;
        }
        try {
            WikiCompileExecution execution = executor.execute(document.ownerUserId(), document.id(),
                    document.fileName(), chunks);
            transactionTemplate.executeWithoutResult(status -> mergeDraft(job.kbId(), document, execution));
            repository.markJobCompleted(job.id(), execution.promptTokens(), execution.completionTokens());
            metrics.wikiCompileJob("completed");
            log.info("Wiki 编译完成：jobId={}, docId={}, pages={}, promptTokens={}, completionTokens={}",
                    job.id(), document.id(), execution.draft().pages().size(), execution.promptTokens(),
                    execution.completionTokens());
        } catch (QuotaExceededException e) {
            failJob(job, "QUOTA_EXCEEDED", e.getMessage(), LocalDateTime.now().plusHours(1), 0, 0);
        } catch (WikiCompileException e) {
            LocalDateTime nextAttempt = nextAttempt(job, e.code());
            failJob(job, e.code(), e.getMessage(), nextAttempt, e.promptTokens(), e.completionTokens());
        } catch (RuntimeException e) {
            log.error("Wiki 编译异常，jobId={}, docId={}", job.id(), document.id(), e);
            failJob(job, "COMPILE_FAILED", e.getMessage(), nextAttempt(job, "COMPILE_FAILED"), 0, 0);
        }
    }

    private void failJob(WikiCompileJob job, String errorCode, String errorMessage, LocalDateTime nextAttemptAt,
                         int promptTokens, int completionTokens) {
        String message = errorMessage == null ? errorCode : (errorMessage.length() > 500
                ? errorMessage.substring(0, 500) : errorMessage);
        repository.markJobFailed(job.id(), errorCode, message, nextAttemptAt, promptTokens, completionTokens);
        metrics.wikiCompileJob("failed");
        log.warn("Wiki 编译失败：jobId={}, docId={}, code={}, nextAttemptAt={}",
                job.id(), job.docId(), errorCode, nextAttemptAt);
    }

    private LocalDateTime nextAttempt(WikiCompileJob job, String errorCode) {
        if (PERMANENT_FAILURES.contains(errorCode) || job.attempts() >= properties.getMaxAttempts()) {
            return null;
        }
        long minutes = job.attempts() <= 1 ? 1L : job.attempts() == 2 ? 5L : 15L;
        return LocalDateTime.now().plusMinutes(minutes);
    }

    private void mergeDraft(long kbId, KnowledgeDocument document, WikiCompileExecution execution) {
        WikiCompileDraft draft = execution.draft();
        List<WikiPage> pagesBefore = repository.findPagesBySourceDoc(document.id());
        Set<String> draftSlugs = new LinkedHashSet<>();
        List<WikiPage> touchedPages = new ArrayList<>();
        for (WikiCompileDraftPage draftPage : draft.pages()) {
            draftSlugs.add(draftPage.slug());
            touchedPages.add(mergePage(kbId, document, draftPage, execution));
        }
        for (WikiPage page : pagesBefore) {
            if (!draftSlugs.contains(page.slug())) {
                rewriteWithoutDoc(page, document.id());
            }
        }
        for (WikiPage page : touchedPages) {
            repository.resolveIncomingLinks(kbId, page.slug(), page.id());
        }
    }

    private WikiPage mergePage(long kbId, KnowledgeDocument document, WikiCompileDraftPage draftPage,
                              WikiCompileExecution execution) {
        Optional<WikiPage> existingOpt = repository.findActivePageBySlug(kbId, draftPage.slug());
        List<WikiClaim> preservedClaims = new ArrayList<>();
        List<WikiPageLink> preservedLinks = new ArrayList<>();
        String existingSummary = null;
        WikiPage page;
        int revisionNo;
        if (existingOpt.isPresent()) {
            page = existingOpt.get();
            Optional<WikiPageRevision> latest = repository.findLatestRevision(page.id());
            if (latest.isPresent()) {
                preservedClaims.addAll(latest.get().claimsJson() == null ? List.of()
                        : codec.claimsFromJson(latest.get().claimsJson()).stream()
                        .filter(claim -> claim.sources().stream()
                                .noneMatch(source -> source.docId() == document.id()))
                        .toList());
                preservedLinks.addAll(codec.linksFromJson(latest.get().linksJson()));
                existingSummary = latest.get().summary();
            }
            revisionNo = page.latestRevisionNo() + 1;
        } else {
            page = null;
            revisionNo = 1;
        }
        List<WikiClaim> mergedClaims = new ArrayList<>(preservedClaims);
        mergedClaims.addAll(draftPage.claims());
        List<WikiPageLink> mergedLinks = dedupeLinks(preservedLinks, draftPage.links());
        String summary = mergeSummary(existingSummary, draftPage.summary());
        String claimsJson = codec.claimsToJson(mergedClaims);
        String linksJson = codec.linksToJson(mergedLinks);
        String body = codec.renderBody(mergedClaims, this::documentTitle);
        List<Integer> chunkIndexes = mergedClaims.stream()
                .flatMap(claim -> claim.sources().stream())
                .filter(source -> source.docId() == document.id())
                .map(WikiClaimSource::chunkIndex)
                .distinct()
                .toList();

        long pageId;
        if (page == null) {
            pageId = repository.insertPage(kbId, draftPage.slug(), draftPage.title(), WikiPageStatus.DRAFT, 1);
            repository.insertRevision(pageId, 1, draftPage.title(), summary, body, claimsJson, linksJson,
                    execution.model(), execution.promptVersion(), execution.promptTokens(),
                    execution.completionTokens(), null, null);
            page = repository.findPage(pageId).orElseThrow();
        } else {
            pageId = page.id();
            repository.insertRevision(pageId, revisionNo, draftPage.title(), summary, body, claimsJson,
                    linksJson, execution.model(), execution.promptVersion(), execution.promptTokens(),
                    execution.completionTokens(), null, null);
            repository.updateLatestRevision(pageId, revisionNo, draftPage.title());
            if (page.status() == WikiPageStatus.PUBLISHED) {
                repository.markStale(pageId);
            }
            page = repository.findPage(pageId).orElse(page);
        }
        repository.replacePageSourcesForDoc(pageId, document.id(), chunkIndexes);
        repository.replaceOutgoingLinks(pageId, kbId, mergedLinks);
        repository.resolveIncomingLinks(kbId, draftPage.slug(), pageId);
        return page;
    }

    private void rewriteWithoutDoc(WikiPage page, long docId) {
        Optional<WikiPageRevision> latest = repository.findLatestRevision(page.id());
        if (latest.isPresent()) {
            List<WikiClaim> claims = codec.claimsFromJson(latest.get().claimsJson());
            List<WikiClaim> kept = claims.stream()
                    .filter(claim -> claim.sources().stream().noneMatch(source -> source.docId() == docId))
                    .toList();
            if (kept.size() != claims.size()) {
                int revisionNo = page.latestRevisionNo() + 1;
                String body = codec.renderBody(kept, this::documentTitle);
                repository.insertRevision(page.id(), revisionNo, latest.get().title(), latest.get().summary(),
                        body, codec.claimsToJson(kept), latest.get().linksJson(), latest.get().model(),
                        latest.get().promptVersion(), 0, 0, null, latest.get().createdBy());
                repository.updateLatestRevision(page.id(), revisionNo, latest.get().title());
            }
        }
        repository.replacePageSourcesForDoc(page.id(), docId, List.of());
        repository.markStale(page.id());
    }

    private List<WikiPageLink> dedupeLinks(List<WikiPageLink> preserved, List<WikiPageLink> current) {
        Map<String, WikiPageLink> merged = new LinkedHashMap<>();
        for (WikiPageLink link : preserved) {
            merged.putIfAbsent(link.targetSlug() + "|" + link.relation(), link);
        }
        for (WikiPageLink link : current) {
            merged.put(link.targetSlug() + "|" + link.relation(), link);
        }
        return new ArrayList<>(merged.values());
    }

    private String mergeSummary(String existing, String incoming) {
        if (existing == null || existing.isBlank()) {
            return incoming == null ? "" : incoming;
        }
        if (incoming == null || incoming.isBlank() || existing.contains(incoming)) {
            return existing;
        }
        String merged = existing + "；" + incoming;
        return merged.length() <= 512 ? merged : merged.substring(0, 512);
    }

    private String documentTitle(long docId) {
        return knowledgeRepository.findDocument(docId).map(KnowledgeDocument::fileName).orElse("文档 " + docId);
    }
}
