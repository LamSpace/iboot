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

import com.iboot.ai.domain.mcp.McpTransport;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;

/**
 * MCP 服务创建或更新请求。
 *
 * <p>认证令牌不在此请求中传递；只提交认证头名称、环境变量名与前缀。
 *
 * @param name                服务短名
 * @param url                 MCP 地址
 * @param transport           传输方式
 * @param enabled             是否启用
 * @param headers             非敏感请求头
 * @param authHeaderName      认证头名称
 * @param authEnvVar          认证令牌环境变量名
 * @param authPrefix          认证头前缀
 * @param allowedTools        允许注册的工具名
 * @param readOnlyTools       显式只读工具名
 * @param requestTimeoutSeconds 单次调用超时秒数
 * @author iBoot Team
 * @since 1.0.0
 */
public record McpServerRequest(@NotBlank(message = "MCP 服务名称不能为空") String name,
                               @NotBlank(message = "MCP 服务地址不能为空") String url,
                               @NotNull(message = "MCP 传输方式不能为空") McpTransport transport,
                               boolean enabled,
                               Map<String, String> headers,
                               String authHeaderName,
                               String authEnvVar,
                               String authPrefix,
                               List<String> allowedTools,
                               List<String> readOnlyTools,
                               @Min(value = 1, message = "调用超时不能小于 1 秒")
                               @Max(value = 300, message = "调用超时不能超过 300 秒")
                               Integer requestTimeoutSeconds) {
}
