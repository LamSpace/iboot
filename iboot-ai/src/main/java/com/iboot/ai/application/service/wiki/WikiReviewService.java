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

import com.iboot.ai.domain.knowledge.KnowledgeDocument;
import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiClaimSource;
import com.iboot.ai.domain.wiki.WikiCompileJob;
import com.iboot.ai.domain.wiki.WikiCompileTrigger;
import com.iboot.ai.domain.wiki.WikiLinkRecord;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageLink;
import com.iboot.ai.domain.wiki.WikiPageRevision;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.infrastructure.persistence.KnowledgeRepository;
import com.iboot.ai.infrastructure.persistence.WikiRepository;
import com.iboot.ai.infrastructure.search.WikiPageIndexer;
import com.iboot.ai.infrastructure.security.PermissionScope;
import com.iboot.ai.interfaces.dto.WikiBacklinkResponse;
import com.iboot.ai.interfaces.dto.WikiClaimResponse;
import com.iboot.ai.interfaces.dto.WikiClaimSourceResponse;
import com.iboot.ai.interfaces.dto.WikiCompileJobResponse;
import com.iboot.ai.interfaces.dto.WikiLinkResponse;
import com.iboot.ai.interfaces.dto.WikiPageDetailResponse;
import com.iboot.ai.interfaces.dto.WikiPageSummaryResponse;
import com.iboot.ai.interfaces.dto.WikiRevisionSummaryResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Wiki 页面审阅、发布、回滚与重编译应用服务。
 *
 * <p>所有读取与操作先按来源文档权限交集校验可见性；发布/回滚先写索引再更新数据库发布指针，
 * 索引失败时保持既有数据库状态与索引不变。版本只追加不覆盖，操作审计由控制器操作日志记录且不落正文。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
@ConditionalOnProperty(prefix = "iboot.ai.wiki", name = "enabled", havingValue = "true")
public class WikiReviewService {

    private static final Logger log = LoggerFactory.getLogger(WikiReviewService.class);

    private final WikiRepository repository;

    private final KnowledgeRepository knowledgeRepository;

    private final WikiAccessService accessService;

    private final WikiContentCodec codec;

    private final WikiCompilationService compilationService;

    private final WikiPageIndexer indexer;

    private final TransactionTemplate transactionTemplate;

    /**
     * 创建审阅服务。
     *
     * @param repository           Wiki 仓储
     * @param knowledgeRepository  知识库仓储
     * @param accessService        权限交集服务
     * @param codec                内容编解码器
     * @param compilationService   编译服务
     * @param indexer              Wiki 索引器
     * @param transactionTemplate  事务模板
     */
    public WikiReviewService(WikiRepository repository, KnowledgeRepository knowledgeRepository,
                             WikiAccessService accessService, WikiContentCodec codec,
                             WikiCompilationService compilationService, WikiPageIndexer indexer,
                             TransactionTemplate transactionTemplate) {
        this.repository = repository;
        this.knowledgeRepository = knowledgeRepository;
        this.accessService = accessService;
        this.codec = codec;
        this.compilationService = compilationService;
        this.indexer = indexer;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 查询当前用户可见的 Wiki 页面列表。
     *
     * @param scope  权限范围
     * @param kbId   知识库 ID；为空时查询全部可见知识库
     * @param status 状态筛选；为空时不过滤
     * @return 页面摘要列表
     */
    public List<WikiPageSummaryResponse> listPages(PermissionScope scope, Long kbId, WikiPageStatus status) {
        List<Long> kbIds = accessService.resolveKbIds(scope, kbId);
        List<WikiPageSummaryResponse> pages = new ArrayList<>();
        for (Long currentKb : kbIds) {
            for (WikiPage page : repository.findPagesByKb(currentKb, status)) {
                if (accessService.canReviewPage(page, scope)) {
                    pages.add(WikiPageSummaryResponse.from(page));
                }
            }
        }
        pages.sort(Comparator.comparing(WikiPageSummaryResponse::id));
        return pages;
    }

    /**
     * 查询页面详情（主张来源、双向链接与历史版本）。
     *
     * @param scope  权限范围
     * @param pageId 页面 ID
     * @return 页面详情
     */
    public WikiPageDetailResponse getPage(PermissionScope scope, long pageId) {
        WikiPage page = requirePage(scope, pageId);
        WikiPageRevision latest = repository.findLatestRevision(pageId).orElse(null);
        List<WikiClaimResponse> claims = new ArrayList<>();
        if (latest != null) {
            for (WikiClaim claim : codec.claimsFromJson(latest.claimsJson())) {
                claims.add(toClaimResponse(claim));
            }
        }
        List<WikiLinkResponse> outgoingLinks = new ArrayList<>();
        for (WikiLinkRecord link : repository.findOutgoingLinks(pageId)) {
            if (link.targetPageId() == null) {
                continue;
            }
            WikiPage target = repository.findPage(link.targetPageId()).orElse(null);
            if (target == null) {
                continue;
            }
            outgoingLinks.add(new WikiLinkResponse(link.targetSlug(), link.targetPageId(), target.title(),
                    link.relation()));
        }
        List<WikiBacklinkResponse> backlinks = new ArrayList<>();
        for (WikiLinkRecord link : repository.findBacklinks(pageId)) {
            WikiPage source = repository.findPage(link.fromPageId()).orElse(null);
            if (source != null) {
                backlinks.add(new WikiBacklinkResponse(source.id(), source.slug(), source.title(),
                        link.relation()));
            }
        }
        List<WikiRevisionSummaryResponse> revisions = repository.findRevisions(pageId).stream()
                .map(WikiRevisionSummaryResponse::from).toList();
        return new WikiPageDetailResponse(
                WikiPageSummaryResponse.from(page),
                latest == null ? null : WikiRevisionSummaryResponse.from(latest),
                latest == null ? null : latest.body(),
                claims, outgoingLinks, backlinks, revisions);
    }

    /**
     * 发布页面指定或最新版本。
     *
     * @param scope      权限范围
     * @param pageId     页面 ID
     * @param revisionNo 版本号；为空时取最新版本
     * @param operatorId 操作人用户 ID
     * @return 更新后的页面摘要
     */
    public WikiPageSummaryResponse publish(PermissionScope scope, long pageId, Integer revisionNo, Long operatorId) {
        WikiPage page = requirePage(scope, pageId);
        if (revisionNo != null && revisionNo <= 0) {
            throw new WikiException(HttpStatus.BAD_REQUEST, "wiki_invalid_revision", "版本号必须大于 0");
        }
        int targetRevisionNo = revisionNo == null ? page.latestRevisionNo() : revisionNo;
        WikiPageRevision target = repository.findRevision(pageId, targetRevisionNo)
                .orElseThrow(() -> new WikiException(HttpStatus.NOT_FOUND, "wiki_revision_not_found",
                        "Wiki 页面版本不存在：" + targetRevisionNo));
        publishRevision(page, target, operatorId);
        return WikiPageSummaryResponse.from(repository.findPage(pageId).orElseThrow());
    }

    /**
     * 回滚页面到指定历史版本：基于历史版本创建新版本并发布。
     *
     * @param scope            权限范围
     * @param pageId           页面 ID
     * @param targetRevisionNo 目标历史版本号
     * @param operatorId       操作人用户 ID
     * @return 更新后的页面摘要
     */
    public WikiPageSummaryResponse rollback(PermissionScope scope, long pageId, int targetRevisionNo,
                                            Long operatorId) {
        WikiPage page = requirePage(scope, pageId);
        WikiPageRevision target = repository.findRevision(pageId, targetRevisionNo)
                .orElseThrow(() -> new WikiException(HttpStatus.NOT_FOUND, "wiki_revision_not_found",
                        "Wiki 页面版本不存在：" + targetRevisionNo));
        int newRevisionNo = page.latestRevisionNo() + 1;
        WikiPageRevision copy = new WikiPageRevision(0L, pageId, newRevisionNo, target.title(), target.summary(),
                target.body(), target.claimsJson(), target.linksJson(), target.model(), target.promptVersion(),
                0, 0, target.id(), operatorId, LocalDateTime.now());
        indexRevision(page, copy);
        try {
            transactionTemplate.executeWithoutResult(status -> {
                repository.insertRevision(pageId, newRevisionNo, copy.title(), copy.summary(), copy.body(),
                        copy.claimsJson(), copy.linksJson(), copy.model(), copy.promptVersion(), 0, 0,
                        target.id(), operatorId);
                repository.updateLatestRevision(pageId, newRevisionNo, copy.title());
                repository.markPublished(pageId, newRevisionNo, copy.title(), operatorId, LocalDateTime.now());
            });
        } catch (RuntimeException e) {
            restorePreviousIndex(page);
            throw e;
        }
        return WikiPageSummaryResponse.from(repository.findPage(pageId).orElseThrow());
    }

    /**
     * 按文档手动触发重编译。
     *
     * @param scope      权限范围
     * @param docId      文档 ID
     * @param operatorId 操作人用户 ID
     * @return 编译任务响应
     */
    public WikiCompileJobResponse recompileDocument(PermissionScope scope, long docId, Long operatorId) {
        KnowledgeDocument document = knowledgeRepository.findDocument(docId)
                .orElseThrow(() -> new WikiException(HttpStatus.NOT_FOUND, "wiki_document_not_found",
                        "知识库文档不存在"));
        if (!accessService.canAccessDocument(scope, document)) {
            throw new WikiException(HttpStatus.NOT_FOUND, "wiki_document_not_found", "知识库文档不存在");
        }
        long jobId = compilationService.enqueueDocument(document.kbId(), document.id(), WikiCompileTrigger.MANUAL);
        WikiCompileJob job = repository.findCompileJob(jobId)
                .orElseThrow(() -> new IllegalStateException("编译任务创建失败：" + jobId));
        return WikiCompileJobResponse.from(job);
    }

    /**
     * 查询知识库编译任务。
     *
     * @param scope  权限范围
     * @param kbId   知识库 ID；为空时查询全部可见知识库
     * @param status 状态筛选；为空时不过滤
     * @return 编译任务列表
     */
    public List<WikiCompileJobResponse> listCompileJobs(PermissionScope scope, Long kbId,
                                                        com.iboot.ai.domain.wiki.WikiCompileJobStatus status) {
        List<Long> kbIds = accessService.resolveKbIds(scope, kbId);
        Set<WikiCompileJob> jobs = new LinkedHashSet<>();
        for (Long currentKb : kbIds) {
            jobs.addAll(repository.findCompileJobsByKb(currentKb, status));
        }
        return jobs.stream()
                .sorted(Comparator.comparingLong(WikiCompileJob::id).reversed())
                .map(WikiCompileJobResponse::from)
                .toList();
    }

    private void publishRevision(WikiPage page, WikiPageRevision target, Long operatorId) {
        indexRevision(page, target);
        try {
            transactionTemplate.executeWithoutResult(status -> repository.markPublished(page.id(),
                    target.revisionNo(), target.title(), operatorId, LocalDateTime.now()));
        } catch (RuntimeException e) {
            restorePreviousIndex(page);
            throw e;
        }
    }

    private void indexRevision(WikiPage page, WikiPageRevision revision) {
        List<WikiClaim> claims = codec.claimsFromJson(revision.claimsJson());
        WikiPage indexed = new WikiPage(page.id(), page.kbId(), page.slug(), revision.title(),
                WikiPageStatus.PUBLISHED, page.latestRevisionNo(), revision.revisionNo(), page.publishedBy(),
                page.publishedAt(), page.createTime(), page.updateTime());
        try {
            indexer.indexPage(indexed, revision, claims);
        } catch (RuntimeException e) {
            throw new WikiException(HttpStatus.SERVICE_UNAVAILABLE, "wiki_index_failed",
                    "Wiki 页面索引失败：" + e.getMessage());
        }
    }

    private void restorePreviousIndex(WikiPage page) {
        if (page.publishedRevisionNo() == null) {
            return;
        }
        try {
            WikiPageRevision previous = repository.findRevision(page.id(), page.publishedRevisionNo()).orElse(null);
            if (previous != null) {
                indexer.indexPage(page, previous, codec.claimsFromJson(previous.claimsJson()));
            }
        } catch (RuntimeException e) {
            log.warn("恢复 Wiki 页面旧索引失败，pageId={}: {}", page.id(), e.getMessage());
        }
    }

    private WikiPage requirePage(PermissionScope scope, long pageId) {
        WikiPage page = repository.findPage(pageId)
                .orElseThrow(() -> new WikiException(HttpStatus.NOT_FOUND, "wiki_page_not_found",
                        "Wiki 页面不存在"));
        if (!accessService.canReviewPage(page, scope)) {
            throw new WikiException(HttpStatus.NOT_FOUND, "wiki_page_not_found", "Wiki 页面不存在");
        }
        return page;
    }

    private WikiClaimResponse toClaimResponse(WikiClaim claim) {
        List<WikiClaimSourceResponse> sources = new ArrayList<>();
        for (WikiClaimSource source : claim.sources()) {
            sources.add(new WikiClaimSourceResponse(source.docId(),
                    knowledgeRepository.findDocument(source.docId())
                            .map(KnowledgeDocument::fileName).orElse(null),
                    source.chunkId(), source.chunkIndex(), source.pageNo(), source.headingPath()));
        }
        return new WikiClaimResponse(claim.key(), claim.text(), sources);
    }
}
