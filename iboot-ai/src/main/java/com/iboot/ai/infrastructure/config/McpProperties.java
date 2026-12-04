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

package com.iboot.ai.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * MCP 客户端配置。
 *
 * <p>绑定 {@code iboot.ai.mcp.*}：总开关、健康检查间隔、连接与调用超时，以及工具快照与描述上限。
 * MCP 服务自身的地址、允许工具与认证环境变量保存在数据库，不在此配置中。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@ConfigurationProperties(prefix = "iboot.ai.mcp")
public class McpProperties {

    /**
     * 是否启用 MCP 客户端，默认关闭。
     */
    private boolean enabled = false;

    /**
     * 健康检查间隔秒数；0 表示关闭定时检查。
     */
    private long healthIntervalSeconds = 60L;

    /**
     * 建连超时秒数。
     */
    private long connectTimeoutSeconds = 5L;

    /**
     * 默认调用超时秒数，可被服务级配置覆盖。
     */
    private long requestTimeoutSeconds = 30L;

    /**
     * 工具快照 JSON 与 Schema 总字符上限。
     */
    private int maxToolsJsonChars = 262_144;

    /**
     * 单个工具描述进入模型上下文的字符上限。
     */
    private int maxToolDescriptionChars = 2_000;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public long getHealthIntervalSeconds() {
        return healthIntervalSeconds;
    }

    public void setHealthIntervalSeconds(long healthIntervalSeconds) {
        this.healthIntervalSeconds = healthIntervalSeconds;
    }

    public long getConnectTimeoutSeconds() {
        return connectTimeoutSeconds;
    }

    public void setConnectTimeoutSeconds(long connectTimeoutSeconds) {
        this.connectTimeoutSeconds = connectTimeoutSeconds;
    }

    public long getRequestTimeoutSeconds() {
        return requestTimeoutSeconds;
    }

    public void setRequestTimeoutSeconds(long requestTimeoutSeconds) {
        this.requestTimeoutSeconds = requestTimeoutSeconds;
    }

    public int getMaxToolsJsonChars() {
        return maxToolsJsonChars;
    }

    public void setMaxToolsJsonChars(int maxToolsJsonChars) {
        this.maxToolsJsonChars = maxToolsJsonChars;
    }

    public int getMaxToolDescriptionChars() {
        return maxToolDescriptionChars;
    }

    public void setMaxToolDescriptionChars(int maxToolDescriptionChars) {
        this.maxToolDescriptionChars = maxToolDescriptionChars;
    }
}
