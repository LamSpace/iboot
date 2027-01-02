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
import co.elastic.clients.elasticsearch._types.Refresh;
import com.iboot.ai.application.service.ChunkEmbedder;
import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageRevision;
import com.iboot.ai.infrastructure.config.WikiProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

/**
 * Wiki 页面 ES 索引器。
 *
 * <p>发布/回滚时整体替换页面文档，陈旧或删除时移除；页面检索副本可随时从 MySQL 重建。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@ConditionalOnProperty(prefix = "iboot.ai.wiki", name = "enabled", havingValue = "true")
public class WikiPageIndexer {

    private static final int MAX_EMBED_CHARS = 6000;

    private final ElasticsearchClient client;

    private final ChunkEmbedder embedder;

    private final WikiProperties properties;

    /**
     * 创建索引器。
     *
     * @param client     ES 客户端
     * @param embedder   向量化服务
     * @param properties Wiki 配置
     */
    public WikiPageIndexer(ElasticsearchClient client, ChunkEmbedder embedder, WikiProperties properties) {
        this.client = client;
        this.embedder = embedder;
        this.properties = properties;
    }

    /**
     * 写入或整体替换页面索引文档。
     *
     * @param page     页面
     * @param revision 发布版本
     * @param claims   已校验主张
     */
    public void indexPage(WikiPage page, WikiPageRevision revision, List<WikiClaim> claims) {
        String summary = revision.summary() == null ? "" : revision.summary();
        String body = revision.body() == null ? "" : revision.body();
        String embedText = page.title() + "\n" + summary + "\n" + body;
        if (embedText.length() > MAX_EMBED_CHARS) {
            embedText = embedText.substring(0, MAX_EMBED_CHARS);
        }
        float[] vector = embedder.embed(List.of(embedText)).getFirst();
        WikiPageDocument document = new WikiPageDocument(page.id(), page.kbId(), page.title(), summary, body,
                vector, revision.revisionNo(), Instant.now().toString());
        try {
            client.index(i -> i.index(properties.getIndexName())
                    .id(String.valueOf(page.id()))
                    .document(document)
                    .refresh(Refresh.WaitFor));
        } catch (IOException | RuntimeException e) {
            throw new IndexException("WIKI_INDEX_FAILED", "Wiki 页面索引写入失败", e);
        }
    }

    /**
     * 删除页面索引文档；不存在时忽略。
     *
     * @param pageId 页面 ID
     */
    public void deletePage(long pageId) {
        try {
            client.delete(d -> d.index(properties.getIndexName()).id(String.valueOf(pageId)).refresh(Refresh.WaitFor));
        } catch (ElasticsearchException e) {
            if (e.getMessage() == null || !e.getMessage().contains("not_found")) {
                throw new IndexException("WIKI_INDEX_FAILED", "删除 Wiki 页面索引失败", e);
            }
        } catch (IOException | RuntimeException e) {
            throw new IndexException("WIKI_INDEX_FAILED", "删除 Wiki 页面索引失败", e);
        }
    }

    /**
     * 删除知识库下全部 Wiki 页面索引文档。
     *
     * @param kbId 知识库 ID
     */
    public void deleteByKb(long kbId) {
        try {
            client.deleteByQuery(q -> q.index(properties.getIndexName())
                    .query(query -> query.term(t -> t.field("kbId").value(kbId)))
                    .refresh(true));
        } catch (IOException | RuntimeException e) {
            throw new IndexException("WIKI_INDEX_FAILED", "删除知识库 Wiki 索引失败", e);
        }
    }
}
