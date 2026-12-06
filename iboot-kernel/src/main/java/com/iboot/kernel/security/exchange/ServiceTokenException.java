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

package com.iboot.kernel.security.exchange;

/**
 * 服务令牌获取失败的异常。
 *
 * <p>异常消息只包含失败类别与可辨识的 HTTP 状态，不包含客户端密钥或令牌原文。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class ServiceTokenException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * 创建异常。
     *
     * @param message 失败原因
     */
    public ServiceTokenException(String message) {
        super(message);
    }

    /**
     * 创建带原因的异常。
     *
     * @param message 失败原因
     * @param cause 原始异常
     */
    public ServiceTokenException(String message, Throwable cause) {
        super(message, cause);
    }
}
