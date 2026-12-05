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

import com.iboot.ai.domain.skill.SkillVisibility;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 技能创建或编辑请求。
 *
 * <p>只接收单文件 SKILL.md 全文；名称与描述由服务端从 frontmatter 解析。可见性只在创建时生效，
 * 编辑不会改变既有技能的可见性。
 *
 * @param content    SKILL.md 全文
 * @param visibility 可见性
 * @author iBoot Team
 * @since 1.0.0
 */
public record SkillRequest(@NotBlank(message = "技能内容不能为空") String content,
                           @NotNull(message = "技能可见范围不能为空") SkillVisibility visibility) {
}
