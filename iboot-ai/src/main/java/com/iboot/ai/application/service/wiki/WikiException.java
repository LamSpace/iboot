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

import org.springframework.http.HttpStatus;

/**
 * Wiki 管理与审阅异常。
 *
 * <p>携带稳定 HTTP 状态与错误码，由统一异常处理器映射。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class WikiException extends RuntimeException {

    private final HttpStatus status;

    private final String code;

    /**
     * 创建异常。
     *
     * @param status  HTTP 状态
     * @param code    稳定错误码
     * @param message 错误说明
     */
    public WikiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    /**
     * 获取 HTTP 状态。
     *
     * @return HTTP 状态
     */
    public HttpStatus status() {
        return status;
    }

    /**
     * 获取稳定错误码。
     *
     * @return 错误码
     */
    public String code() {
        return code;
    }
}
