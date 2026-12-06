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
import com.iboot.ai.infrastructure.tool.ToolResultTrimmer;
import com.iboot.ai.infrastructure.tool.WorkflowApiClient;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 查询审批待办只读工具。
 *
 * <p>以调用者身份调用审批服务的内部工具端点，只返回指派给当前用户的待办；
 * 所需权限为 {@code approval:approve}。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class QueryApprovalTodoTool extends AdminToolSupport {

    /**
     * 工具名。
     */
    public static final String NAME = "query_approval_todo";

    private static final String PERMISSION = "approval:approve";

    private final WorkflowApiClient client;

    /**
     * 创建工具。
     *
     * @param client  下游客户端
     * @param trimmer 结果裁剪器
     */
    public QueryApprovalTodoTool(WorkflowApiClient client, ToolResultTrimmer trimmer) {
        super(trimmer);
        this.client = client;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "分页查询当前用户的请假待办，返回申请人、请假类型、起止时间、事由与任务 ID。";
    }

    @Override
    public Map<String, Object> parameterSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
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
        return readOnlyCall(context, PERMISSION, () -> client.todo(context.bearerToken(),
                pageNum(arguments), pageSize(arguments)));
    }
}
