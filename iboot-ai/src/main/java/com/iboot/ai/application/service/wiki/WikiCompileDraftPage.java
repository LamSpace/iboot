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

import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiPageLink;

import java.util.List;

/**
 * 模型编译输出中的单页草稿。
 *
 * @param slug    页面 slug
 * @param title   页面标题
 * @param summary 页面摘要
 * @param claims  已校验主张
 * @param links   链接草稿
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiCompileDraftPage(String slug, String title, String summary, List<WikiClaim> claims,
                                   List<WikiPageLink> links) {

    /**
     * 规范化列表字段。
     */
    public WikiCompileDraftPage {
        claims = claims == null ? List.of() : List.copyOf(claims);
        links = links == null ? List.of() : List.copyOf(links);
    }
}
