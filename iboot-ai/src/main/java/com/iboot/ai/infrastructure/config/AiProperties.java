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
 * AI 服务自有配置。
 *
 * <p>绑定 {@code iboot.ai.*}，包括每日配额与对话窗口参数；模型端点相关配置仍由 Spring AI 的
 * {@code spring.ai.openai.*} 管理。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@ConfigurationProperties(prefix = "iboot.ai")
public class AiProperties {

    /**
     * 配额配置。
     */
    private Quota quota = new Quota();

    /**
     * 对话配置。
     */
    private Chat chat = new Chat();

    /**
     * 权限范围配置。
     */
    private Permission permission = new Permission();

    /**
     * 智能体编排配置。
     */
    private Agent agent = new Agent();

    /**
     * 技能库配置。
     */
    private Skill skill = new Skill();

    /**
     * 配额配置。
     */
    public static class Quota {

        /**
         * 全局每日 token 上限，默认 2000 万。
         */
        private long globalDailyTokens = 20_000_000L;

        /**
         * 单用户每日 token 上限，默认 20 万。
         */
        private long userDailyTokens = 200_000L;

        public long getGlobalDailyTokens() {
            return globalDailyTokens;
        }

        public void setGlobalDailyTokens(long globalDailyTokens) {
            this.globalDailyTokens = globalDailyTokens;
        }

        public long getUserDailyTokens() {
            return userDailyTokens;
        }

        public void setUserDailyTokens(long userDailyTokens) {
            this.userDailyTokens = userDailyTokens;
        }
    }

    /**
     * 对话配置。
     */
    public static class Chat {

        /**
         * 会话记忆保留的消息条数。
         */
        private int maxMessages = 20;

        /**
         * 会话与消息的保留小时数。
         */
        private long conversationTtlHours = 24L;

        /**
         * SSE 连接超时毫秒数。
         */
        private long sseTimeoutMs = 300_000L;

        /**
         * SSE 心跳间隔毫秒数。
         */
        private long heartbeatMs = 20_000L;

        public int getMaxMessages() {
            return maxMessages;
        }

        public void setMaxMessages(int maxMessages) {
            this.maxMessages = maxMessages;
        }

        public long getConversationTtlHours() {
            return conversationTtlHours;
        }

        public void setConversationTtlHours(long conversationTtlHours) {
            this.conversationTtlHours = conversationTtlHours;
        }

        public long getSseTimeoutMs() {
            return sseTimeoutMs;
        }

        public void setSseTimeoutMs(long sseTimeoutMs) {
            this.sseTimeoutMs = sseTimeoutMs;
        }

        public long getHeartbeatMs() {
            return heartbeatMs;
        }

        public void setHeartbeatMs(long heartbeatMs) {
            this.heartbeatMs = heartbeatMs;
        }
    }

    public Quota getQuota() {
        return quota;
    }

    public void setQuota(Quota quota) {
        this.quota = quota;
    }

    public Chat getChat() {
        return chat;
    }

    public void setChat(Chat chat) {
        this.chat = chat;
    }

    public Permission getPermission() {
        return permission;
    }

    public void setPermission(Permission permission) {
        this.permission = permission;
    }

    public Agent getAgent() {
        return agent;
    }

    public void setAgent(Agent agent) {
        this.agent = agent;
    }

    public Skill getSkill() {
        return skill;
    }

    public void setSkill(Skill skill) {
        this.skill = skill;
    }

    /**
     * 智能体编排配置。
     *
     * <p>控制智能体能力开关、运行边界与下游 system/monitor/job 地址；工具结果裁剪与确认有效期也在此配置。
     */
    public static class Agent {

        /**
         * 是否启用智能体编排，默认关闭。
         */
        private boolean enabled = false;

        /**
         * 下游管理端基地址。默认取注册中心里的服务名，由负载均衡解析出实例；
         * 本地排障时可改为固定的主机端口。
         */
        private String adminBaseUrl = "http://iboot-system";

        /**
         * 下游调度服务基地址，备份相关工具经此地址代理调用。
         */
        private String jobBaseUrl = "http://iboot-job";

        /**
         * 下游监控服务基地址，登录日志工具经此地址代理调用。
         */
        private String monitorBaseUrl = "http://iboot-monitor";

        /**
         * 下游审批服务基地址，审批工具经此地址代理调用。
         */
        private String workflowBaseUrl = "http://iboot-workflow";

        /**
         * 单次运行的最大模型调用步数。
         */
        private int maxSteps = 6;

        /**
         * 单步工具执行超时秒数。
         */
        private long stepTimeoutSeconds = 30L;

        /**
         * 工具结果进入模型上下文前的最大字符数。
         */
        private int maxResultChars = 2_000;

        /**
         * 工具结果最多保留的行数（分页接口）。
         */
        private int maxResultRows = 20;

        /**
         * 写操作待确认动作的有效期秒数。
         */
        private long approvalTtlSeconds = 300L;

        /**
         * 图编排配置。
         */
        private Graph graph = new Graph();

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getAdminBaseUrl() {
            return adminBaseUrl;
        }

        public void setAdminBaseUrl(String adminBaseUrl) {
            this.adminBaseUrl = adminBaseUrl;
        }

        public String getJobBaseUrl() {
            return jobBaseUrl;
        }

        public void setJobBaseUrl(String jobBaseUrl) {
            this.jobBaseUrl = jobBaseUrl;
        }

        /**
         * 返回下游监控服务基地址。
         *
         * @return 监控服务基地址
         */
        public String getMonitorBaseUrl() {
            return monitorBaseUrl;
        }

        /**
         * 设置下游监控服务基地址。
         *
         * @param monitorBaseUrl 监控服务基地址
         */
        public void setMonitorBaseUrl(String monitorBaseUrl) {
            this.monitorBaseUrl = monitorBaseUrl;
        }

        /**
         * 返回下游审批服务基地址。
         *
         * @return 审批服务基地址
         */
        public String getWorkflowBaseUrl() {
            return workflowBaseUrl;
        }

        /**
         * 设置下游审批服务基地址。
         *
         * @param workflowBaseUrl 审批服务基地址
         */
        public void setWorkflowBaseUrl(String workflowBaseUrl) {
            this.workflowBaseUrl = workflowBaseUrl;
        }

        public int getMaxSteps() {
            return maxSteps;
        }

        public void setMaxSteps(int maxSteps) {
            this.maxSteps = maxSteps;
        }

        public long getStepTimeoutSeconds() {
            return stepTimeoutSeconds;
        }

        public void setStepTimeoutSeconds(long stepTimeoutSeconds) {
            this.stepTimeoutSeconds = stepTimeoutSeconds;
        }

        public int getMaxResultChars() {
            return maxResultChars;
        }

        public void setMaxResultChars(int maxResultChars) {
            this.maxResultChars = maxResultChars;
        }

        public int getMaxResultRows() {
            return maxResultRows;
        }

        public void setMaxResultRows(int maxResultRows) {
            this.maxResultRows = maxResultRows;
        }

        public long getApprovalTtlSeconds() {
            return approvalTtlSeconds;
        }

        public void setApprovalTtlSeconds(long approvalTtlSeconds) {
            this.approvalTtlSeconds = approvalTtlSeconds;
        }

        public Graph getGraph() {
            return graph;
        }

        public void setGraph(Graph graph) {
            this.graph = graph;
        }

        /**
         * 图编排配置。
         *
         * <p>控制图运行开关、节点尝试上限、确认有效期、单图节点数与检查点输出上限；
         * 与知识图谱的 {@code iboot.ai.graph.*} 区分，本配置位于 {@code iboot.ai.agent.graph.*}。
         */
        public static class Graph {

            /**
             * 是否启用图编排，默认关闭。
             */
            private boolean enabled = false;

            /**
             * 单节点最大尝试次数。
             */
            private int maxAttempts = 3;

            /**
             * 写操作待确认有效期秒数。
             */
            private long approvalTtlSeconds = 300L;

            /**
             * 单图最大节点数。
             */
            private int maxNodes = 16;

            /**
             * 单节点输出写入检查点的字符上限。
             */
            private int maxOutputChars = 4_000;

            /**
             * EXECUTING 状态超时秒数，超时后按失败处理。
             */
            private long executionTimeoutSeconds = 600L;

            public boolean isEnabled() {
                return enabled;
            }

            public void setEnabled(boolean enabled) {
                this.enabled = enabled;
            }

            public int getMaxAttempts() {
                return maxAttempts;
            }

            public void setMaxAttempts(int maxAttempts) {
                this.maxAttempts = maxAttempts;
            }

            public long getApprovalTtlSeconds() {
                return approvalTtlSeconds;
            }

            public void setApprovalTtlSeconds(long approvalTtlSeconds) {
                this.approvalTtlSeconds = approvalTtlSeconds;
            }

            public int getMaxNodes() {
                return maxNodes;
            }

            public void setMaxNodes(int maxNodes) {
                this.maxNodes = maxNodes;
            }

            public int getMaxOutputChars() {
                return maxOutputChars;
            }

            public void setMaxOutputChars(int maxOutputChars) {
                this.maxOutputChars = maxOutputChars;
            }

            public long getExecutionTimeoutSeconds() {
                return executionTimeoutSeconds;
            }

            public void setExecutionTimeoutSeconds(long executionTimeoutSeconds) {
                this.executionTimeoutSeconds = executionTimeoutSeconds;
            }
        }
    }

    /**
     * 技能库配置。
     *
     * <p>控制单个技能内容大小、每用户私有技能数量与单次运行拼接的技能提示词总长度。
     */
    public static class Skill {

        /**
         * 单个 SKILL.md 的 UTF-8 字节上限，默认 64 KiB。
         */
        private int maxContentBytes = 65_536;

        /**
         * 每个用户的私有技能数量上限，默认 20。
         */
        private int privateLimit = 20;

        /**
         * 单次运行拼接的技能正文总字符上限，默认 32768。
         */
        private int maxPromptChars = 32_768;

        public int getMaxContentBytes() {
            return maxContentBytes;
        }

        public void setMaxContentBytes(int maxContentBytes) {
            this.maxContentBytes = maxContentBytes;
        }

        public int getPrivateLimit() {
            return privateLimit;
        }

        public void setPrivateLimit(int privateLimit) {
            this.privateLimit = privateLimit;
        }

        public int getMaxPromptChars() {
            return maxPromptChars;
        }

        public void setMaxPromptChars(int maxPromptChars) {
            this.maxPromptChars = maxPromptChars;
        }
    }

    /**
     * 权限范围配置。
     */
    public static class Permission {

        /**
         * 系统服务只读 scope 接口地址；按注册中心服务名寻址。
         */
        private String scopeUrl = "http://iboot-system/api/auth/scope";

        /**
         * 权限范围本地缓存秒数。
         */
        private long cacheSeconds = 60L;

        public String getScopeUrl() {
            return scopeUrl;
        }

        public void setScopeUrl(String scopeUrl) {
            this.scopeUrl = scopeUrl;
        }

        public long getCacheSeconds() {
            return cacheSeconds;
        }

        public void setCacheSeconds(long cacheSeconds) {
            this.cacheSeconds = cacheSeconds;
        }
    }
}
