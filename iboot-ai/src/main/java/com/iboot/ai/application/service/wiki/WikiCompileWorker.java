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

package com.iboot.ai.application.service.wiki;

import com.iboot.ai.domain.wiki.WikiCompileJob;
import com.iboot.ai.infrastructure.config.WikiProperties;
import com.iboot.ai.infrastructure.persistence.WikiRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Wiki 编译 worker。
 *
 * <p>定时在事务中认领一条编译任务并标记处理中，然后在事务外执行模型编译与增量合并；
 * 失败由编译服务写入错误码与下次重试时间。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@ConditionalOnProperty(prefix = "iboot.ai.wiki", name = "enabled", havingValue = "true")
public class WikiCompileWorker {

    private static final Logger log = LoggerFactory.getLogger(WikiCompileWorker.class);

    private final WikiRepository repository;

    private final WikiCompilationService compilationService;

    private final WikiProperties properties;

    private final TransactionTemplate transactionTemplate;

    /**
     * 创建 worker。
     *
     * @param repository            Wiki 仓储
     * @param compilationService    编译服务
     * @param properties            Wiki 配置
     * @param transactionTemplate   事务模板
     */
    public WikiCompileWorker(WikiRepository repository, WikiCompilationService compilationService,
                             WikiProperties properties, TransactionTemplate transactionTemplate) {
        this.repository = repository;
        this.compilationService = compilationService;
        this.properties = properties;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 轮询并处理一条待编译任务。
     */
    @Scheduled(fixedDelayString = "${iboot.ai.wiki.poll-interval-ms:5000}")
    public void poll() {
        Long jobId;
        try {
            jobId = transactionTemplate.execute(status -> claim());
        } catch (RuntimeException e) {
            log.warn("认领 Wiki 编译任务失败：{}", e.getMessage());
            return;
        }
        if (jobId != null) {
            try {
                compilationService.process(jobId);
            } catch (RuntimeException e) {
                log.error("处理 Wiki 编译任务失败，jobId={}", jobId, e);
            }
        }
    }

    private Long claim() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime staleBefore = now.minusMinutes(properties.getStaleMinutes());
        List<WikiCompileJob> jobs = repository.findClaimableJobs(now, staleBefore,
                properties.getMaxAttempts(), 1);
        if (jobs.isEmpty()) {
            return null;
        }
        WikiCompileJob job = jobs.getFirst();
        if (!repository.markJobRunning(job.id(), now)) {
            return null;
        }
        return job.id();
    }
}
