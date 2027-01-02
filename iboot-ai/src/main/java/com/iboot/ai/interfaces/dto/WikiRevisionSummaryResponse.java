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

import com.iboot.ai.domain.wiki.WikiPageRevision;

import java.time.LocalDateTime;

/**
 * Wiki 页面版本摘要响应。
 *
 * @param revisionNo             版本号
 * @param title                  标题
 * @param summary                摘要
 * @param body                   正文
 * @param model                  编译模型
 * @param promptVersion          提示词版本
 * @param promptTokens           输入 token
 * @param completionTokens       输出 token
 * @param rollbackFromRevisionId 回滚来源版本 ID
 * @param createdBy              创建人
 * @param createTime             创建时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiRevisionSummaryResponse(int revisionNo, String title, String summary, String body,
                                          String model, String promptVersion, int promptTokens,
                                          int completionTokens, Long rollbackFromRevisionId, Long createdBy,
                                          LocalDateTime createTime) {

    /**
     * 由领域版本转换。
     *
     * @param revision 页面版本
     * @return 版本摘要
     */
    public static WikiRevisionSummaryResponse from(WikiPageRevision revision) {
        return new WikiRevisionSummaryResponse(revision.revisionNo(), revision.title(), revision.summary(),
                revision.body(), revision.model(), revision.promptVersion(), revision.promptTokens(),
                revision.completionTokens(), revision.rollbackFromRevisionId(), revision.createdBy(),
                revision.createTime());
    }
}
