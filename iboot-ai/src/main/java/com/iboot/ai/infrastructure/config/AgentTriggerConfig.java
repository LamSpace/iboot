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
 * 声明式触发执行器配置。
 *
 * <p>触发运行在虚拟线程中执行，HTTP 线程只负责落触发记录并立即返回；关闭时随容器释放。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Configuration
@ConditionalOnProperty(prefix = "iboot.ai.agent.triggers", name = "enabled", havingValue = "true")
public class AgentTriggerConfig {

    /**
     * 创建触发运行虚拟线程执行器。
     *
     * @return 执行器服务
     */
    @Bean(name = "agentTriggerExecutorService", destroyMethod = "close")
    public ExecutorService agentTriggerExecutorService() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /**
     * 创建触发运行任务执行器。
     *
     * @param executor 虚拟线程执行器
     * @return 任务执行器
     */
    @Bean(name = "agentTriggerTaskExecutor")
    public TaskExecutor agentTriggerTaskExecutor(
            @Qualifier("agentTriggerExecutorService") ExecutorService executor) {
        return executor::execute;
    }
}
