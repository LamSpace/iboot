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

package com.iboot.ai.interfaces.controller;

import com.iboot.ai.application.service.agent.AgentTriggerApplicationService;
import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.interfaces.dto.AgentTriggerView;
import com.iboot.kernel.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 声明式触发查询接口。
 *
 * <p>普通用户只能查询自己发起的触发记录；持有 {@code job:log} 的用户还可以按任务查询
 * 服务主体发起的失败分析。结果文本按触发 ID 返回，供审批或任务页面关联展示。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Tag(name = "智能体触发", description = "声明式触发的状态与结果查询")
@RestController
@RequestMapping("/api/ai/agent/triggers")
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = {"enabled", "triggers.enabled"}, havingValue = "true")
public class AgentTriggerController {

    private final AgentTriggerApplicationService triggerService;

    /**
     * 创建控制器。
     *
     * @param triggerService 触发应用服务
     */
    public AgentTriggerController(AgentTriggerApplicationService triggerService) {
        this.triggerService = triggerService;
    }

    /**
     * 查询一条触发记录。
     *
     * @param id 触发 ID
     * @return 触发视图
     */
    @Operation(summary = "查询触发记录")
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('ai:agent:use', 'job:log')")
    public AgentTriggerView find(@PathVariable long id) {
        return triggerService.find(context(), id);
    }

    /**
     * 按来源与业务引用查询触发记录。
     *
     * @param source    来源
     * @param sourceRef 业务引用
     * @return 触发视图列表
     */
    @Operation(summary = "按业务引用查询触发记录")
    @GetMapping
    @PreAuthorize("hasAnyAuthority('ai:agent:use', 'job:log')")
    public List<AgentTriggerView> list(@RequestParam String source, @RequestParam String sourceRef) {
        return triggerService.list(context(), source, sourceRef);
    }

    private AgentContext context() {
        return AgentContext.start(SecurityUtils.getCurrentUserId(), SecurityUtils.getCurrentBearerToken(),
                SecurityUtils.getCurrentPermissions(), action -> { });
    }
}
