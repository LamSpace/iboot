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

package com.iboot.ai.application.service.skill;

import org.springframework.http.HttpStatus;

/**
 * SKILL.md 内容不合法。
 *
 * <p>覆盖缺少 frontmatter、缺少名称或描述、包含二进制内容与超过大小上限等情况。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class SkillInvalidContentException extends SkillException {

    private static final long serialVersionUID = 1L;

    /**
     * 创建异常。
     *
     * @param message 说明
     */
    public SkillInvalidContentException(String message) {
        super(HttpStatus.BAD_REQUEST, "skill_invalid_content", message);
    }
}
