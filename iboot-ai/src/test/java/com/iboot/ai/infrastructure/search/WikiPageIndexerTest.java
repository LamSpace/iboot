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
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.ElasticsearchTransport;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import com.iboot.ai.application.service.ChunkEmbedder;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageRevision;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.infrastructure.config.RagProperties;
import com.iboot.ai.infrastructure.config.WikiProperties;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link WikiPageIndexer} 与 {@link WikiIndexInitializer} 的集成测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class WikiPageIndexerTest {

    private static final int ES_PORT = 9200;

    private static final String INDEX = "iboot-wiki-page-test-indexer";

    @Container
    static final GenericContainer<?> ELASTICSEARCH = new GenericContainer<>(
            "docker.elastic.co/elasticsearch/elasticsearch:9.2.3")
            .withExposedPorts(ES_PORT)
            .withEnv("discovery.type", "single-node")
            .withEnv("xpack.security.enabled", "false")
            .withEnv("xpack.security.enrollment.enabled", "false")
            .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
            .waitingFor(Wait.forHttp("/_cluster/health")
                    .forPort(ES_PORT)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    private static Rest5Client restClient;

    private static ElasticsearchTransport transport;

    private static ElasticsearchClient client;

    private WikiPageIndexer indexer;

    /**
     * 初始化 ES 客户端与索引器。
     */
    @BeforeAll
    static void setUpClient() {
        restClient = Rest5Client.builder(
                URI.create("http://" + ELASTICSEARCH.getHost() + ":" + ELASTICSEARCH.getMappedPort(ES_PORT)))
                .build();
        transport = new Rest5ClientTransport(restClient, new Jackson3JsonpMapper());
        client = new ElasticsearchClient(transport);
    }

    /**
     * 关闭 ES 客户端。
     *
     * @throws IOException 关闭失败时抛出
     */
    @AfterAll
    static void tearDownClient() throws IOException {
        if (transport != null) {
            transport.close();
        }
        if (restClient != null) {
            restClient.close();
        }
    }

    /**
     * 每个测试重建索引与 indexer。
     *
     * @throws IOException 索引重建失败时抛出
     */
    @BeforeEach
    void setUp() throws IOException {
        try {
            client.indices().delete(d -> d.index(INDEX));
        } catch (ElasticsearchException ignored) {
            // 首次运行时不存在
        }
        RagProperties ragProperties = new RagProperties();
        ragProperties.getEmbedding().setDimensions(4);
        WikiProperties wikiProperties = new WikiProperties();
        wikiProperties.setIndexName(INDEX);
        new WikiIndexInitializer(client, ragProperties, wikiProperties).ensureIndex();
        ChunkEmbedder embedder = mock(ChunkEmbedder.class);
        when(embedder.embed(anyList())).thenReturn(List.of(new float[]{0.1f, 0.2f, 0.3f, 0.4f}));
        indexer = new WikiPageIndexer(client, embedder, wikiProperties);
    }

    /**
     * 写入/重建幂等并按页面、知识库删除；索引字段可被读回。
     *
     * @throws IOException 查询失败时抛出
     */
    @Test
    void indexesReplacesAndDeletesPageDocuments() throws IOException {
        WikiPage page = page(10L, 2L, "差旅标准");
        WikiPageRevision revision = revision(10L, 1, "差旅标准", "摘要", "研发部住宿650元");
        indexer.indexPage(page, revision, List.of());
        assertThat(count()).isEqualTo(1);
        WikiPageDocument document = client.search(s -> s.index(INDEX)
                        .query(q -> q.term(t -> t.field("pageId").value(10L))), WikiPageDocument.class)
                .hits().hits().getFirst().source();
        assertThat(document).isNotNull();
        assertThat(document.kbId()).isEqualTo(2L);
        assertThat(document.publishedRevisionNo()).isEqualTo(1);

        indexer.indexPage(page(10L, 2L, "差旅标准更新"), revision(10L, 2, "差旅标准更新", "新摘要", "新正文"),
                List.of());
        assertThat(count()).isEqualTo(1);
        assertThat(client.search(s -> s.index(INDEX)
                        .query(q -> q.term(t -> t.field("pageId").value(10L))), WikiPageDocument.class)
                .hits().hits().getFirst().source().publishedRevisionNo()).isEqualTo(2);

        indexer.indexPage(page(11L, 3L, "其他"), revision(11L, 1, "其他", "摘要", "正文"), List.of());
        assertThat(count()).isEqualTo(2);
        indexer.deletePage(10L);
        indexer.deletePage(10L);
        assertThat(count()).isEqualTo(1);
        indexer.deleteByKb(3L);
        assertThat(count()).isZero();
    }

    private long count() throws IOException {
        return client.count(c -> c.index(INDEX)).count();
    }

    private WikiPage page(long id, long kbId, String title) {
        LocalDateTime now = LocalDateTime.now();
        return new WikiPage(id, kbId, "slug-" + id, title, WikiPageStatus.PUBLISHED, 1, 1, 1L, now, now, now);
    }

    private WikiPageRevision revision(long pageId, int revisionNo, String title, String summary, String body) {
        return new WikiPageRevision(1L, pageId, revisionNo, title, summary, body, "[]", "[]", "fake", "wiki-v1",
                10, 5, null, null, LocalDateTime.now());
    }
}
