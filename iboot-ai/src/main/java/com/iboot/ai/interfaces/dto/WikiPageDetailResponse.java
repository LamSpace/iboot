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

import java.util.List;

/**
 * Wiki 页面详情响应。
 *
 * @param page           页面摘要
 * @param latestRevision 最新版本摘要
 * @param body           最新正文
 * @param claims         最新主张与来源
 * @param outgoingLinks  已解析出链
 * @param backlinks      已解析反链
 * @param revisions      历史版本列表
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiPageDetailResponse(WikiPageSummaryResponse page, WikiRevisionSummaryResponse latestRevision,
                                     String body, List<WikiClaimResponse> claims,
                                     List<WikiLinkResponse> outgoingLinks, List<WikiBacklinkResponse> backlinks,
                                     List<WikiRevisionSummaryResponse> revisions) {

    /**
     * 规范化列表字段。
     */
    public WikiPageDetailResponse {
        claims = claims == null ? List.of() : List.copyOf(claims);
        outgoingLinks = outgoingLinks == null ? List.of() : List.copyOf(outgoingLinks);
        backlinks = backlinks == null ? List.of() : List.copyOf(backlinks);
        revisions = revisions == null ? List.of() : List.copyOf(revisions);
    }
}
