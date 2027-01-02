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

import java.time.LocalDateTime;

/**
 * Wiki 文档级编译任务。
 *
 * @param id               任务 ID
 * @param kbId             知识库 ID
 * @param docId            文档 ID
 * @param triggerType      触发来源
 * @param status           任务状态
 * @param attempts         已尝试次数
 * @param nextAttemptAt    下次重试时间
 * @param errorCode        失败原因码
 * @param errorMessage     失败说明
 * @param promptTokens     编译输入 token
 * @param completionTokens 编译输出 token
 * @param createTime       创建时间
 * @param updateTime       更新时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiCompileJob(long id, long kbId, long docId, String triggerType, WikiCompileJobStatus status,
                             int attempts, LocalDateTime nextAttemptAt, String errorCode, String errorMessage,
                             int promptTokens, int completionTokens, LocalDateTime createTime,
                             LocalDateTime updateTime) {
}
