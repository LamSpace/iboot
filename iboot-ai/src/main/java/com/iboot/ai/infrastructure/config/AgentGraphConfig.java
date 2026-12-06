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

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 图编排执行器配置。
 *
 * <p>图运行在虚拟线程中执行，避免 Agent 节点阻塞 HTTP 请求线程；关闭时随容器释放。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Configuration
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = {"enabled", "graph.enabled"}, havingValue = "true")
public class AgentGraphConfig {

    /**
     * 创建图运行虚拟线程执行器。
     *
     * @return 执行器服务
     */
    @Bean(name = "agentGraphExecutorService", destroyMethod = "close")
    public ExecutorService agentGraphExecutorService() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /**
     * 创建图运行任务执行器。
     *
     * @param executor 虚拟线程执行器
     * @return 任务执行器
     */
    @Bean(name = "agentGraphTaskExecutor")
    public TaskExecutor agentGraphTaskExecutor(
            @Qualifier("agentGraphExecutorService") ExecutorService executor) {
        return executor::execute;
    }
}
