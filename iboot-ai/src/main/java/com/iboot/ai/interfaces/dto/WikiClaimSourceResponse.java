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

/**
 * Wiki 主张来源响应。
 *
 * @param docId       来源文档 ID
 * @param docTitle    来源文档标题
 * @param chunkId     来源分块主键
 * @param chunkIndex  来源分块序号
 * @param pageNo      页码
 * @param headingPath 标题/段落路径
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiClaimSourceResponse(long docId, String docTitle, long chunkId, int chunkIndex,
                                      Integer pageNo, String headingPath) {
}
