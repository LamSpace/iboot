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

import java.util.List;

/**
 * Wiki 页面主张。
 *
 * <p>每条主张必须至少带一个来源分块定位，正文与索引内容均由通过校验的主张渲染。
 *
 * @param key     主张稳定标识
 * @param text    主张正文
 * @param sources 来源分块列表
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiClaim(String key, String text, List<WikiClaimSource> sources) {

    /**
     * 规范化来源列表。
     */
    public WikiClaim {
        sources = sources == null ? List.of() : List.copyOf(sources);
    }
}
