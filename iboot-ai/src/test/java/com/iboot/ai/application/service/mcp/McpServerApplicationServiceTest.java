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
import com.iboot.ai.domain.mcp.McpServerStatus;
import com.iboot.ai.domain.mcp.McpTransport;
import com.iboot.ai.infrastructure.persistence.AiMcpServerRepository;
import com.iboot.ai.infrastructure.tool.mcp.McpServerRegistry;
import com.iboot.ai.interfaces.dto.McpServerRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link McpServerApplicationService} 的单元测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class McpServerApplicationServiceTest {

    private AiMcpServerRepository repository;

    private McpServerRegistry registry;

    private McpServerApplicationService service;

    @BeforeEach
    void setUp() {
        repository = mock(AiMcpServerRepository.class);
        registry = mock(McpServerRegistry.class);
        service = new McpServerApplicationService(repository, registry);
    }

    /**
     * 创建启用服务后立即刷新并返回配置。
     */
    @Test
    void createsAndRefreshesEnabledServer() {
        McpServer stored = server(9L, true, Set.of("echo"));
        when(repository.insert(any(McpServer.class), eq("admin"))).thenReturn(9L);
        when(repository.findById(9L)).thenReturn(Optional.of(stored));

        McpServer created = service.create(request(true), "admin");

        assertThat(created.id()).isEqualTo(9L);
        verify(registry).refresh(9L);
    }

    /**
     * 创建停用服务不建立连接。
     */
    @Test
    void disabledCreateDoesNotRefresh() {
        when(repository.insert(any(McpServer.class), eq("admin"))).thenReturn(9L);
        when(repository.findById(9L)).thenReturn(Optional.of(server(9L, false, Set.of())));

        service.create(request(false), "admin");

        verify(registry, never()).refresh(anyLong());
    }

    /**
     * 只读工具必须是允许工具的子集。
     */
    @Test
    void rejectsReadOnlyToolOutsideAllowedSet() {
        McpServerRequest invalid = new McpServerRequest("fake", "https://example.com/sse",
                McpTransport.SSE, true, Map.of(), null, null, null,
                List.of("echo"), List.of("write_note"), 30);

        assertThatThrownBy(() -> service.create(invalid, "admin"))
                .isInstanceOf(IllegalArgumentException.class);
        verify(repository, never()).insert(any(), any());
    }

    /**
     * 非法地址与敏感请求头被拒绝。
     */
    @Test
    void rejectsInvalidUrlAndSensitiveHeader() {
        assertThatThrownBy(() -> service.create(new McpServerRequest("fake", "file:///tmp/x",
                McpTransport.SSE, true, Map.of(), null, null, null, List.of(), List.of(), 30), "admin"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.create(new McpServerRequest("fake", "https://example.com/sse",
                McpTransport.SSE, true, Map.of("Authorization", "Bearer x"), null, null, null,
                List.of(), List.of(), 30), "admin"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 名称冲突映射为冲突异常。
     */
    @Test
    void mapsDuplicateNameToConflict() {
        when(repository.insert(any(McpServer.class), eq("admin")))
                .thenThrow(new DuplicateKeyException("duplicate"));

        assertThatThrownBy(() -> service.create(request(true), "admin"))
                .isInstanceOf(McpConflictException.class);
    }

    /**
     * 更新先注销旧客户端，再刷新新配置。
     */
    @Test
    void updateRemovesOldRuntimeThenRefreshes() {
        McpServer current = server(9L, true, Set.of("echo"));
        McpServer updated = server(9L, true, Set.of("echo", "write_note"));
        when(repository.findById(9L)).thenReturn(Optional.of(current), Optional.of(updated));
        when(repository.update(eq(9L), any(McpServer.class))).thenReturn(1);

        service.update(9L, request(true));

        verify(registry).remove(9L);
        verify(registry).refresh(9L);
    }

    /**
     * 删除先注销再逻辑删除。
     */
    @Test
    void deleteRemovesRuntimeThenSoftDeletes() {
        when(repository.findById(9L)).thenReturn(Optional.of(server(9L, true, Set.of())));
        when(repository.softDelete(9L)).thenReturn(1);

        service.delete(9L);

        verify(registry).remove(9L);
        verify(repository).softDelete(9L);
    }

    /**
     * 刷新返回最新状态。
     */
    @Test
    void refreshReturnsLatestServer() {
        McpServer failed = server(9L, true, Set.of());
        when(repository.findById(9L)).thenReturn(Optional.of(failed));
        when(registry.refresh(9L)).thenReturn(Optional.of(failed));

        assertThat(service.refresh(9L).lastError()).isEqualTo("connect timeout");
        assertThat(McpServerStatus.from(failed).reachable()).isFalse();
    }

    /**
     * 不存在的服务返回 404 语义异常。
     */
    @Test
    void missingServerThrowsNotFound() {
        when(repository.findById(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(9L)).isInstanceOf(McpNotFoundException.class);
    }

    private McpServerRequest request(boolean enabled) {
        return new McpServerRequest("fake", "https://example.com/sse", McpTransport.SSE, enabled,
                Map.of("X-Tenant", "demo"), "Authorization", "MCP_TOKEN", "Bearer ",
                List.of("echo"), List.of("echo"), 30);
    }

    private McpServer server(long id, boolean enabled, Set<String> allowed) {
        return new McpServer(id, "fake", "https://example.com/sse", McpTransport.SSE, enabled,
                Map.of("X-Tenant", "demo"), "Authorization", "MCP_TOKEN", "Bearer ", allowed,
                Set.of("echo"), List.of(), LocalDateTime.now(), LocalDateTime.now(),
                "connect timeout", 30, "admin", LocalDateTime.now(), null);
    }
}
