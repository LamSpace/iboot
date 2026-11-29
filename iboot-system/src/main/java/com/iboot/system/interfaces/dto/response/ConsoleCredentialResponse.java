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

package com.iboot.system.interfaces.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 控制台登录凭据响应。
 *
 * <p>按 {@code full}、{@code hint}、{@code none} 三种模式返回：full 用于开发调试，
 * 包含明文密码；hint 用于生产，只包含账号与密码来源；none 表示控制台无需登录。
 * 空字段不序列化，避免 hint/none 响应中出现密码占位。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Schema(description = "控制台登录凭据响应")
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ConsoleCredentialResponse {

    /**
     * 控制台 id。
     */
    @Schema(description = "控制台 id")
    private String consoleId;

    /**
     * 展示模式：full、hint 或 none。
     */
    @Schema(description = "展示模式", allowableValues = {"full", "hint", "none"})
    private String mode;

    /**
     * 登录账号。
     */
    @Schema(description = "登录账号")
    private String username;

    /**
     * 账号来源（环境变量名）；账号直接配置时为空。
     */
    @Schema(description = "账号来源")
    private String usernameSource;

    /**
     * 登录密码；仅 full 模式返回。
     */
    @Schema(description = "登录密码；仅 full 模式返回")
    private String password;

    /**
     * 密码来源（环境变量名）；用于 hint 模式提示。
     */
    @Schema(description = "密码来源")
    private String passwordSource;

    @SuppressWarnings("all")
    public ConsoleCredentialResponse() {
    }

    @SuppressWarnings("all")
    public ConsoleCredentialResponse(final String consoleId, final String mode, final String username,
                                     final String usernameSource, final String password,
                                     final String passwordSource) {
        this.consoleId = consoleId;
        this.mode = mode;
        this.username = username;
        this.usernameSource = usernameSource;
        this.password = password;
        this.passwordSource = passwordSource;
    }

    /**
     * 创建无需登录的响应。
     *
     * @param consoleId 控制台 id
     * @return none 模式响应
     */
    public static ConsoleCredentialResponse none(String consoleId) {
        return new ConsoleCredentialResponse(consoleId, "none", null, null, null, null);
    }

    /**
     * 创建开发调试期响应。
     *
     * @param consoleId       控制台 id
     * @param username        登录账号
     * @param usernameSource  账号来源
     * @param password        登录密码
     * @param passwordSource  密码来源
     * @return full 模式响应
     */
    public static ConsoleCredentialResponse full(String consoleId, String username, String usernameSource,
                                                 String password, String passwordSource) {
        return new ConsoleCredentialResponse(consoleId, "full", username, usernameSource,
                password, passwordSource);
    }

    /**
     * 创建生产环境响应，不包含明文密码。
     *
     * @param consoleId      控制台 id
     * @param username       登录账号
     * @param usernameSource 账号来源
     * @param passwordSource 密码来源
     * @return hint 模式响应
     */
    public static ConsoleCredentialResponse hint(String consoleId, String username, String usernameSource,
                                                 String passwordSource) {
        return new ConsoleCredentialResponse(consoleId, "hint", username, usernameSource, null,
                passwordSource);
    }

    @SuppressWarnings("all")
    public String getConsoleId() {
        return consoleId;
    }

    @SuppressWarnings("all")
    public void setConsoleId(final String consoleId) {
        this.consoleId = consoleId;
    }

    @SuppressWarnings("all")
    public String getMode() {
        return mode;
    }

    @SuppressWarnings("all")
    public void setMode(final String mode) {
        this.mode = mode;
    }

    @SuppressWarnings("all")
    public String getUsername() {
        return username;
    }

    @SuppressWarnings("all")
    public void setUsername(final String username) {
        this.username = username;
    }

    @SuppressWarnings("all")
    public String getUsernameSource() {
        return usernameSource;
    }

    @SuppressWarnings("all")
    public void setUsernameSource(final String usernameSource) {
        this.usernameSource = usernameSource;
    }

    @SuppressWarnings("all")
    public String getPassword() {
        return password;
    }

    @SuppressWarnings("all")
    public void setPassword(final String password) {
        this.password = password;
    }

    @SuppressWarnings("all")
    public String getPasswordSource() {
        return passwordSource;
    }

    @SuppressWarnings("all")
    public void setPasswordSource(final String passwordSource) {
        this.passwordSource = passwordSource;
    }

}
