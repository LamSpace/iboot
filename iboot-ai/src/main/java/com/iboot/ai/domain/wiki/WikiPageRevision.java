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
 * Wiki 页面不可变版本。
 *
 * <p>版本只追加不修改：正文由已校验主张渲染，主张与链接以 JSON 保存，供审阅、索引与回滚使用。
 *
 * @param id                      版本 ID
 * @param pageId                  页面 ID
 * @param revisionNo              版本序号
 * @param title                   版本标题
 * @param summary                 页面摘要
 * @param body                    渲染后的正文
 * @param claimsJson              结构化主张 JSON
 * @param linksJson               页面链接 JSON
 * @param model                   编译模型标识
 * @param promptVersion           编译提示词版本
 * @param promptTokens            编译输入 token
 * @param completionTokens        编译输出 token
 * @param rollbackFromRevisionId  回滚来源版本 ID
 * @param createdBy               创建人用户 ID
 * @param createTime              创建时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiPageRevision(long id, long pageId, int revisionNo, String title, String summary, String body,
                               String claimsJson, String linksJson, String model, String promptVersion,
                               int promptTokens, int completionTokens, Long rollbackFromRevisionId,
                               Long createdBy, LocalDateTime createTime) {
}
