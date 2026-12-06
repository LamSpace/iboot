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

import com.iboot.ai.application.service.agentgraph.AgentGraphRunService;
import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.interfaces.dto.AgentConfirmRequest;
import com.iboot.ai.interfaces.dto.AgentGraphRunRequest;
import com.iboot.ai.interfaces.dto.AgentGraphRunView;
import com.iboot.ai.interfaces.dto.AgentGraphSummary;
import com.iboot.kernel.security.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 图编排接口。
 *
 * <p>启动与批准返回 202 与当前运行视图，客户端轮询查询接口；
 * 所有端点要求 {@code ai:agent:use}，运行按用户隔离。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@RestController
@RequestMapping("/api/ai/agent/graphs")
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = {"enabled", "graph.enabled"}, havingValue = "true")
public class AgentGraphController {

    private final AgentGraphRunService runService;

    /**
     * 创建控制器。
     *
     * @param runService 图运行服务
     */
    public AgentGraphController(AgentGraphRunService runService) {
        this.runService = runService;
    }

    /**
     * 列出已注册图。
     *
     * @return 图摘要
     */
    @GetMapping
    @PreAuthorize("hasAuthority('ai:agent:use')")
    public List<AgentGraphSummary> list() {
        return runService.list();
    }

    /**
     * 启动图运行。
     *
     * @param graphName 图名称
     * @param request   启动请求，可为空
     * @return 运行视图
     */
    @PostMapping("/{graphName}/runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAuthority('ai:agent:use')")
    public AgentGraphRunView start(@PathVariable String graphName,
                                   @Valid @RequestBody(required = false) AgentGraphRunRequest request) {
        String input = request == null || request.input() == null ? "" : request.input();
        return runService.start(context(), graphName, input);
    }

    /**
     * 查询图运行。
     *
     * @param runId 运行 ID
     * @return 运行视图
     */
    @GetMapping("/runs/{runId}")
    @PreAuthorize("hasAuthority('ai:agent:use')")
    public AgentGraphRunView query(@PathVariable long runId) {
        return runService.query(context(), runId);
    }

    /**
     * 确认或拒绝待确认动作。
     *
     * @param runId   运行 ID
     * @param request 确认请求
     * @return 运行视图
     */
    @PostMapping("/runs/{runId}/confirm")
    @PreAuthorize("hasAuthority('ai:agent:use')")
    public AgentGraphRunView confirm(@PathVariable long runId,
                                     @RequestBody AgentConfirmRequest request) {
        return runService.confirm(context(), runId, request.approve());
    }

    private AgentContext context() {
        return new AgentContext(SecurityUtils.getCurrentUserId(), SecurityUtils.getCurrentBearerToken(),
                SecurityUtils.getCurrentPermissions(), null, null, action -> { });
    }
}
