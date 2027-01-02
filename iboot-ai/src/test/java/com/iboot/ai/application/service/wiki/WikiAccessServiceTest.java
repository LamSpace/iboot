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
import com.iboot.ai.domain.knowledge.KnowledgeBaseSummary;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageSourceRow;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.infrastructure.persistence.KnowledgeRepository;
import com.iboot.ai.infrastructure.persistence.WikiRepository;
import com.iboot.ai.infrastructure.security.PermissionScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link WikiAccessService} 的单元测试。
 *
 * <p>验证页面可见性取全部来源文档权限交集、零来源与失败关闭场景。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class WikiAccessServiceTest {

    private WikiAccessService service;

    /**
     * 初始化 mocks：公开知识库 1，多来源页面 1 含两个部门与两个用户，页面 2 仅一个来源。
     */
    @BeforeEach
    void setUp() {
        WikiRepository wikiRepository = mock(WikiRepository.class);
        KnowledgeRepository knowledgeRepository = mock(KnowledgeRepository.class);
        when(knowledgeRepository.findKnowledgeBaseSummaries()).thenReturn(List.of(
                new KnowledgeBaseSummary(1L, 1, 1L, 1L, List.of())));
        when(wikiRepository.findPublishedPageSources()).thenReturn(List.of(
                new WikiPageSourceRow(1L, 1L, 10L, 101L, 2L),
                new WikiPageSourceRow(1L, 1L, 11L, 102L, 3L),
                new WikiPageSourceRow(2L, 1L, 12L, 101L, 2L)));
        when(wikiRepository.findPageSourceRows(1L)).thenReturn(List.of(
                new WikiPageSourceRow(1L, 1L, 10L, 101L, 2L),
                new WikiPageSourceRow(1L, 1L, 11L, 102L, 3L)));
        when(wikiRepository.findPageSourceRows(2L)).thenReturn(List.of(
                new WikiPageSourceRow(2L, 1L, 12L, 101L, 2L)));
        when(wikiRepository.findPageSourceRows(3L)).thenReturn(List.of());
        when(wikiRepository.findPageSourceRows(4L)).thenReturn(List.of(
                new WikiPageSourceRow(4L, 1L, 99L, 0L, 0L)));
        service = new WikiAccessService(wikiRepository, knowledgeRepository, new KnowledgeAccessService());
    }

    /**
     * 不同数据范围下多来源页面仅在全部来源可见时可见。
     */
    @Test
    void intersectsAllSourceDocumentPermissions() {
        PermissionScope all = scope(1L, true, 1, 2L, List.of());
        assertThat(service.visiblePublishedPageIds(all, 1L)).containsExactlyInAnyOrder(1L, 2L);

        PermissionScope dept2 = scope(2L, false, 3, 2L, List.of());
        assertThat(service.visiblePublishedPageIds(dept2, 1L)).containsExactly(2L);

        PermissionScope self101 = scope(101L, false, 5, 2L, List.of());
        assertThat(service.visiblePublishedPageIds(self101, 1L)).containsExactly(2L);

        PermissionScope customDepts = scope(3L, false, 2, 2L, List.of(2L, 3L));
        assertThat(service.visiblePublishedPageIds(customDepts, 1L)).containsExactlyInAnyOrder(1L, 2L);

        PermissionScope deny = new PermissionScope(4L, "deny", false, 2, 2L, List.of(), List.of(),
                List.of("ai:kb:query"), List.of());
        assertThat(service.visiblePublishedPageIds(deny, null)).isEmpty();
    }

    /**
     * 权限范围缺失抛错、显式选择不可见知识库返回拒绝。
     */
    @Test
    void failsClosedOnMissingScopeOrHiddenKnowledgeBase() {
        assertThatThrownBy(() -> service.visiblePublishedPageIds(null, 1L))
                .isInstanceOf(RetrievalUnavailableException.class);
        PermissionScope dept2 = scope(2L, false, 3, 2L, List.of());
        assertThatThrownBy(() -> service.visiblePublishedPageIds(dept2, 99L))
                .isInstanceOf(KnowledgeAccessDeniedException.class);
    }

    /**
     * 审阅读取同样要求全部来源可见，零来源或缺失归属仅超级管理员可读。
     */
    @Test
    void reviewVisibilityRequiresAllSourcesExceptSuperAdmin() {
        WikiPage page1 = page(1L);
        WikiPage page3 = page(3L);
        WikiPage page4 = page(4L);
        PermissionScope dept2 = scope(2L, false, 3, 2L, List.of());
        PermissionScope all = scope(1L, true, 1, 2L, List.of());

        assertThat(service.canReviewPage(page1, all)).isTrue();
        assertThat(service.canReviewPage(page1, dept2)).isFalse();
        assertThat(service.canReviewPage(page3, dept2)).isFalse();
        assertThat(service.canReviewPage(page3, all)).isTrue();
        assertThat(service.canReviewPage(page4, dept2)).isFalse();
    }

    private WikiPage page(long id) {
        return new WikiPage(id, 1L, "p" + id, "页面" + id, WikiPageStatus.DRAFT, 1, null, null, null,
                null, null);
    }

    private PermissionScope scope(long userId, boolean superAdmin, int dataScope, long deptId,
                                  List<Long> visibleDeptIds) {
        return new PermissionScope(userId, "u" + userId, superAdmin, dataScope, deptId, visibleDeptIds,
                List.of(), List.of("ai:kb:query"), List.of());
    }
}
