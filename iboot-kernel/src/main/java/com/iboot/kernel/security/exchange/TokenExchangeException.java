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
 * 令牌交换失败异常。
 *
 * <p>调用方必须把它转换为失败关闭的下游不可用错误，不得捕获后继续使用原始令牌。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class TokenExchangeException extends RuntimeException {

    /**
     * 创建异常。
     *
     * @param message 失败原因
     */
    public TokenExchangeException(String message) {
        super(message);
    }

    /**
     * 创建异常。
     *
     * @param message 失败原因
     * @param cause 原始异常
     */
    public TokenExchangeException(String message, Throwable cause) {
        super(message, cause);
    }
}
