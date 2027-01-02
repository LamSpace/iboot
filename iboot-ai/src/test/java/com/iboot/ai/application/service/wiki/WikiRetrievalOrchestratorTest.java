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

import com.iboot.ai.application.service.ChunkEmbedder;
import com.iboot.ai.application.service.EmbeddingException;
import com.iboot.ai.application.service.KnowledgeRetrievalService;
import com.iboot.ai.application.service.RetrievalResult;
import com.iboot.ai.infrastructure.security.PermissionScope;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link WikiRetrievalOrchestrator} 的单元测试。
 *
 * <p>验证查询 Embedding 复用一次、降级传递与无权限范围时不调用模型。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class WikiRetrievalOrchestratorTest {

    private final PermissionScope scope = new PermissionScope(1L, "tester", false, 5, 2L, List.of(),
            List.of(2L), List.of("ai:kb:query"), List.of());

    /**
     * 分块与 Wiki 分支复用同一查询向量。
     */
    @Test
    void reusesSingleQueryVectorForBothBranches() {
        KnowledgeRetrievalService chunkService = mock(KnowledgeRetrievalService.class);
        WikiPageRetrievalService wikiService = mock(WikiPageRetrievalService.class);
        ChunkEmbedder embedder = mock(ChunkEmbedder.class);
        float[] vector = {0.1f, 0.2f};
        when(chunkService.hasAccessScope(1L, scope)).thenReturn(true);
        when(embedder.embed(anyList())).thenReturn(List.of(vector));
        when(chunkService.searchWithVector("问题", 1L, scope, vector, false))
                .thenReturn(new RetrievalResult(List.of(), false, "hybrid"));
        when(wikiService.search("问题", 1L, scope, vector)).thenReturn(List.of());
        WikiRetrievalOrchestrator orchestrator = new WikiRetrievalOrchestrator(chunkService, wikiService, embedder);

        CombinedRetrieval result = orchestrator.search("问题", 1L, scope);

        assertThat(result.degraded()).isFalse();
        verify(chunkService).searchWithVector("问题", 1L, scope, vector, false);
        verify(wikiService).search("问题", 1L, scope, vector);
    }

    /**
     * Embedding 不可用时两路都收到空向量并标记降级。
     */
    @Test
    void propagatesEmbeddingFailureAsDegraded() {
        KnowledgeRetrievalService chunkService = mock(KnowledgeRetrievalService.class);
        WikiPageRetrievalService wikiService = mock(WikiPageRetrievalService.class);
        ChunkEmbedder embedder = mock(ChunkEmbedder.class);
        when(chunkService.hasAccessScope(1L, scope)).thenReturn(true);
        when(embedder.embed(anyList())).thenThrow(new EmbeddingException("EMBEDDING_FAILED", "不可用"));
        when(chunkService.searchWithVector(eq("问题"), eq(1L), eq(scope), isNull(), eq(true)))
                .thenReturn(new RetrievalResult(List.of(), true, "bm25"));
        when(wikiService.search("问题", 1L, scope, null)).thenReturn(List.of());
        WikiRetrievalOrchestrator orchestrator = new WikiRetrievalOrchestrator(chunkService, wikiService, embedder);

        CombinedRetrieval result = orchestrator.search("问题", 1L, scope);

        assertThat(result.degraded()).isTrue();
        verify(wikiService).search("问题", 1L, scope, null);
    }

    /**
     * 无可见权限范围时返回空且不调用 Embedding。
     */
    @Test
    void skipsEmbeddingWhenNoAccessScope() {
        KnowledgeRetrievalService chunkService = mock(KnowledgeRetrievalService.class);
        WikiPageRetrievalService wikiService = mock(WikiPageRetrievalService.class);
        ChunkEmbedder embedder = mock(ChunkEmbedder.class);
        when(chunkService.hasAccessScope(1L, scope)).thenReturn(false);
        WikiRetrievalOrchestrator orchestrator = new WikiRetrievalOrchestrator(chunkService, wikiService, embedder);

        CombinedRetrieval result = orchestrator.search("问题", 1L, scope);

        assertThat(result.degraded()).isFalse();
        assertThat(result.chunks().chunks()).isEmpty();
        assertThat(result.wikiPages()).isEmpty();
        verify(embedder, never()).embed(anyList());
        verify(wikiService, never()).search("问题", 1L, scope, null);
    }
}
