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

import com.iboot.ai.application.service.KnowledgeAccessDeniedException;
import com.iboot.ai.application.service.KnowledgeAccessService;
import com.iboot.ai.application.service.RetrievalUnavailableException;
import com.iboot.ai.domain.knowledge.DocumentScopeFilter;
import com.iboot.ai.domain.knowledge.KnowledgeBaseSummary;
import com.iboot.ai.domain.knowledge.KnowledgeDocument;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageSourceRow;
import com.iboot.ai.infrastructure.persistence.KnowledgeRepository;
import com.iboot.ai.infrastructure.persistence.WikiRepository;
import com.iboot.ai.infrastructure.security.PermissionScope;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Wiki 页面权限交集计算服务。
 *
 * <p>页面可见性取全部来源文档的可见范围与数据权限交集：任一来源文档不可见，页面即不可见。
 * 检索前计算可见已发布页面 ID 集合用于 ES 前置过滤，权限缺失或异常时失败关闭。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
@ConditionalOnProperty(prefix = "iboot.ai.wiki", name = "enabled", havingValue = "true")
public class WikiAccessService {

    private final WikiRepository wikiRepository;

    private final KnowledgeRepository knowledgeRepository;

    private final KnowledgeAccessService accessService;

    /**
     * 创建权限服务。
     *
     * @param wikiRepository      Wiki 仓储
     * @param knowledgeRepository 知识库仓储
     * @param accessService       知识库权限计算
     */
    public WikiAccessService(WikiRepository wikiRepository, KnowledgeRepository knowledgeRepository,
                             KnowledgeAccessService accessService) {
        this.wikiRepository = wikiRepository;
        this.knowledgeRepository = knowledgeRepository;
        this.accessService = accessService;
    }

    /**
     * 计算当前用户可见的已发布页面 ID 集合。
     *
     * @param scope      权限范围
     * @param selectedKb 显式选择的知识库；为空时取全部可见知识库
     * @return 可见页面 ID 集合
     * @throws KnowledgeAccessDeniedException 显式选择不可见知识库时抛出
     * @throws RetrievalUnavailableException  权限范围缺失时抛出
     */
    public Set<Long> visiblePublishedPageIds(PermissionScope scope, Long selectedKb) {
        if (scope == null) {
            throw new RetrievalUnavailableException("缺少权限范围");
        }
        List<Long> kbIds = resolveKbIds(scope, selectedKb);
        if (kbIds.isEmpty()) {
            return Set.of();
        }
        DocumentScopeFilter filter = accessService.documentScopeFilter(scope);
        if (filter.mode() == DocumentScopeFilter.Mode.DENY) {
            return Set.of();
        }
        Set<Long> kbSet = new LinkedHashSet<>(kbIds);
        Map<Long, Long> pageKb = new LinkedHashMap<>();
        Map<Long, List<WikiPageSourceRow>> pageSources = new LinkedHashMap<>();
        for (WikiPageSourceRow row : wikiRepository.findPublishedPageSources()) {
            if (!kbSet.contains(row.kbId())) {
                continue;
            }
            pageKb.put(row.pageId(), row.kbId());
            pageSources.computeIfAbsent(row.pageId(), key -> new ArrayList<>()).add(row);
        }
        Set<Long> visible = new LinkedHashSet<>();
        for (Map.Entry<Long, List<WikiPageSourceRow>> entry : pageSources.entrySet()) {
            if (entry.getValue().isEmpty() || pageKb.get(entry.getKey()) == null) {
                continue;
            }
            boolean allVisible = entry.getValue().stream().allMatch(row -> visible(filter, row));
            if (allVisible) {
                visible.add(entry.getKey());
            }
        }
        return visible;
    }

    /**
     * 判断页面对当前用户是否可见（用于审阅详情/读取，按全部来源交集校验）。
     *
     * @param page  页面
     * @param scope 权限范围
     * @return 可见返回 {@code true}
     * @throws RetrievalUnavailableException 权限范围缺失时抛出
     */
    public boolean canReviewPage(WikiPage page, PermissionScope scope) {
        if (page == null) {
            return false;
        }
        if (scope == null) {
            throw new RetrievalUnavailableException("缺少权限范围");
        }
        List<Long> visibleKbIds = resolveKbIds(scope, null);
        if (!visibleKbIds.contains(page.kbId())) {
            return false;
        }
        if (scope.superAdmin() || Integer.valueOf(1).equals(scope.dataScope())) {
            return true;
        }
        DocumentScopeFilter filter = accessService.documentScopeFilter(scope);
        if (filter.mode() == DocumentScopeFilter.Mode.DENY) {
            return false;
        }
        List<WikiPageSourceRow> rows = wikiRepository.findPageSourceRows(page.id());
        if (rows.isEmpty()) {
            return false;
        }
        return rows.stream().allMatch(row -> row.ownerUserId() > 0 && visible(filter, row));
    }

    /**
     * 判断当前用户在审阅管理场景能否访问指定文档。
     *
     * @param scope 权限范围
     * @param document 文档
     * @return 可访问返回 {@code true}
     * @throws RetrievalUnavailableException 权限范围缺失时抛出
     */
    public boolean canAccessDocument(PermissionScope scope, KnowledgeDocument document) {
        if (scope == null) {
            throw new RetrievalUnavailableException("缺少权限范围");
        }
        if (document == null) {
            return false;
        }
        if (!resolveKbIds(scope, null).contains(document.kbId())) {
            return false;
        }
        if (scope.superAdmin() || Integer.valueOf(1).equals(scope.dataScope())) {
            return true;
        }
        DocumentScopeFilter filter = accessService.documentScopeFilter(scope);
        if (filter.mode() == DocumentScopeFilter.Mode.DENY) {
            return false;
        }
        long ownerUserId = document.ownerUserId() == null ? 0L : document.ownerUserId();
        long ownerDeptId = document.ownerDeptId() == null ? 0L : document.ownerDeptId();
        return ownerUserId > 0 && visible(filter, new WikiPageSourceRow(0L, document.kbId(), document.id(),
                ownerUserId, ownerDeptId));
    }

    /**
     * 计算当前用户可见知识库 ID 列表，并校验显式选择的知识库。
     *
     * @param scope      权限范围
     * @param selectedKb 显式选择的知识库
     * @return 可见知识库 ID 列表
     */
    public List<Long> resolveKbIds(PermissionScope scope, Long selectedKb) {
        if (scope == null) {
            throw new RetrievalUnavailableException("缺少权限范围");
        }
        List<KnowledgeBaseSummary> summaries = knowledgeRepository.findKnowledgeBaseSummaries();
        List<Long> visibleKbIds = accessService.visibleKnowledgeBaseIds(scope, summaries);
        if (selectedKb != null) {
            if (!visibleKbIds.contains(selectedKb)) {
                throw new KnowledgeAccessDeniedException("无权访问知识库：" + selectedKb);
            }
            return List.of(selectedKb);
        }
        return visibleKbIds;
    }

    private boolean visible(DocumentScopeFilter filter, WikiPageSourceRow row) {
        return switch (filter.mode()) {
            case ALL -> true;
            case DENY -> false;
            case SELF -> filter.userId() != null && filter.userId() == row.ownerUserId();
            case DEPT -> filter.deptId() != null && filter.deptId() == row.ownerDeptId();
            case DEPTS -> filter.deptIds().contains(row.ownerDeptId());
        };
    }
}
