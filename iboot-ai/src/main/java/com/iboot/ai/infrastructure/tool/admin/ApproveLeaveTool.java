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
import com.iboot.ai.domain.agent.PendingAction;
import com.iboot.ai.domain.agent.ToolOutcome;
import com.iboot.ai.infrastructure.tool.AdminApiException;
import com.iboot.ai.infrastructure.tool.AdminToolSupport;
import com.iboot.ai.infrastructure.tool.ToolArguments;
import com.iboot.ai.infrastructure.tool.ToolResultTrimmer;
import com.iboot.ai.infrastructure.tool.WorkflowApiClient;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 审批通过的可写工具。
 *
 * <p>没有一次性授权时只登记待确认动作并返回待确认结果，绝不发起下游请求；
 * 只有确认流程签发的、与工具名和参数摘要完全匹配的授权才能放行。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class ApproveLeaveTool extends AdminToolSupport {

    /**
     * 工具名。
     */
    public static final String NAME = "approve_leave";

    private static final String PERMISSION = "approval:approve";

    private final WorkflowApiClient client;

    /**
     * 创建工具。
     *
     * @param client  下游客户端
     * @param trimmer 结果裁剪器
     */
    public ApproveLeaveTool(WorkflowApiClient client, ToolResultTrimmer trimmer) {
        super(trimmer);
        this.client = client;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "审批通过指定的请假申请；该操作会推进流程并扣减申请人额度，必须先获得用户确认。";
    }

    @Override
    public Map<String, Object> parameterSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("id", property("integer", "请假申请 ID"));
        properties.put("comment", property("string", "审批意见，可为空"));
        return objectSchema(properties, List.of("id"));
    }

    @Override
    public boolean readOnly() {
        return false;
    }

    @Override
    public String requiredPermission() {
        return PERMISSION;
    }

    @Override
    public ToolOutcome execute(AgentContext context, Map<String, Object> arguments) {
        if (!context.hasPermission(PERMISSION)) {
            return ToolOutcome.denied("当前用户没有执行该操作所需的权限：" + PERMISSION);
        }
        Long id = ToolArguments.longValue(arguments, "id");
        if (id == null) {
            return ToolOutcome.failed("缺少申请 ID");
        }
        Map<String, Object> safeArguments = arguments == null ? Map.of() : arguments;
        String digest = ToolArguments.digest(safeArguments);
        if (context.grant() == null || !context.grant().matches(NAME, digest)) {
            if (context.pendingSink() != null) {
                context.pendingSink().submit(new PendingAction(NAME,
                        ToolArguments.canonicalJson(safeArguments), digest));
            }
            return ToolOutcome.pending("已准备审批通过，等待用户确认；确认前不会推进流程或扣减额度。");
        }
        try {
            return ToolOutcome.ok(trimmer.trim(client.approve(context.bearerToken(), id,
                    ToolArguments.string(safeArguments, "comment"))));
        } catch (AdminApiException e) {
            return ToolOutcome.failed(e.getMessage());
        }
    }
}
