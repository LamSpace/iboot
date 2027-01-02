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

/**
 * RAG 引用来源定位。
 *
 * <p>分块引用对应单个来源文档/分块；Wiki 页面引用列出全部主张来源文档/分块，便于逐条回溯。
 *
 * @param docId      来源文档 ID
 * @param chunkId    来源分块主键
 * @param chunkIndex 来源分块序号
 * @param pageNo     页码
 * @author iBoot Team
 * @since 1.0.0
 */
public record RagCitationSource(Long docId, Long chunkId, Integer chunkIndex, Integer pageNo) {
}
