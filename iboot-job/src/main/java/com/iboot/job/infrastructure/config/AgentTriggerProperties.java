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

package com.iboot.job.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 调度服务声明式触发配置。
 *
 * <p>绑定 {@code iboot.agent-trigger.*}；默认关闭。开启后“分析最近一次执行”会异步发送到
 * {@code iboot-ai}；{@code failure.enabled} 另行控制任务失败后的自动分析。发送失败不影响任务操作。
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
     * 任务失败自动分析配置。
     */
    private Failure failure = new Failure();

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

    /**
     * 返回任务失败自动分析配置。
     *
     * @return 失败分析配置
     */
    public Failure getFailure() {
        return failure;
    }

    /**
     * 设置任务失败自动分析配置。
     *
     * @param failure 失败分析配置
     */
    public void setFailure(Failure failure) {
        this.failure = failure == null ? new Failure() : failure;
    }

    /**
     * 任务失败自动分析配置。
     */
    public static class Failure {

        /**
         * 是否启用失败自动分析，默认关闭。
         */
        private boolean enabled;

        /**
         * 同一任务的冷却秒数，默认 600 秒。
         */
        private long cooldownSeconds = 600L;

        /**
         * 同一任务每日分析上限，默认 20 次。
         */
        private int dailyLimit = 20;

        /**
         * 是否启用失败自动分析。
         *
         * @return 启用时返回 {@code true}
         */
        public boolean isEnabled() {
            return enabled;
        }

        /**
         * 设置是否启用失败自动分析。
         *
         * @param enabled 是否启用
         */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        /**
         * 返回冷却秒数。
         *
         * @return 冷却秒数
         */
        public long getCooldownSeconds() {
            return cooldownSeconds;
        }

        /**
         * 设置冷却秒数。
         *
         * @param cooldownSeconds 冷却秒数
         */
        public void setCooldownSeconds(long cooldownSeconds) {
            this.cooldownSeconds = cooldownSeconds;
        }

        /**
         * 返回每日分析上限。
         *
         * @return 每日上限
         */
        public int getDailyLimit() {
            return dailyLimit;
        }

        /**
         * 设置每日分析上限。
         *
         * @param dailyLimit 每日上限
         */
        public void setDailyLimit(int dailyLimit) {
            this.dailyLimit = dailyLimit;
        }
    }
}
