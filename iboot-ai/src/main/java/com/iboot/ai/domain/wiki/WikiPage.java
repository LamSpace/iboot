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

package com.iboot.ai.domain.wiki;

import java.time.LocalDateTime;

/**
 * Wiki 页面实体。
 *
 * <p>页面身份由知识库与 slug 确定；正文保存在不可变版本中，页面本身只维护当前状态与发布指针。
 *
 * @param id                   页面 ID
 * @param kbId                 知识库 ID
 * @param slug                 页面 slug
 * @param title                页面标题
 * @param status               页面状态
 * @param latestRevisionNo     最新版本号
 * @param publishedRevisionNo  当前已发布版本号；未发布时为空
 * @param publishedBy          最近发布/回滚操作人
 * @param publishedAt          最近发布时间
 * @param createTime           创建时间
 * @param updateTime           更新时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiPage(long id, long kbId, String slug, String title, WikiPageStatus status,
                       int latestRevisionNo, Integer publishedRevisionNo, Long publishedBy,
                       LocalDateTime publishedAt, LocalDateTime createTime, LocalDateTime updateTime) {
}
