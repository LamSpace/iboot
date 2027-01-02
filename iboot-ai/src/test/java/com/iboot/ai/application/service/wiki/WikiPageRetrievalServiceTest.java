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
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.ElasticsearchTransport;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import com.iboot.ai.application.service.RetrievalUnavailableException;
import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiClaimSource;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageRevision;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.infrastructure.config.RagProperties;
import com.iboot.ai.infrastructure.config.WikiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.WikiRepository;
import com.iboot.ai.infrastructure.search.WikiIndexInitializer;
import com.iboot.ai.infrastructure.search.WikiPageDocument;
import com.iboot.ai.infrastructure.security.PermissionScope;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link WikiPageRetrievalService} 的集成测试。
 *
 * <p>使用 Testcontainers Elasticsearch 与 mock 仓储/权限，验证可见页面前置过滤、BM25 降级与 RRF 融合。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Testcontainers(disabledWithoutDocker = true)
class WikiPageRetrievalServiceTest {

    private static final int ES_PORT = 9200;

    private static final String INDEX = "iboot-wiki-page-test-retrieval";

    private static final PermissionScope SCOPE = new PermissionScope(1L, "tester", false, 5, 2L, List.of(),
            List.of(2L), List.of("ai:kb:query"), List.of());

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

    private static WikiProperties wikiProperties;

    private WikiAccessService accessService;

    private WikiRepository repository;

    private WikiContentCodec codec;

    private WikiPageRetrievalService service;

    /**
     * 初始化 ES 客户端与索引配置。
     */
    @BeforeAll
    static void setUpClient() {
        restClient = Rest5Client.builder(
                URI.create("http://" + ELASTICSEARCH.getHost() + ":" + ELASTICSEARCH.getMappedPort(ES_PORT)))
                .build();
        transport = new Rest5ClientTransport(restClient, new Jackson3JsonpMapper());
        client = new ElasticsearchClient(transport);
        wikiProperties = new WikiProperties();
        wikiProperties.setIndexName(INDEX);
        wikiProperties.setTopK(3);
        wikiProperties.setCandidateK(10);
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
     * 重建索引、写入样例页面并初始化 mock 仓储。
     *
     * @throws IOException 索引操作失败时抛出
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
        new WikiIndexInitializer(client, ragProperties, wikiProperties).ensureIndex();
        indexDocument(10L, 1L, "差旅标准", "研发部差旅住宿650元", new float[]{1, 0, 0, 0});
        indexDocument(11L, 1L, "年假规则", "研发部年假8天", new float[]{0, 1, 0, 0});
        indexDocument(12L, 2L, "差旅标准", "财务部差旅住宿580元", new float[]{1, 0, 0, 0});
        accessService = mock(WikiAccessService.class);
        repository = mock(WikiRepository.class);
        codec = new WikiContentCodec();
        when(accessService.visiblePublishedPageIds(SCOPE, null)).thenReturn(Set.of(10L, 11L));
        stubPage(10L, 1L, "差旅标准", 10L, "研发部差旅住宿650元");
        stubPage(11L, 1L, "年假规则", 10L, "研发部年假8天");
        stubPage(12L, 2L, "差旅标准", 10L, "财务部差旅住宿580元");
        service = new WikiPageRetrievalService(client, accessService, repository, codec, wikiProperties,
                new AiMetrics(new SimpleMeterRegistry(), "test-model"));
    }

    /**
     * 可见页面过滤对 BM25/kNN 均生效，不可见页面即使文本与向量最相关也不返回。
     */
    @Test
    void filtersInvisiblePagesBeforeSearchAndSupportsBm25Degrade() {
        List<WikiRetrievedPage> hybrid = service.search("差旅", null, SCOPE, new float[]{1, 0, 0, 0});
        assertThat(hybrid).extracting(page -> page.page().id()).contains(10L).doesNotContain(12L);
        assertThat(hybrid.getFirst().page().id()).isEqualTo(10L);

        List<WikiRetrievedPage> degraded = service.search("差旅", null, SCOPE, null);
        assertThat(degraded).extracting(page -> page.page().id()).containsExactly(10L);

        List<WikiRetrievedPage> semantic = service.search("请假", null, SCOPE, new float[]{0, 1, 0, 0});
        assertThat(semantic).extracting(page -> page.page().id()).contains(11L).doesNotContain(12L);
    }

    /**
     * 无可见页面时返回空；索引不可用时抛出 503 异常。
     */
    @Test
    void handlesEmptyVisiblePagesAndIndexFailure() throws IOException {
        WikiAccessService emptyAccess = mock(WikiAccessService.class);
        when(emptyAccess.visiblePublishedPageIds(SCOPE, null)).thenReturn(Set.of());
        WikiPageRetrievalService emptyService = new WikiPageRetrievalService(client, emptyAccess, repository, codec,
                wikiProperties, new AiMetrics(new SimpleMeterRegistry(), "test-model"));
        assertThat(emptyService.search("差旅", null, SCOPE, null)).isEmpty();

        client.indices().delete(d -> d.index(INDEX));
        assertThatThrownBy(() -> service.search("差旅", null, SCOPE, null))
                .isInstanceOf(RetrievalUnavailableException.class);
    }

    private void indexDocument(long pageId, long kbId, String title, String body, float[] vector) throws IOException {
        client.index(i -> i.index(INDEX).id(String.valueOf(pageId))
                .document(new WikiPageDocument(pageId, kbId, title, title, body, vector, 1,
                        "2027-01-02T00:00:00Z"))
                .refresh(Refresh.WaitFor));
    }

    private void stubPage(long pageId, long kbId, String title, long docId, String claimText) {
        WikiPage page = new WikiPage(pageId, kbId, "slug-" + pageId, title, WikiPageStatus.PUBLISHED, 1, 1, 1L,
                LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now());
        WikiClaim claim = new WikiClaim("claim-" + pageId, claimText,
                List.of(new WikiClaimSource(docId, 1L, 0, 1, "正文")));
        WikiPageRevision revision = new WikiPageRevision(1L, pageId, 1, title, title, claimText,
                codec.claimsToJson(List.of(claim)), "[]", "fake", "wiki-v1", 10, 5, null, null,
                LocalDateTime.now());
        when(repository.findPage(pageId)).thenReturn(Optional.of(page));
        when(repository.findRevision(pageId, 1)).thenReturn(Optional.of(revision));
    }
}
