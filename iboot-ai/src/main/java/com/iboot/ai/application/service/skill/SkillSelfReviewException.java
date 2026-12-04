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
 * 提交者尝试审核自己的技能。
 *
 * <p>四眼原则的硬性拒绝；状态与审核字段不变，操作日志会记录这次被拒绝的尝试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class SkillSelfReviewException extends SkillException {

    private static final long serialVersionUID = 1L;

    /**
     * 创建异常。
     *
     * @param message 说明
     */
    public SkillSelfReviewException(String message) {
        super(HttpStatus.FORBIDDEN, "skill_self_review_forbidden", message);
    }
}
