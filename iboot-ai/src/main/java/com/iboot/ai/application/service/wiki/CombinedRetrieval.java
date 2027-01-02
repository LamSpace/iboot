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

import com.iboot.ai.application.service.RetrievalResult;

import java.util.List;

/**
 * 分块与 Wiki 页面联合检索结果。
 *
 * @param chunks    原有分块检索结果
 * @param wikiPages 召回的 Wiki 页面
 * @param degraded  是否处于 Embedding 降级
 * @author iBoot Team
 * @since 1.0.0
 */
public record CombinedRetrieval(RetrievalResult chunks, List<WikiRetrievedPage> wikiPages, boolean degraded) {

    /**
     * 规范化页面列表。
     */
    public CombinedRetrieval {
        wikiPages = wikiPages == null ? List.of() : List.copyOf(wikiPages);
    }
}
