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

import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.WikiRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Wiki 页面状态指标注册器。
 *
 * <p>从数据库按状态统计页面数量并提供给 Prometheus gauge；统计失败时返回空映射，不影响业务请求。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@ConditionalOnProperty(prefix = "iboot.ai.wiki", name = "enabled", havingValue = "true")
public class WikiMetricsRegistrar {

    /**
     * 创建并注册 Wiki 指标。
     *
     * @param aiMetrics 指标组件
     * @param repository Wiki 仓储
     */
    public WikiMetricsRegistrar(AiMetrics aiMetrics, WikiRepository repository) {
        aiMetrics.registerWikiPageGauge(() -> {
            try {
                Map<String, Integer> counts = new LinkedHashMap<>();
                for (Map.Entry<WikiPageStatus, Integer> entry : repository.countPagesByStatus().entrySet()) {
                    counts.put(entry.getKey().name(), entry.getValue());
                }
                return counts;
            } catch (RuntimeException e) {
                return Map.of();
            }
        });
    }
}
