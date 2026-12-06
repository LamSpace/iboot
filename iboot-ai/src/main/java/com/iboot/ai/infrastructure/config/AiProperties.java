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

import com.iboot.kernel.agent.AgentTriggerEvent;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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

        /**
         * 声明式触发配置。
         */
        private Triggers triggers = new Triggers();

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
         * 返回声明式触发配置。
         *
         * @return 触发配置
         */
        public Triggers getTriggers() {
            return triggers;
        }

        /**
         * 设置声明式触发配置。
         *
         * @param triggers 触发配置
         */
        public void setTriggers(Triggers triggers) {
            this.triggers = triggers == null ? new Triggers() : triggers;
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

        /**
         * 声明式触发配置。
         *
         * <p>调用方只上报事件与业务引用；智能体、Prompt 模板与所需权限由本配置固定，
         * 非法或重复定义在启动时失败。
         */
        public static class Triggers {

            /**
             * 是否启用触发，默认关闭。
             */
            private boolean enabled;

            /**
             * 业务变量总字符上限。
             */
            private int maxVariablesChars = 4_000;

            /**
             * 事件到智能体的声明式定义。
             */
            private List<TriggerDefinition> definitions = new ArrayList<>();

            /**
             * 校验触发配置。
             *
             * @throws IllegalStateException 定义非法或重复时抛出
             */
            public void validate() {
                if (maxVariablesChars < 1) {
                    throw new IllegalStateException("触发变量长度上限必须为正数");
                }
                Set<String> keys = new HashSet<>();
                for (TriggerDefinition definition : definitions == null ? List.<TriggerDefinition>of() : definitions) {
                    if (definition == null) {
                        throw new IllegalStateException("触发定义不能为空");
                    }
                    definition.validate();
                    String key = definition.getSource() + ":" + definition.getEvent();
                    if (!keys.add(key)) {
                        throw new IllegalStateException("触发定义重复：" + key);
                    }
                }
            }

            public boolean isEnabled() {
                return enabled;
            }

            public void setEnabled(boolean enabled) {
                this.enabled = enabled;
            }

            public int getMaxVariablesChars() {
                return maxVariablesChars;
            }

            public void setMaxVariablesChars(int maxVariablesChars) {
                this.maxVariablesChars = maxVariablesChars;
            }

            public List<TriggerDefinition> getDefinitions() {
                return definitions;
            }

            public void setDefinitions(List<TriggerDefinition> definitions) {
                this.definitions = definitions == null ? new ArrayList<>() : definitions;
            }
        }

        /**
         * 一条声明式触发定义。
         */
        public static class TriggerDefinition {

            /**
             * 事件名，必须是 {@link AgentTriggerEvent} 的名称。
             */
            private String event;

            /**
             * 业务来源，必须与事件声明的来源一致。
             */
            private String source;

            /**
             * 目标智能体 ID。
             */
            private Long agentId;

            /**
             * Prompt 模板；变量按单次字符串替换，不做表达式求值。
             */
            private String promptTemplate;

            /**
             * 发起用户必须具备的权限码；为空表示不额外要求。
             */
            private String requiredPermission;

            /**
             * 是否启用该定义，默认启用。
             */
            private boolean enabled = true;

            /**
             * 校验单条定义。
             *
             * @throws IllegalStateException 字段缺失或来源不匹配时抛出
             */
            public void validate() {
                if (event == null || event.isBlank()) {
                    throw new IllegalStateException("触发事件不能为空");
                }
                AgentTriggerEvent parsed;
                try {
                    parsed = AgentTriggerEvent.parse(event);
                } catch (IllegalArgumentException e) {
                    throw new IllegalStateException("未知触发事件：" + event, e);
                }
                if (source == null || source.isBlank()) {
                    throw new IllegalStateException("触发来源不能为空：" + event);
                }
                if (!parsed.source().equals(source)) {
                    throw new IllegalStateException("触发来源不匹配：" + event + " 应来自 " + parsed.source());
                }
                if (agentId == null || agentId <= 0) {
                    throw new IllegalStateException("触发智能体 ID 非法：" + event);
                }
                if (promptTemplate == null || promptTemplate.isBlank()) {
                    throw new IllegalStateException("触发 Prompt 模板不能为空：" + event);
                }
                if (promptTemplate.length() > 20_000) {
                    throw new IllegalStateException("触发 Prompt 模板过长：" + event);
                }
            }

            public String getEvent() {
                return event;
            }

            public void setEvent(String event) {
                this.event = event;
            }

            public String getSource() {
                return source;
            }

            public void setSource(String source) {
                this.source = source;
            }

            public Long getAgentId() {
                return agentId;
            }

            public void setAgentId(Long agentId) {
                this.agentId = agentId;
            }

            public String getPromptTemplate() {
                return promptTemplate;
            }

            public void setPromptTemplate(String promptTemplate) {
                this.promptTemplate = promptTemplate;
            }

            public String getRequiredPermission() {
                return requiredPermission;
            }

            public void setRequiredPermission(String requiredPermission) {
                this.requiredPermission = requiredPermission;
            }

            public boolean isEnabled() {
                return enabled;
            }

            public void setEnabled(boolean enabled) {
                this.enabled = enabled;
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

    /**
     * 绑定完成后校验触发定义，非法配置使服务启动失败。
     */
    @PostConstruct
    void validate() {
        if (agent != null && agent.getTriggers() != null) {
            agent.getTriggers().validate();
        }
    }
}
