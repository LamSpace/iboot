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
 * 已发布 Wiki 页面及其来源文档权限归属。
 *
 * <p>供权限交集计算使用：页面仅当其全部来源文档都对当前用户可见时才可召回。
 *
 * @param pageId       页面 ID
 * @param kbId         知识库 ID
 * @param docId        来源文档 ID
 * @param ownerUserId  来源文档所有者用户 ID
 * @param ownerDeptId  来源文档所有者部门 ID
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiPageSourceRow(long pageId, long kbId, long docId, long ownerUserId, long ownerDeptId) {
}
