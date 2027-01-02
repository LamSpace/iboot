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

import java.util.List;

/**
 * 单篇文档编译输出草稿。
 *
 * @param pages 页面草稿列表
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiCompileDraft(List<WikiCompileDraftPage> pages) {

    /**
     * 规范化页面列表。
     */
    public WikiCompileDraft {
        pages = pages == null ? List.of() : List.copyOf(pages);
    }
}
