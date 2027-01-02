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

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import com.iboot.ai.application.service.RetrievalUnavailableException;
import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageRevision;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.infrastructure.config.WikiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.WikiRepository;
import com.iboot.ai.infrastructure.search.WikiPageDocument;
import com.iboot.ai.infrastructure.security.PermissionScope;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Wiki 页面检索服务。
 *
 * <p>查询前先由 {@link WikiAccessService} 计算可见已发布页面 ID 集合，再在独立 Wiki 索引内执行
 * BM25 + kNN + 应用层 RRF，取 Top-K 页面并从 MySQL 权威版本加载主张。Embedding 不可用时仅有
 * 调用方传入空向量按 BM25 降级；索引不可用时返回可辨识 503 错误。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
@ConditionalOnProperty(prefix = "iboot.ai.wiki", name = "enabled", havingValue = "true")
public class WikiPageRetrievalService {

    private final ElasticsearchClient client;

    private final WikiAccessService accessService;

    private final WikiRepository repository;

    private final WikiContentCodec codec;

    private final WikiProperties properties;

    private final AiMetrics metrics;

    /**
     * 创建 Wiki 页面检索服务。
     *
     * @param client        ES 客户端
     * @param accessService 权限交集服务
     * @param repository    Wiki 仓储
     * @param codec         内容编解码器
     * @param properties    Wiki 配置
     * @param metrics       指标
     */
    public WikiPageRetrievalService(ElasticsearchClient client, WikiAccessService accessService,
                                    WikiRepository repository, WikiContentCodec codec, WikiProperties properties,
                                    AiMetrics metrics) {
        this.client = client;
        this.accessService = accessService;
        this.repository = repository;
        this.codec = codec;
        this.properties = properties;
        this.metrics = metrics;
    }

    /**
     * 检索当前用户可见的已发布 Wiki 页面。
     *
     * @param query       用户问题
     * @param selectedKb  显式选择的知识库；为空时检索全部可见知识库
     * @param scope       当前用户权限范围
     * @param queryVector 已计算的查询向量；为空表示降级为 BM25
     * @return 按融合分数排序的 Wiki 页面
     */
    public List<WikiRetrievedPage> search(String query, Long selectedKb, PermissionScope scope,
                                          float[] queryVector) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        Set<Long> visiblePageIds = accessService.visiblePublishedPageIds(scope, selectedKb);
        if (visiblePageIds.isEmpty()) {
            metrics.wikiQuery("no_hit");
            return List.of();
        }
        List<FieldValue> pageTerms = visiblePageIds.stream().map(FieldValue::of).toList();
        List<Query> filters = List.of(Query.of(q -> q.terms(t -> t.field("pageId").terms(tv -> tv.value(pageTerms)))));
        Query bm25 = Query.of(q -> q.multiMatch(mm -> mm.query(query)
                .fields("title^2", "summary^1.5", "body")));
        try {
            SearchResponse<WikiPageDocument> bm25Response = client.search(s -> s
                    .index(properties.getIndexName())
                    .query(q -> q.bool(b -> b.must(bm25).filter(filters)))
                    .size(properties.getCandidateK()), WikiPageDocument.class);
            SearchResponse<WikiPageDocument> knnResponse = null;
            if (queryVector != null && queryVector.length > 0) {
                List<Float> vector = new ArrayList<>(queryVector.length);
                for (float value : queryVector) {
                    vector.add(value);
                }
                knnResponse = client.search(s -> s
                        .index(properties.getIndexName())
                        .knn(k -> k.field("embedding")
                                .queryVector(vector)
                                .k(properties.getCandidateK())
                                .numCandidates(Math.max(properties.getCandidateK() * 5, 100))
                                .filter(filters))
                        .size(properties.getCandidateK()), WikiPageDocument.class);
            }
            Map<Long, Double> ranked = rank(bm25Response, knnResponse);
            List<WikiRetrievedPage> pages = loadPages(ranked);
            metrics.wikiQuery(pages.isEmpty() ? "no_hit" : "success");
            return pages;
        } catch (IOException | RuntimeException e) {
            metrics.wikiQuery("error");
            throw new RetrievalUnavailableException("知识库检索不可用", e);
        }
    }

    private Map<Long, Double> rank(SearchResponse<WikiPageDocument> bm25Response,
                                   SearchResponse<WikiPageDocument> knnResponse) {
        Map<Long, Double> scores = new LinkedHashMap<>();
        addRanks(bm25Response, scores);
        if (knnResponse != null) {
            addRanks(knnResponse, scores);
        }
        Map<Long, Double> ranked = new LinkedHashMap<>();
        scores.entrySet().stream()
                .sorted(Map.Entry.<Long, Double>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(properties.getTopK())
                .forEach(entry -> ranked.put(entry.getKey(), entry.getValue()));
        return ranked;
    }

    private void addRanks(SearchResponse<WikiPageDocument> response, Map<Long, Double> scores) {
        if (response == null) {
            return;
        }
        List<Hit<WikiPageDocument>> hits = response.hits().hits();
        int window = Math.min(hits.size(), properties.getCandidateK());
        for (int i = 0; i < window; i++) {
            WikiPageDocument source = hits.get(i).source();
            if (source == null || source.pageId() <= 0) {
                continue;
            }
            scores.merge(source.pageId(), 1.0 / (properties.getRankConstant() + i + 1), Double::sum);
        }
    }

    private List<WikiRetrievedPage> loadPages(Map<Long, Double> ranked) {
        List<WikiRetrievedPage> pages = new ArrayList<>();
        for (Map.Entry<Long, Double> entry : ranked.entrySet()) {
            Long pageId = entry.getKey();
            WikiPage page = repository.findPage(pageId).orElse(null);
            if (page == null || page.status() != WikiPageStatus.PUBLISHED || page.publishedRevisionNo() == null) {
                continue;
            }
            WikiPageRevision revision = repository.findRevision(pageId, page.publishedRevisionNo()).orElse(null);
            if (revision == null) {
                continue;
            }
            List<WikiClaim> claims = codec.claimsFromJson(revision.claimsJson());
            pages.add(new WikiRetrievedPage(page, revision, claims, entry.getValue()));
        }
        return pages;
    }
}
