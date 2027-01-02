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

/**
 * 一次成功校验的编译执行结果。
 *
 * @param draft            已校验页面草稿
 * @param promptTokens     输入 token
 * @param completionTokens 输出 token
 * @param model            模型标识
 * @param promptVersion    提示词版本
 * @author iBoot Team
 * @since 1.0.0
 */
public record WikiCompileExecution(WikiCompileDraft draft, int promptTokens, int completionTokens,
                                   String model, String promptVersion) {
}
