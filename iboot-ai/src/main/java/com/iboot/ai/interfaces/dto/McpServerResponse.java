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

package com.iboot.ai.interfaces.dto;

import com.iboot.ai.domain.mcp.McpServer;
import com.iboot.ai.domain.mcp.McpToolDescriptor;
import com.iboot.ai.domain.mcp.McpTransport;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MCP 服务视图。
 *
 * <p>只返回认证头与环境变量名，不返回令牌值。
 *
 * @param id                   服务 ID
 * @param name                 服务短名
 * @param url                  MCP 地址
 * @param transport            传输方式
 * @param enabled              是否启用
 * @param headers              非敏感请求头
 * @param authHeaderName       认证头名称
 * @param authEnvVar           认证令牌环境变量名
 * @param authPrefix           认证头前缀
 * @param allowedTools         允许工具
 * @param readOnlyTools        显式只读工具
 * @param tools                最近发现到的工具
 * @param toolCount            工具数量
 * @param toolsUpdatedAt       快照时间
 * @param lastCheckAt          最近检查时间
 * @param lastError            最近检查错误
 * @param reachable            最近检查是否成功
 * @param requestTimeoutSeconds 单次调用超时秒数
 * @param createTime           创建时间
 * @param updateTime           更新时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record McpServerResponse(Long id,
                                String name,
                                String url,
                                McpTransport transport,
                                boolean enabled,
                                Map<String, String> headers,
                                String authHeaderName,
                                String authEnvVar,
                                String authPrefix,
                                Set<String> allowedTools,
                                Set<String> readOnlyTools,
                                List<McpToolDescriptor> tools,
                                int toolCount,
                                LocalDateTime toolsUpdatedAt,
                                LocalDateTime lastCheckAt,
                                String lastError,
                                boolean reachable,
                                int requestTimeoutSeconds,
                                LocalDateTime createTime,
                                LocalDateTime updateTime) {

    /**
     * 从领域对象生成视图。
     *
     * @param server MCP 服务
     * @return 服务视图
     */
    public static McpServerResponse from(McpServer server) {
        return new McpServerResponse(server.id(), server.name(), server.url(), server.transport(),
                server.enabled(), server.headers(), server.authHeaderName(), server.authEnvVar(),
                server.authPrefix(), server.allowedTools(), server.readOnlyTools(), server.tools(),
                server.tools().size(), server.toolsUpdatedAt(), server.lastCheckAt(), server.lastError(),
                server.reachable(), server.requestTimeoutSeconds(), server.createTime(), server.updateTime());
    }
}
