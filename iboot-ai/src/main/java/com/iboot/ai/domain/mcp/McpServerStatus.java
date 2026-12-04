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

/**
 * MCP 服务运行状态视图。
 *
 * @param reachable   最近一次检查是否成功
 * @param toolCount   发现到的工具数量
 * @param lastCheckAt 最近检查时间
 * @param lastError   最近检查错误
 * @author iBoot Team
 * @since 1.0.0
 */
public record McpServerStatus(boolean reachable,
                              int toolCount,
                              LocalDateTime lastCheckAt,
                              String lastError) {

    /**
     * 从服务配置生成状态。
     *
     * @param server MCP 服务
     * @return 状态视图
     */
    public static McpServerStatus from(McpServer server) {
        return new McpServerStatus(server.reachable(), server.tools().size(),
                server.lastCheckAt(), server.lastError());
    }
}
