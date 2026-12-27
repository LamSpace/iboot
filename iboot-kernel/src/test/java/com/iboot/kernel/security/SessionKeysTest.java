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

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link SessionKeys} 的键格式与客户端类型清洗测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class SessionKeysTest {

    /**
     * 新键包含用户与客户端类型，旧键与前缀保持既有格式。
     */
    @Test
    void buildsOnlineKeys() {
        assertThat(SessionKeys.onlineTokenKey(7L, "web")).isEqualTo("online_token:7:web");
        assertThat(SessionKeys.onlineTokenKey(7L, "cli")).isEqualTo("online_token:7:cli");
        assertThat(SessionKeys.legacyOnlineTokenKey(7L)).isEqualTo("online_token:7");
        assertThat(SessionKeys.onlineTokenPrefix(7L)).isEqualTo("online_token:7:");
    }

    /**
     * 非法客户端类型归一为 other，超长或空值同样回退。
     */
    @Test
    void normalizesInvalidClientTypeToOther() {
        assertThat(SessionKeys.normalizeClientType("web")).isEqualTo("web");
        assertThat(SessionKeys.normalizeClientType("custom-client_1")).isEqualTo("custom-client_1");
        assertThat(SessionKeys.normalizeClientType(null)).isEqualTo(SessionKeys.OTHER);
        assertThat(SessionKeys.normalizeClientType(" ")).isEqualTo(SessionKeys.OTHER);
        assertThat(SessionKeys.normalizeClientType("bad type")).isEqualTo(SessionKeys.OTHER);
        assertThat(SessionKeys.normalizeClientType("bad:type")).isEqualTo(SessionKeys.OTHER);
        assertThat(SessionKeys.normalizeClientType("a".repeat(33))).isEqualTo(SessionKeys.OTHER);
        assertThat(SessionKeys.onlineTokenKey(7L, "bad type")).isEqualTo("online_token:7:other");
    }

    /**
     * 缺失客户端类型的会话按 web 处理，非法值归一为 other。
     */
    @Test
    void resolvesSessionClientTypeWithWebDefault() {
        assertThat(SessionKeys.clientTypeOrDefault(null)).isEqualTo("web");
        assertThat(SessionKeys.clientTypeOrDefault(" ")).isEqualTo("web");
        assertThat(SessionKeys.clientTypeOrDefault("bad type")).isEqualTo("other");

        Map<String, Object> legacy = new HashMap<>();
        assertThat(SessionKeys.sessionClientType(legacy)).isEqualTo("web");
        assertThat(SessionKeys.sessionClientType(null)).isEqualTo("web");
        legacy.put(Constants.CLIENT_TYPE, "cli");
        assertThat(SessionKeys.sessionClientType(legacy)).isEqualTo("cli");
        legacy.put(Constants.CLIENT_TYPE, "bad type");
        assertThat(SessionKeys.sessionClientType(legacy)).isEqualTo("other");
    }
}
