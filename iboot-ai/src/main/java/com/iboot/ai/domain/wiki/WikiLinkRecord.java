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
 * Wiki 页面链接持久化记录。
 *
 * @param id           链接 ID
 * @param fromPageId   来源页面 ID
 * @param targetSlug   目标页面 slug
 * @param targetPageId 解析后的目标页面 ID；未解析时为空
 * @param relation     关系类型
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiLinkRecord(long id, long fromPageId, String targetSlug, Long targetPageId, String relation) {
}
