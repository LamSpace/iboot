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
import com.iboot.ai.application.service.agent.AgentTriggerRequest;
import com.iboot.ai.application.service.agent.AgentTriggerResult;
import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.domain.agent.AgentTriggerStatus;
import com.iboot.kernel.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 集群内声明式触发入口。
 *
 * <p>只允许 `iboot-workflow` 与 `iboot-job` 调用；用户在场触发使用派生令牌中的 `act`，
 * 无用户令牌的任务失败分析使用服务令牌的 `client_id`。身份、权限与令牌都来自请求，
 * 不接受请求体中的身份字段。未配置触发定义时返回 204，接受执行时返回 202，
 * 重复幂等键返回已有结果。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@RestController
@RequestMapping("/internal/agent-triggers")
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = {"enabled", "triggers.enabled"}, havingValue = "true")
@Hidden
public class InternalAgentTriggerController {

    private final AgentTriggerApplicationService triggerService;

    /**
     * 创建控制器。
     *
     * @param triggerService 触发应用服务
     */
    public InternalAgentTriggerController(AgentTriggerApplicationService triggerService) {
        this.triggerService = triggerService;
    }

    /**
     * 上报一次业务事件并触发智能体。
     *
     * @param request 触发请求
     * @return 202 接受、200 重复、204 无操作
     */
    @PostMapping("/runs")
    @PreAuthorize("hasAuthority('ai:agent:use')")
    public ResponseEntity<AgentTriggerResult> trigger(@RequestBody AgentTriggerRequest request) {
        AgentContext context = AgentContext.start(SecurityUtils.getCurrentUserId(),
                SecurityUtils.getCurrentBearerToken(), SecurityUtils.getCurrentPermissions(), action -> { });
        String caller = SecurityUtils.isServicePrincipal()
                ? SecurityUtils.getCurrentClientId()
                : SecurityUtils.getCurrentAct();
        AgentTriggerResult result = triggerService.trigger(context, caller, request);
        if (result.noop()) {
            return ResponseEntity.noContent().build();
        }
        HttpStatus status = result.status() == AgentTriggerStatus.RECEIVED
                ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result);
    }
}
