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
 * Wiki 编译失败异常。
 *
 * <p>携带可辨识错误码，供编译任务写入失败原因并决定是否可重试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class WikiCompileException extends RuntimeException {

    private final String code;

    private final int promptTokens;

    private final int completionTokens;

    /**
     * 创建编译异常。
     *
     * @param code    错误码
     * @param message 错误说明
     */
    public WikiCompileException(String code, String message) {
        this(code, message, null, 0, 0);
    }

    /**
     * 创建带原因的编译异常。
     *
     * @param code    错误码
     * @param message 错误说明
     * @param cause   根因
     */
    public WikiCompileException(String code, String message, Throwable cause) {
        this(code, message, cause, 0, 0);
    }

    /**
     * 创建带用量信息的编译异常。
     *
     * @param code             错误码
     * @param message          错误说明
     * @param cause            根因
     * @param promptTokens     已消耗输入 token
     * @param completionTokens 已消耗输出 token
     */
    public WikiCompileException(String code, String message, Throwable cause, int promptTokens,
                                int completionTokens) {
        super(message, cause);
        this.code = code;
        this.promptTokens = promptTokens;
        this.completionTokens = completionTokens;
    }

    /**
     * 获取错误码。
     *
     * @return 错误码
     */
    public String code() {
        return code;
    }

    /**
     * 获取已消耗输入 token。
     *
     * @return 输入 token
     */
    public int promptTokens() {
        return promptTokens;
    }

    /**
     * 获取已消耗输出 token。
     *
     * @return 输出 token
     */
    public int completionTokens() {
        return completionTokens;
    }
}
