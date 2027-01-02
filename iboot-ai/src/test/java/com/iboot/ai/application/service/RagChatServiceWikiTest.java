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

package com.iboot.ai.application.service;

import com.iboot.ai.application.service.wiki.CombinedRetrieval;
import com.iboot.ai.application.service.wiki.WikiRetrievalOrchestrator;
import com.iboot.ai.application.service.wiki.WikiRetrievedPage;
import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiClaimSource;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageRevision;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.security.PermissionScope;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Wiki 增强开启时 {@link RagChatService} 的统一上下文与引用测试。
 *
 * <p>验证分块与 Wiki 页面共享编号序列、引用携带来源与 Wiki 页面标识，以及双路无命中语义。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class RagChatServiceWikiTest {

    private final PermissionScope scope = new PermissionScope(1L, "tester", false, 5, 2L, List.of(),
            List.of(2L), List.of("ai:kb:query"), List.of());

    /**
     * 分块与 Wiki 页面共同进入提示词，引用包含类型与来源清单。
     */
    @Test
    void preparesUnifiedPromptAndCitations() {
        WikiRetrievalOrchestrator orchestrator = mock(WikiRetrievalOrchestrator.class);
        ChatApplicationService chatApplicationService = mock(ChatApplicationService.class);
        when(chatApplicationService.prepare(1L, null, "对比差旅")).thenReturn(
                new ChatApplicationService.PreparedChat(1L, "conv-1", "对比差旅"));
        WikiRetrievedPage wikiPage = wikiPage();
        when(orchestrator.search("对比差旅", 1L, scope)).thenReturn(new CombinedRetrieval(
                new RetrievalResult(List.of(new RetrievedChunk("10:0", 1L, 10L, "研发部差旅标准", null,
                        "研发部住宿650元", 1, 0, 1.0)), false, "hybrid"),
                List.of(wikiPage), false));
        RagChatService service = service(orchestrator, chatApplicationService);

        RagPreparation preparation = service.prepare(1L, null, "对比差旅", 1L, scope);

        assertThat(preparation.noHit()).isFalse();
        assertThat(preparation.systemPrompt()).contains("[1]").contains("[2]").contains("Wiki 知识页")
                .contains("差旅标准");
        assertThat(preparation.citations()).hasSize(2);
        RagCitation chunkCitation = preparation.citations().get(0);
        assertThat(chunkCitation.type()).isEqualTo("chunk");
        assertThat(chunkCitation.sources()).hasSize(1);
        RagCitation wikiCitation = preparation.citations().get(1);
        assertThat(wikiCitation.index()).isEqualTo(2);
        assertThat(wikiCitation.type()).isEqualTo("wiki");
        assertThat(wikiCitation.wikiPageId()).isEqualTo(20L);
        assertThat(wikiCitation.docId()).isNull();
        assertThat(wikiCitation.sources()).hasSize(2);
        assertThat(wikiCitation.sources()).extracting(RagCitationSource::docId).containsExactly(10L, 11L);
    }

    /**
     * 分块与 Wiki 页面均为空时双路无命中。
     */
    @Test
    void noHitWhenBothBranchesEmpty() {
        WikiRetrievalOrchestrator orchestrator = mock(WikiRetrievalOrchestrator.class);
        ChatApplicationService chatApplicationService = mock(ChatApplicationService.class);
        when(chatApplicationService.prepare(1L, null, "无命中")).thenReturn(
                new ChatApplicationService.PreparedChat(1L, "conv-1", "无命中"));
        when(orchestrator.search("无命中", null, scope)).thenReturn(
                new CombinedRetrieval(RetrievalResult.empty(), List.of(), false));
        RagChatService service = service(orchestrator, chatApplicationService);

        RagPreparation preparation = service.prepare(1L, null, "无命中", null, scope);

        assertThat(preparation.noHit()).isTrue();
        assertThat(preparation.citations()).isEmpty();
    }

    @SuppressWarnings("unchecked")
    private RagChatService service(WikiRetrievalOrchestrator orchestrator,
                                   ChatApplicationService chatApplicationService) {
        ObjectProvider<WikiRetrievalOrchestrator> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(orchestrator);
        return new RagChatService(mock(KnowledgeRetrievalService.class), new RagPromptBuilder(),
                chatApplicationService, mock(ChatClient.class),
                new AiMetrics(new SimpleMeterRegistry(), "test-model"), "test-model", provider);
    }

    private WikiRetrievedPage wikiPage() {
        LocalDateTime now = LocalDateTime.now();
        WikiPage page = new WikiPage(20L, 1L, "travel", "差旅标准", WikiPageStatus.PUBLISHED, 1, 1, 1L,
                now, now, now);
        WikiClaim claim = new WikiClaim("claim-1", "研发部住宿650元，财务部住宿580元",
                List.of(new WikiClaimSource(10L, 1L, 0, 1, "正文"),
                        new WikiClaimSource(11L, 2L, 0, 1, "正文")));
        WikiPageRevision revision = new WikiPageRevision(1L, 20L, 1, "差旅标准", "摘要",
                "## 研发部差旅标准\n- 研发部住宿650元\n## 财务部差旅标准\n- 财务部住宿580元",
                "[]", "[]", "fake", "wiki-v1", 10, 5, null, null, now);
        return new WikiRetrievedPage(page, revision, List.of(claim), 0.03);
    }
}
