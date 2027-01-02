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

package com.iboot.ai.infrastructure.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.mapping.DenseVectorSimilarity;
import com.iboot.ai.infrastructure.config.RagProperties;
import com.iboot.ai.infrastructure.config.WikiProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Wiki 页面索引初始化器。
 *
 * <p>启动时幂等创建 Wiki 独立索引与 mapping；Elasticsearch 不可用时仅记录警告，不阻止服务启动。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@ConditionalOnProperty(prefix = "iboot.ai.wiki", name = "enabled", havingValue = "true")
public class WikiIndexInitializer {

    private static final Logger log = LoggerFactory.getLogger(WikiIndexInitializer.class);

    private final ElasticsearchClient client;

    private final RagProperties ragProperties;

    private final WikiProperties wikiProperties;

    /**
     * 创建初始化器。
     *
     * @param client         ES 客户端
     * @param ragProperties  RAG 配置（Embedding 维度）
     * @param wikiProperties Wiki 配置（索引名）
     */
    public WikiIndexInitializer(ElasticsearchClient client, RagProperties ragProperties,
                                WikiProperties wikiProperties) {
        this.client = client;
        this.ragProperties = ragProperties;
        this.wikiProperties = wikiProperties;
    }

    /**
     * 启动时幂等创建索引。
     */
    @PostConstruct
    public void initialize() {
        try {
            ensureIndex();
        } catch (Exception e) {
            log.warn("Wiki 索引初始化失败，将在首次使用时重试：{}", e.getMessage());
        }
    }

    /**
     * 幂等创建 Wiki 索引与 mapping。
     *
     * @throws java.io.IOException 与 Elasticsearch 通信失败时抛出
     */
    public void ensureIndex() throws java.io.IOException {
        String indexName = wikiProperties.getIndexName();
        if (client.indices().exists(e -> e.index(indexName)).value()) {
            return;
        }
        try {
            client.indices().create(c -> c.index(indexName).mappings(m -> m
                    .properties("pageId", p -> p.long_(l -> l))
                    .properties("kbId", p -> p.long_(l -> l))
                    .properties("title", p -> p.text(t -> t.analyzer("cjk")))
                    .properties("summary", p -> p.text(t -> t.analyzer("cjk")))
                    .properties("body", p -> p.text(t -> t.analyzer("cjk")))
                    .properties("embedding", p -> p.denseVector(d -> d
                            .dims(ragProperties.getEmbedding().getDimensions())
                            .similarity(DenseVectorSimilarity.Cosine)))
                    .properties("publishedRevisionNo", p -> p.integer(i -> i))
                    .properties("updatedAt", p -> p.date(d -> d))));
            log.info("Wiki 索引已创建：{}", indexName);
        } catch (ElasticsearchException e) {
            if (e.getMessage() == null || !e.getMessage().contains("resource_already_exists_exception")) {
                throw e;
            }
        }
    }
}
