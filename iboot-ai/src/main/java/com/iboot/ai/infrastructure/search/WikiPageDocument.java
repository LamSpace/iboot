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

/**
 * Wiki 页面检索索引文档。
 *
 * <p>索引仅作为可重建的检索副本，页面状态与权限以 MySQL 为准。
 *
 * @param pageId              页面 ID
 * @param kbId                知识库 ID
 * @param title               页面标题
 * @param summary             页面摘要
 * @param body                页面正文
 * @param embedding           页面内容向量
 * @param publishedRevisionNo 已发布版本号
 * @param updatedAt           更新时间（ISO-8601）
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiPageDocument(long pageId, long kbId, String title, String summary, String body,
                               float[] embedding, int publishedRevisionNo, String updatedAt) {
}
