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

import com.iboot.ai.application.service.wiki.WikiCompilationService;
import com.iboot.ai.domain.knowledge.ChunkDraft;
import com.iboot.ai.domain.knowledge.DocumentStatus;
import com.iboot.ai.domain.knowledge.KnowledgeDocument;
import com.iboot.ai.domain.knowledge.KnowledgeStorage;
import com.iboot.ai.domain.knowledge.OcrParser;
import com.iboot.ai.domain.knowledge.ParsedBlock;
import com.iboot.ai.domain.knowledge.ParsedDocument;
import com.iboot.ai.domain.wiki.WikiCompileTrigger;
import com.iboot.ai.infrastructure.config.RagProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.ocr.OcrQuotaService;
import com.iboot.ai.infrastructure.ocr.PdfPageRenderer;
import com.iboot.ai.infrastructure.parsing.DocumentParserRegistry;
import com.iboot.ai.infrastructure.persistence.KnowledgeRepository;
import com.iboot.ai.infrastructure.search.KnowledgeChunkIndexer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 知识库入库生命周期与 Wiki 编译钩子的集成单元测试。
 *
 * <p>验证文档就绪、重建与删除以及知识库删除会转发到 Wiki 编译服务。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class KnowledgeIngestionWikiHookTest {

    private KnowledgeRepository repository;

    private KnowledgeStorage storage;

    private KnowledgeChunkIndexer indexer;

    private WikiCompilationService wikiService;

    private KnowledgeIngestionService service;

    private KnowledgeDocument document;

    /**
     * 初始化 mock 依赖与待处理文档。
     */
    @BeforeEach
    void setUp() {
        repository = mock(KnowledgeRepository.class);
        storage = mock(KnowledgeStorage.class);
        DocumentParserRegistry parserRegistry = mock(DocumentParserRegistry.class);
        ChunkSplitter chunkSplitter = mock(ChunkSplitter.class);
        ChunkEmbedder chunkEmbedder = mock(ChunkEmbedder.class);
        indexer = mock(KnowledgeChunkIndexer.class);
        PdfPageRenderer pageRenderer = mock(PdfPageRenderer.class);
        OcrParser ocrParser = mock(OcrParser.class);
        OcrQuotaService ocrQuota = mock(OcrQuotaService.class);
        wikiService = mock(WikiCompilationService.class);

        document = new KnowledgeDocument(5L, 1L, "doc.txt", "txt", 3L, "text/plain", "key", "hash",
                200L, 3L, DocumentStatus.PENDING, null, null, 0, 0, null, null, null);
        when(repository.findDocument(5L)).thenReturn(Optional.of(document));
        when(repository.findDocumentsByKb(1L)).thenReturn(List.of(document));
        when(storage.get("key")).thenReturn("文本".getBytes(StandardCharsets.UTF_8));
        when(parserRegistry.parse(eq("doc.txt"), any(byte[].class)))
                .thenReturn(new ParsedDocument(List.of(new ParsedBlock(null, null, "文本"))));
        when(chunkSplitter.split(any())).thenReturn(List.of(new ChunkDraft(0, null, null, "文本", 2)));
        when(chunkEmbedder.embed(anyList())).thenReturn(List.of(new float[]{1.0f}));

        RagProperties properties = new RagProperties();
        properties.getOcr().setEnabled(false);
        service = new KnowledgeIngestionService(repository, storage, parserRegistry, chunkSplitter,
                chunkEmbedder, indexer, pageRenderer, ocrParser, ocrQuota, properties,
                new AiMetrics(new SimpleMeterRegistry(), "test-model"), wikiService);
    }

    /**
     * 文档首次入库就绪后触发 DOCUMENT_READY 编译任务。
     */
    @Test
    void readyDocumentTriggersCompile() {
        service.process(5L);

        verify(repository).markReady(5L, 1);
        verify(wikiService).onDocumentReady(eq(document), eq(WikiCompileTrigger.DOCUMENT_READY));
    }

    /**
     * 重建请求标记页面陈旧，重建完成以 REINDEX 触发编译。
     */
    @Test
    void retryAndReindexTriggerStaleAndReindexCompile() {
        service.retry(5L);
        verify(repository).resetForRetry(5L);
        verify(wikiService).onDocumentReindexRequested(5L);

        service.process(5L);
        verify(wikiService).onDocumentReady(eq(document), eq(WikiCompileTrigger.REINDEX));
    }

    /**
     * 删除文档与知识库转发到 Wiki 编译服务。
     */
    @Test
    void deleteDocumentAndKnowledgeBasePropagateToWiki() {
        service.deleteDocument(5L);
        verify(repository).softDeleteDocument(5L);
        verify(indexer).deleteByDoc(5L);
        verify(wikiService).onDocumentDeleted(5L);

        service.deleteKnowledgeBase(1L);
        verify(indexer).deleteByKb(1L);
        verify(repository).softDeleteKnowledgeBase(1L);
        verify(wikiService).onKnowledgeBaseDeleted(1L);
    }
}
