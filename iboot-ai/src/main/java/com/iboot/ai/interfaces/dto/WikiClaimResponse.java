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
 * Wiki 页面主张响应。
 *
 * @param key     主张标识
 * @param text    主张正文
 * @param sources 来源列表
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiClaimResponse(String key, String text, List<WikiClaimSourceResponse> sources) {

    /**
     * 规范化来源列表。
     */
    public WikiClaimResponse {
        sources = sources == null ? List.of() : List.copyOf(sources);
    }
}
