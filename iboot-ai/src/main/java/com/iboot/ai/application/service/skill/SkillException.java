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
 * 技能治理异常基类。
 *
 * <p>携带稳定的 HTTP 状态与错误码，由 {@code AiExceptionHandler} 统一映射，避免前端依赖异常文本。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class SkillException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final HttpStatus status;

    private final String code;

    /**
     * 创建异常。
     *
     * @param status  HTTP 状态
     * @param code    稳定错误码
     * @param message 面向调用方的说明
     */
    public SkillException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    /**
     * 返回 HTTP 状态。
     *
     * @return HTTP 状态
     */
    public HttpStatus getStatus() {
        return status;
    }

    /**
     * 返回稳定错误码。
     *
     * @return 错误码
     */
    public String getCode() {
        return code;
    }
}
