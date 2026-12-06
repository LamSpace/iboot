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
import com.iboot.ai.infrastructure.tool.AdminToolSupport;
import com.iboot.ai.infrastructure.tool.ToolArguments;
import com.iboot.ai.infrastructure.tool.ToolResultTrimmer;
import com.iboot.ai.infrastructure.tool.WorkflowApiClient;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 查询审批详情只读工具。
 *
 * <p>以调用者身份调用审批服务的内部工具端点，返回申请与审批历史；
 * 所需权限为 {@code approval:approve}。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class QueryApprovalDetailTool extends AdminToolSupport {

    /**
     * 工具名。
     */
    public static final String NAME = "query_approval_detail";

    private static final String PERMISSION = "approval:approve";

    private final WorkflowApiClient client;

    /**
     * 创建工具。
     *
     * @param client  下游客户端
     * @param trimmer 结果裁剪器
     */
    public QueryApprovalDetailTool(WorkflowApiClient client, ToolResultTrimmer trimmer) {
        super(trimmer);
        this.client = client;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "查询指定请假申请的详情与审批历史，返回申请字段、状态与历史节点。";
    }

    @Override
    public Map<String, Object> parameterSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("id", property("integer", "请假申请 ID"));
        return objectSchema(properties, List.of("id"));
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
        Long id = ToolArguments.longValue(arguments, "id");
        if (id == null) {
            return ToolOutcome.failed("缺少申请 ID");
        }
        return readOnlyCall(context, PERMISSION, () -> client.detail(context.bearerToken(), id));
    }
}
