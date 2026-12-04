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

package com.iboot.ai.domain.mcp;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MCP 服务配置与最近发现结果。
 *
 * <p>令牌不在此模型中保存；{@code authEnvVar} 只是环境变量名，连接时由基础设施层解析。
 * 允许工具为空表示不注册任何工具；显式只读工具必须是允许工具的子集。
 *
 * @param id                   数据库主键
 * @param name                 服务短名，用于工具名前缀
 * @param url                  MCP 服务地址
 * @param transport            传输方式
 * @param enabled              是否启用
 * @param headers              非敏感请求头
 * @param authHeaderName       认证头名称
 * @param authEnvVar           认证令牌环境变量名
 * @param authPrefix           认证头前缀
 * @param allowedTools         允许注册的工具名
 * @param readOnlyTools        显式放行为只读的工具名
 * @param tools                最近一次发现到的全部工具
 * @param toolsUpdatedAt       工具快照更新时间
 * @param lastCheckAt          最近检查时间
 * @param lastError            最近检查错误
 * @param requestTimeoutSeconds 单次调用超时秒数
 * @param createdBy            创建人
 * @param createTime           创建时间
 * @param updateTime           更新时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record McpServer(Long id,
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
                        LocalDateTime toolsUpdatedAt,
                        LocalDateTime lastCheckAt,
                        String lastError,
                        int requestTimeoutSeconds,
                        String createdBy,
                        LocalDateTime createTime,
                        LocalDateTime updateTime) {

    /**
     * 规范化集合与请求头，避免运行期空值。
     */
    public McpServer {
        headers = headers == null ? Map.of() : Map.copyOf(headers);
        allowedTools = allowedTools == null ? Set.of() : Set.copyOf(allowedTools);
        readOnlyTools = readOnlyTools == null ? Set.of() : Set.copyOf(readOnlyTools);
        tools = tools == null ? List.of() : List.copyOf(tools);
    }

    /**
     * 判断服务最近一次检查是否成功。
     *
     * @return 已检查且无错误时返回 {@code true}
     */
    public boolean reachable() {
        return lastCheckAt != null && (lastError == null || lastError.isBlank());
    }

    /**
     * 判断服务是否配置了认证。
     *
     * @return 同时配置认证头与环境变量名时返回 {@code true}
     */
    public boolean hasAuthentication() {
        return authHeaderName != null && !authHeaderName.isBlank()
                && authEnvVar != null && !authEnvVar.isBlank();
    }
}
