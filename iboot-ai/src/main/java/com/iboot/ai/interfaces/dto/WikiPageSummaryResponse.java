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

package com.iboot.ai.interfaces.dto;

import com.iboot.ai.domain.wiki.WikiPage;

import java.time.LocalDateTime;

/**
 * Wiki 页面摘要响应。
 *
 * @param id                  页面 ID
 * @param kbId                知识库 ID
 * @param slug               页面 slug
 * @param title               页面标题
 * @param status              页面状态
 * @param latestRevisionNo    最新版本号
 * @param publishedRevisionNo 已发布版本号
 * @param publishedBy         最近发布操作人
 * @param publishedAt         最近发布时间
 * @param updateTime          更新时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiPageSummaryResponse(long id, long kbId, String slug, String title, String status,
                                      int latestRevisionNo, Integer publishedRevisionNo, Long publishedBy,
                                      LocalDateTime publishedAt, LocalDateTime updateTime) {

    /**
     * 由领域页面转换。
     *
     * @param page 页面
     * @return 摘要响应
     */
    public static WikiPageSummaryResponse from(WikiPage page) {
        return new WikiPageSummaryResponse(page.id(), page.kbId(), page.slug(), page.title(),
                page.status().name(), page.latestRevisionNo(), page.publishedRevisionNo(), page.publishedBy(),
                page.publishedAt(), page.updateTime());
    }
}
