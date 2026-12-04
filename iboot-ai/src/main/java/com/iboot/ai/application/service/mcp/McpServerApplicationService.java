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

package com.iboot.ai.application.service.mcp;

import com.iboot.ai.domain.mcp.McpServer;
import com.iboot.ai.domain.mcp.McpToolDescriptor;
import com.iboot.ai.domain.mcp.McpToolNames;
import com.iboot.ai.domain.mcp.McpTransport;
import com.iboot.ai.infrastructure.persistence.AiMcpServerRepository;
import com.iboot.ai.infrastructure.tool.mcp.McpServerRegistry;
import com.iboot.ai.interfaces.dto.McpServerRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * MCP 服务管理应用服务。
 *
 * <p>负责配置校验、增删改查与刷新编排。认证令牌只保存环境变量名；启用服务在保存后立即刷新，
 * 刷新失败保存在 {@code lastError}，不回滚已保存的配置。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
@ConditionalOnProperty(prefix = "iboot.ai.mcp", name = "enabled", havingValue = "true")
public class McpServerApplicationService {

    private static final int DEFAULT_TIMEOUT_SECONDS = 30;

    private final AiMcpServerRepository repository;

    private final McpServerRegistry registry;

    /**
     * 创建服务。
     *
     * @param repository 服务仓储
     * @param registry   运行期注册表
     */
    public McpServerApplicationService(AiMcpServerRepository repository, McpServerRegistry registry) {
        this.repository = repository;
        this.registry = registry;
    }

    /**
     * 查询全部服务。
     *
     * @return 服务列表
     */
    public List<McpServer> list() {
        return repository.findAll();
    }

    /**
     * 查询单个服务。
     *
     * @param id 服务 ID
     * @return 服务
     * @throws McpNotFoundException 不存在时抛出
     */
    public McpServer get(long id) {
        return repository.findById(id).orElseThrow(() -> new McpNotFoundException("MCP 服务不存在"));
    }

    /**
     * 创建服务。
     *
     * @param request   创建请求
     * @param createdBy 创建人
     * @return 创建后的服务
     * @throws IllegalArgumentException 配置不合法时抛出
     * @throws McpConflictException    名称冲突时抛出
     */
    public McpServer create(McpServerRequest request, String createdBy) {
        McpServer server = build(request, null, createdBy);
        long id;
        try {
            id = repository.insert(server, createdBy);
        } catch (DuplicateKeyException e) {
            throw new McpConflictException("MCP 服务名已存在：" + request.name());
        }
        if (server.enabled()) {
            registry.refresh(id);
        }
        return get(id);
    }

    /**
     * 更新服务。
     *
     * @param id      服务 ID
     * @param request 更新请求
     * @return 更新后的服务
     * @throws McpNotFoundException     不存在时抛出
     * @throws IllegalArgumentException 配置不合法时抛出
     * @throws McpConflictException     名称冲突时抛出
     */
    public McpServer update(long id, McpServerRequest request) {
        McpServer current = get(id);
        McpServer updated = build(request, current, current.createdBy());
        registry.remove(id);
        try {
            if (repository.update(id, updated) == 0) {
                throw new McpNotFoundException("MCP 服务不存在");
            }
        } catch (DuplicateKeyException e) {
            throw new McpConflictException("MCP 服务名已存在：" + request.name());
        }
        if (updated.enabled()) {
            registry.refresh(id);
        }
        return get(id);
    }

    /**
     * 删除服务。
     *
     * @param id 服务 ID
     * @throws McpNotFoundException 不存在时抛出
     */
    public void delete(long id) {
        get(id);
        registry.remove(id);
        if (repository.softDelete(id) == 0) {
            throw new McpNotFoundException("MCP 服务不存在");
        }
    }

    /**
     * 刷新服务并返回最新状态。
     *
     * @param id 服务 ID
     * @return 刷新后的服务
     * @throws McpNotFoundException 不存在时抛出
     */
    public McpServer refresh(long id) {
        get(id);
        registry.refresh(id).orElseThrow(() -> new McpNotFoundException("MCP 服务不存在"));
        return get(id);
    }

    /**
     * 查询最近一次工具快照。
     *
     * @param id 服务 ID
     * @return 工具快照
     */
    public List<McpToolDescriptor> tools(long id) {
        return get(id).tools();
    }

    private McpServer build(McpServerRequest request, McpServer current, String createdBy) {
        McpToolNames.validateServerName(request.name());
        McpToolNames.validateUrl(request.url());
        if (request.transport() == null) {
            throw new IllegalArgumentException("MCP 传输方式不能为空");
        }
        McpToolNames.validateHeaders(request.headers());
        McpToolNames.validateAuth(request.authHeaderName(), request.authEnvVar(), request.authPrefix());
        Set<String> allowed = set(request.allowedTools());
        Set<String> readOnly = set(request.readOnlyTools());
        McpToolNames.validateToolNames(allowed);
        McpToolNames.validateToolNames(readOnly);
        if (!allowed.containsAll(readOnly)) {
            throw new IllegalArgumentException("只读工具必须全部包含在允许工具中");
        }
        int timeout = request.requestTimeoutSeconds() == null
                ? DEFAULT_TIMEOUT_SECONDS : request.requestTimeoutSeconds();
        if (timeout < 1 || timeout > 300) {
            throw new IllegalArgumentException("调用超时必须在 1 到 300 秒之间");
        }
        return new McpServer(current == null ? null : current.id(), request.name(), request.url(),
                request.transport(), request.enabled(), request.headers(), request.authHeaderName(),
                request.authEnvVar(), request.authPrefix(), allowed, readOnly,
                current == null ? List.of() : current.tools(),
                current == null ? null : current.toolsUpdatedAt(),
                current == null ? null : current.lastCheckAt(),
                current == null ? null : current.lastError(),
                timeout, createdBy, current == null ? LocalDateTime.now() : current.createTime(),
                current == null ? null : current.updateTime());
    }

    private Set<String> set(List<String> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(new LinkedHashSet<>(values));
    }
}
