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
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Wiki 增强检索编排器。
 *
 * <p>查询 Embedding 仅调用一次并在分块与 Wiki 分支间复用；原有分块检索仍走原 BM25 + kNN + RRF
 * 路径与排序规则，Wiki 页面作为额外召回源追加。Embedding 不可用时两路均降级为 BM25。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
@ConditionalOnProperty(prefix = "iboot.ai.wiki", name = "enabled", havingValue = "true")
public class WikiRetrievalOrchestrator {

    private final KnowledgeRetrievalService chunkRetrievalService;

    private final WikiPageRetrievalService wikiRetrievalService;

    private final ChunkEmbedder chunkEmbedder;

    /**
     * 创建编排器。
     *
     * @param chunkRetrievalService 原有分块检索服务
     * @param wikiRetrievalService  Wiki 页面检索服务
     * @param chunkEmbedder         查询向量化服务
     */
    public WikiRetrievalOrchestrator(KnowledgeRetrievalService chunkRetrievalService,
                                     WikiPageRetrievalService wikiRetrievalService,
                                     ChunkEmbedder chunkEmbedder) {
        this.chunkRetrievalService = chunkRetrievalService;
        this.wikiRetrievalService = wikiRetrievalService;
        this.chunkEmbedder = chunkEmbedder;
    }

    /**
     * 执行分块与 Wiki 页面联合检索。
     *
     * @param query      用户问题
     * @param selectedKb 显式选择的知识库
     * @param scope      当前用户权限范围
     * @return 联合检索结果
     */
    public CombinedRetrieval search(String query, Long selectedKb, PermissionScope scope) {
        if (query == null || query.isBlank()) {
            return new CombinedRetrieval(RetrievalResult.empty(), List.of(), false);
        }
        if (!chunkRetrievalService.hasAccessScope(selectedKb, scope)) {
            return new CombinedRetrieval(RetrievalResult.empty(), List.of(), false);
        }
        float[] queryVector = null;
        boolean degraded = false;
        try {
            queryVector = chunkEmbedder.embed(List.of(query)).getFirst();
        } catch (EmbeddingException e) {
            degraded = true;
        }
        RetrievalResult chunks = chunkRetrievalService.searchWithVector(query, selectedKb, scope, queryVector,
                degraded);
        List<WikiRetrievedPage> pages = wikiRetrievalService.search(query, selectedKb, scope, queryVector);
        return new CombinedRetrieval(chunks, pages, degraded || chunks.degraded());
    }
}
