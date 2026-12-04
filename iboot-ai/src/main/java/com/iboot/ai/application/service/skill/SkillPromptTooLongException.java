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
 * 技能提示词超过单次运行允许的总长度。
 *
 * <p>超限时拒绝运行而不是截断，避免技能内容被静默裁剪后产生不可解释的行为。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class SkillPromptTooLongException extends SkillException {

    private static final long serialVersionUID = 1L;

    /**
     * 创建异常。
     *
     * @param message 说明
     */
    public SkillPromptTooLongException(String message) {
        super(HttpStatus.BAD_REQUEST, "skill_prompt_too_long", message);
    }
}
