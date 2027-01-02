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

/**
 * Wiki 页面状态。
 *
 * <p>只有 {@link #PUBLISHED} 页面会进入检索索引并参与问答；草稿需人工发布，来源文档变化后
 * 页面转为 {@link #STALE} 并立即退出检索。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public enum WikiPageStatus {
    /**
     * 草稿，尚未经过人工发布。
     */
    DRAFT,
    /**
     * 已发布，可被检索。
     */
    PUBLISHED,
    /**
     * 来源文档变化或删除导致内容陈旧，不可检索。
     */
    STALE
}
