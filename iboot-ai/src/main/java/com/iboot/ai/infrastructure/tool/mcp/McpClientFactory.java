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

package com.iboot.ai.infrastructure.tool.mcp;

import com.iboot.ai.domain.mcp.McpServer;
import io.agentscope.core.tool.mcp.McpClientWrapper;

/**
 * MCP 客户端工厂。
 *
 * <p>抽成接口以便注册表测试替换真实连接；生产实现使用 AgentScope MCP 客户端。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@FunctionalInterface
public interface McpClientFactory {

    /**
     * 创建并连接 MCP 客户端。
     *
     * @param server 服务配置
     * @param token  已解析的认证令牌；未配置认证时为 {@code null}
     * @return 已构建但尚未初始化的客户端
     */
    McpClientWrapper create(McpServer server, String token);
}
