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
 * 查询任务执行日志只读工具。
 *
 * <p>以调用者身份调用调度服务的内部工具端点，返回指定任务的执行结果与失败原因；
 * 所需权限为 {@code job:log}。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class QueryJobLogsTool extends AdminToolSupport {

    /**
     * 工具名。
     */
    public static final String NAME = "query_job_logs";

    private static final String PERMISSION = "job:log";

    private final JobApiClient client;

    /**
     * 创建工具。
     *
     * @param client  下游客户端
     * @param trimmer 结果裁剪器
     */
    public QueryJobLogsTool(JobApiClient client, ToolResultTrimmer trimmer) {
        super(trimmer);
        this.client = client;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "分页查询指定定时任务的执行日志，返回执行结果、耗时、开始时间与失败原因。";
    }

    @Override
    public Map<String, Object> parameterSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("jobId", property("integer", "任务 ID"));
        properties.put("pageNum", property("integer", "页码，从 1 开始"));
        properties.put("pageSize", property("integer", "每页数量，最多 " + DEFAULT_PAGE_SIZE + " 条"));
        return objectSchema(properties, List.of("jobId"));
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
        Long jobId = ToolArguments.longValue(arguments, "jobId");
        if (jobId == null) {
            return ToolOutcome.failed("缺少任务 ID");
        }
        return readOnlyCall(context, PERMISSION, () -> client.jobLogs(
                context.bearerToken(), jobId, pageNum(arguments), pageSize(arguments)));
    }
}
