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

import java.util.List;

/**
 * 回答引用。
 *
 * <p>分块引用保持原有字段与含义；Wiki 页面引用使用相同编号序列，并通过 {@code type} 与
 * {@code wikiPageId} 标识页面，{@code sources} 列出可回溯的来源文档/分块。
 *
 * @param index       引用编号，从 1 开始
 * @param kbId        知识库 ID
 * @param docId       文档 ID；Wiki 引用时为空
 * @param docTitle    文档标题或 Wiki 页面标题
 * @param pageNo      页码
 * @param chunkIndex  分块序号
 * @param snippet     片段
 * @param type        引用类型：chunk 或 wiki
 * @param wikiPageId  Wiki 页面 ID
 * @param sources     来源文档/分块列表
 * @author iBoot Team
 * @since 1.0.0
 */
public record RagCitation(int index, Long kbId, Long docId, String docTitle, Integer pageNo, Integer chunkIndex,
                          String snippet, String type, Long wikiPageId, List<RagCitationSource> sources) {

    /**
     * 规范化引用字段。
     */
    public RagCitation {
        type = type == null || type.isBlank() ? "chunk" : type;
        sources = sources == null ? List.of() : List.copyOf(sources);
    }

    /**
     * 兼容既有分块引用构造。
     *
     * @param index      引用编号
     * @param kbId       知识库 ID
     * @param docId      文档 ID
     * @param docTitle   文档标题
     * @param pageNo     页码
     * @param chunkIndex 分块序号
     * @param snippet    片段
     */
    public RagCitation(int index, Long kbId, Long docId, String docTitle, Integer pageNo, Integer chunkIndex,
                       String snippet) {
        this(index, kbId, docId, docTitle, pageNo, chunkIndex, snippet, "chunk", null,
                docId == null ? List.of() : List.of(new RagCitationSource(docId, null, chunkIndex, pageNo)));
    }
}
