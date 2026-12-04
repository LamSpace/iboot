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

import com.iboot.ai.application.service.mcp.McpServerApplicationService;
import com.iboot.ai.domain.mcp.McpToolDescriptor;
import com.iboot.ai.interfaces.dto.McpServerRequest;
import com.iboot.ai.interfaces.dto.McpServerResponse;
import com.iboot.kernel.logging.BusinessTypeEnum;
import com.iboot.kernel.logging.Log;
import com.iboot.kernel.security.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * MCP 服务管理接口。
 *
 * <p>全部端点要求 {@code ai:mcp:manage}。认证令牌不进入请求或响应；新增、修改、删除与刷新
 * 记录操作日志，但不保存请求与响应正文。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@RestController
@RequestMapping("/api/ai/mcp/servers")
@ConditionalOnProperty(prefix = "iboot.ai.mcp", name = "enabled", havingValue = "true")
public class McpServerController {

    private final McpServerApplicationService service;

    /**
     * 创建控制器。
     *
     * @param service MCP 应用服务
     */
    public McpServerController(McpServerApplicationService service) {
        this.service = service;
    }

    /**
     * 查询全部 MCP 服务。
     *
     * @return 服务列表
     */
    @GetMapping
    @PreAuthorize("hasAuthority('ai:mcp:manage')")
    public List<McpServerResponse> list() {
        return service.list().stream().map(McpServerResponse::from).toList();
    }

    /**
     * 查询单个服务。
     *
     * @param id 服务 ID
     * @return 服务
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('ai:mcp:manage')")
    public McpServerResponse get(@PathVariable long id) {
        return McpServerResponse.from(service.get(id));
    }

    /**
     * 查询最近一次工具快照。
     *
     * @param id 服务 ID
     * @return 工具快照
     */
    @GetMapping("/{id}/tools")
    @PreAuthorize("hasAuthority('ai:mcp:manage')")
    public List<McpToolDescriptor> tools(@PathVariable long id) {
        return service.tools(id);
    }

    /**
     * 新建服务。
     *
     * @param request 请求
     * @return 创建后的服务
     */
    @PostMapping
    @PreAuthorize("hasAuthority('ai:mcp:manage')")
    @Log(title = "MCP 服务", businessType = BusinessTypeEnum.INSERT,
            isSaveResponseData = false)
    public McpServerResponse create(@Valid @RequestBody McpServerRequest request) {
        return McpServerResponse.from(service.create(request, SecurityUtils.getCurrentUsername()));
    }

    /**
     * 更新服务。
     *
     * @param id      服务 ID
     * @param request 请求
     * @return 更新后的服务
     */
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('ai:mcp:manage')")
    @Log(title = "MCP 服务", businessType = BusinessTypeEnum.UPDATE,
            isSaveResponseData = false)
    public McpServerResponse update(@PathVariable long id, @Valid @RequestBody McpServerRequest request) {
        return McpServerResponse.from(service.update(id, request));
    }

    /**
     * 删除服务。
     *
     * @param id 服务 ID
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('ai:mcp:manage')")
    @Log(title = "MCP 服务", businessType = BusinessTypeEnum.DELETE, isSaveResponseData = false)
    public void delete(@PathVariable long id) {
        service.delete(id);
    }

    /**
     * 刷新服务并返回最新状态。
     *
     * @param id 服务 ID
     * @return 刷新后的服务
     */
    @PostMapping("/{id}/refresh")
    @PreAuthorize("hasAuthority('ai:mcp:manage')")
    @Log(title = "MCP 刷新", businessType = BusinessTypeEnum.UPDATE, isSaveResponseData = false)
    public McpServerResponse refresh(@PathVariable long id) {
        return McpServerResponse.from(service.refresh(id));
    }
}
