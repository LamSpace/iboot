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

package com.iboot.kernel.security;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * 会话键与客户端类型工具。
 *
 * <p>集中生成按用户与客户端类型隔离的在线会话映射键，并统一客户端类型的清洗规则。
 * 新键格式为 {@code online_token:<userId>:<clientType>}；旧键
 * {@code online_token:<userId>} 只在滚动升级兼容读取与清理路径使用，新写入不再产生旧键。
 *
 * <p>客户端类型只允许 ASCII 字母、数字、下划线与连字符，最长 32 个字符；缺失或非法值
 * 归一为 {@link #OTHER}。历史会话记录缺少客户端类型时按 {@link #WEB} 处理。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public final class SessionKeys {

    /**
     * 客户端类型：门户 Web。
     */
    public static final String WEB = "web";

    /**
     * 客户端类型：开发者 CLI。
     */
    public static final String CLI = "cli";

    /**
     * 客户端类型：微信小程序（预留）。
     */
    public static final String MINIAPP = "miniapp";

    /**
     * 客户端类型：未知或非法值回退。
     */
    public static final String OTHER = "other";

    private static final Pattern VALID_CLIENT_TYPE = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    private SessionKeys() {
    }

    /**
     * 生成按用户与客户端类型隔离的在线会话映射键。
     *
     * @param userId 用户 ID
     * @param clientType 客户端类型，非法值归一为 {@link #OTHER}
     * @return 在线会话映射键 {@code online_token:<userId>:<clientType>}
     */
    public static String onlineTokenKey(Object userId, String clientType) {
        return Constants.ONLINE_TOKEN_KEY + userId + ":" + normalizeClientType(clientType);
    }

    /**
     * 生成滚动升级兼容使用的旧版在线会话映射键。
     *
     * <p>新写入不再使用该键；仅用于兼容读取缺少客户端类型的历史会话与清理残留映射。
     *
     * @param userId 用户 ID
     * @return 旧版在线会话映射键 {@code online_token:<userId>}
     */
    public static String legacyOnlineTokenKey(Object userId) {
        return Constants.ONLINE_TOKEN_KEY + userId;
    }

    /**
     * 生成某用户全部客户端类型在线映射键的前缀。
     *
     * @param userId 用户 ID
     * @return 在线映射键前缀 {@code online_token:<userId>:}
     */
    public static String onlineTokenPrefix(Object userId) {
        return Constants.ONLINE_TOKEN_KEY + userId + ":";
    }

    /**
     * 清洗客户端类型。
     *
     * <p>空白、超长或包含非法字符的值统一归一为 {@link #OTHER}，保证在线映射键与
     * 共享会话记录中的客户端类型始终安全可用。
     *
     * @param clientType 原始客户端类型，可为 {@code null}
     * @return 清洗后的客户端类型
     */
    public static String normalizeClientType(String clientType) {
        if (clientType == null) {
            return OTHER;
        }
        String trimmed = clientType.trim();
        if (!VALID_CLIENT_TYPE.matcher(trimmed).matches()) {
            return OTHER;
        }
        return trimmed;
    }

    /**
     * 解析客户端类型，缺失或空白时回退为 {@link #WEB}。
     *
     * @param clientType 原始客户端类型，可为 {@code null}
     * @return 有效客户端类型；缺失或空白时为 {@link #WEB}
     */
    public static String clientTypeOrDefault(String clientType) {
        if (clientType == null || clientType.isBlank()) {
            return WEB;
        }
        return normalizeClientType(clientType);
    }

    /**
     * 从共享会话记录读取客户端类型。
     *
     * <p>缺少 {@code clientType} 字段的历史会话按 {@link #WEB} 处理，非法值归一为
     * {@link #OTHER}。
     *
     * @param session 共享会话记录，可为 {@code null}
     * @return 客户端类型
     */
    public static String sessionClientType(Map<?, ?> session) {
        if (session == null) {
            return WEB;
        }
        Object value = session.get(Constants.CLIENT_TYPE);
        return clientTypeOrDefault(value == null ? null : value.toString());
    }
}
