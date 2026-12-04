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

package com.iboot.ai.domain.mcp;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * MCP 服务名、地址、请求头与工具名约束。
 *
 * <p>这些规则同时用于保存配置与运行期注册，保证数据库中的配置无法绕过地址、命名与密钥边界。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public final class McpToolNames {

    /**
     * 对外工具名前缀。
     */
    public static final String TOOL_PREFIX = "mcp__";

    /**
     * 对外工具名最大长度。
     */
    public static final int MAX_TOOL_NAME_LENGTH = 96;

    private static final Pattern SERVER_NAME = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");

    private static final Pattern HEADER_NAME = Pattern.compile("[A-Za-z0-9!#$%&'*+.^_`|~-]+");

    private static final Set<String> SENSITIVE_HEADERS = Set.of(
            "authorization", "proxy-authorization", "cookie", "set-cookie");

    private McpToolNames() {
        // 工具类，禁止实例化
    }

    /**
     * 校验服务短名。
     *
     * @param name 服务短名
     * @throws IllegalArgumentException 名称不合法时抛出
     */
    public static void validateServerName(String name) {
        if (name == null || !SERVER_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("MCP 服务名必须匹配 [a-z0-9][a-z0-9_-]{0,31}");
        }
    }

    /**
     * 校验 MCP 地址。
     *
     * @param url 服务地址
     * @throws IllegalArgumentException 地址不合法时抛出
     */
    public static void validateUrl(String url) {
        if (url == null || url.isBlank() || url.length() > 512) {
            throw new IllegalArgumentException("MCP 地址不能为空且长度不能超过 512");
        }
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("MCP 地址不合法");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("MCP 地址只支持 HTTP(S)");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("MCP 地址缺少主机名");
        }
        if (uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("MCP 地址不能包含用户信息");
        }
        if (uri.getFragment() != null) {
            throw new IllegalArgumentException("MCP 地址不能包含片段");
        }
    }

    /**
     * 校验非敏感请求头。
     *
     * @param headers 请求头
     * @throws IllegalArgumentException 请求头不合法或疑似敏感时抛出
     */
    public static void validateHeaders(Map<String, String> headers) {
        if (headers == null || headers.isEmpty()) {
            return;
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            if (name == null || !HEADER_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("MCP 请求头名称不合法：" + name);
            }
            if (SENSITIVE_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("认证令牌不能写入 headers，请使用 authEnvVar");
            }
            if (value == null || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                throw new IllegalArgumentException("MCP 请求头值不合法：" + name);
            }
        }
    }

    /**
     * 校验认证配置：请求头名称、环境变量名与前缀必须同时出现或同时为空。
     *
     * @param headerName 认证头名称
     * @param envVar     环境变量名
     * @param prefix     前缀
     * @throws IllegalArgumentException 配置不完整或不合法时抛出
     */
    public static void validateAuth(String headerName, String envVar, String prefix) {
        boolean hasHeader = headerName != null && !headerName.isBlank();
        boolean hasEnv = envVar != null && !envVar.isBlank();
        if (hasHeader != hasEnv) {
            throw new IllegalArgumentException("认证头名称与环境变量名必须同时配置");
        }
        if (!hasHeader) {
            return;
        }
        if (!HEADER_NAME.matcher(headerName).matches()) {
            throw new IllegalArgumentException("认证头名称不合法");
        }
        String lowerHeader = headerName.toLowerCase(Locale.ROOT);
        if ("cookie".equals(lowerHeader) || "set-cookie".equals(lowerHeader)) {
            throw new IllegalArgumentException("不支持的认证头：" + headerName);
        }
        if (!envVar.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("环境变量名不合法");
        }
        if (prefix != null && (prefix.indexOf('\r') >= 0 || prefix.indexOf('\n') >= 0)) {
            throw new IllegalArgumentException("认证前缀不合法");
        }
    }

    /**
     * 生成对外工具名。
     *
     * @param serverName 服务短名
     * @param toolName   原始工具名
     * @return `mcp__<server>__<tool>` 形式的工具名
     * @throws IllegalArgumentException 名称超长时抛出
     */
    public static String exposedName(String serverName, String toolName) {
        validateServerName(serverName);
        String sanitized = sanitizeToolName(toolName);
        String exposed = TOOL_PREFIX + serverName + "__" + sanitized;
        if (exposed.length() > MAX_TOOL_NAME_LENGTH) {
            throw new IllegalArgumentException("MCP 对外工具名超过长度上限：" + exposed);
        }
        return exposed;
    }

    /**
     * 归一化原始工具名。
     *
     * @param toolName 原始工具名
     * @return 只保留字母、数字、下划线、点与短横线的工具名
     */
    public static String sanitizeToolName(String toolName) {
        if (toolName == null || toolName.isBlank()) {
            return "tool";
        }
        String sanitized = toolName.replaceAll("[^A-Za-z0-9_.-]", "_");
        return sanitized.isBlank() ? "tool" : sanitized;
    }

    /**
     * 校验允许工具集合中的名称。
     *
     * @param tools 工具名集合
     * @throws IllegalArgumentException 含空名称时抛出
     */
    public static void validateToolNames(Set<String> tools) {
        if (tools == null) {
            return;
        }
        for (String tool : tools) {
            if (tool == null || tool.isBlank()) {
                throw new IllegalArgumentException("工具名不能为空");
            }
        }
    }
}
