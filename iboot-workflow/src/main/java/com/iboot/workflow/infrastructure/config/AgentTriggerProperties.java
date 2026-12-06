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

package com.iboot.workflow.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 审批服务声明式触发配置。
 *
 * <p>绑定 {@code iboot.agent-trigger.*}；默认关闭，开启后审批成功事件会异步发送到
 * {@code iboot-ai}，发送失败不影响审批结果。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@ConfigurationProperties(prefix = "iboot.agent-trigger")
public class AgentTriggerProperties {

    /**
     * 是否启用触发，默认关闭。
     */
    private boolean enabled;

    /**
     * AI 服务地址，按注册中心服务名寻址。
     */
    private String aiBaseUrl = "https://iboot-ai";

    /**
     * 是否启用触发。
     *
     * @return 启用时返回 {@code true}
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * 设置是否启用触发。
     *
     * @param enabled 是否启用
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * 返回 AI 服务地址。
     *
     * @return AI 服务地址
     */
    public String getAiBaseUrl() {
        return aiBaseUrl;
    }

    /**
     * 设置 AI 服务地址。
     *
     * @param aiBaseUrl AI 服务地址
     */
    public void setAiBaseUrl(String aiBaseUrl) {
        this.aiBaseUrl = aiBaseUrl;
    }
}
