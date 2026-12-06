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

package com.iboot.ai.infrastructure.tool.admin;

import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.domain.agent.ToolOutcome;
import com.iboot.ai.infrastructure.tool.JobApiClient;
import com.iboot.ai.infrastructure.tool.AdminToolSupport;
import com.iboot.ai.infrastructure.tool.ToolArguments;
import com.iboot.ai.infrastructure.tool.ToolResultTrimmer;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 查询定时任务只读工具。
 *
 * <p>以调用者身份调用调度服务的内部工具端点，结果经统一裁剪后返回；
 * 所需权限为 {@code job:list}。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class QueryJobsTool extends AdminToolSupport {

    /**
     * 工具名。
     */
    public static final String NAME = "query_jobs";

    private static final String PERMISSION = "job:list";

    private final JobApiClient client;

    /**
     * 创建工具。
     *
     * @param client  下游客户端
     * @param trimmer 结果裁剪器
     */
    public QueryJobsTool(JobApiClient client, ToolResultTrimmer trimmer) {
        super(trimmer);
        this.client = client;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "按任务名称或状态分页查询定时任务，返回任务名、任务组、cron 表达式与启停状态。";
    }

    @Override
    public Map<String, Object> parameterSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("jobName", property("string", "任务名称关键字，模糊匹配"));
        properties.put("status", property("integer", "状态：0-暂停，1-正常"));
        properties.put("pageNum", property("integer", "页码，从 1 开始"));
        properties.put("pageSize", property("integer", "每页数量，最多 " + DEFAULT_PAGE_SIZE + " 条"));
        return objectSchema(properties, List.of());
    }

    @Override
    public boolean readOnly() {
        return true;
    }

    @Override
    public String requiredPermission() {
        return PERMISSION;
    }

    @Override
    public ToolOutcome execute(AgentContext context, Map<String, Object> arguments) {
        return readOnlyCall(context, PERMISSION, () -> client.jobs(
                context.bearerToken(),
                ToolArguments.string(arguments, "jobName"),
                ToolArguments.integer(arguments, "status", null),
                pageNum(arguments),
                pageSize(arguments)));
    }
}
