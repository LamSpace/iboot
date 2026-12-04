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

/**
 * MCP 传输方式。
 *
 * <p>只支持基于 HTTP 的两种传输；stdio 不在枚举中，配置与接口无法选择它。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public enum McpTransport {

    /**
     * 服务端推送事件（SSE）。
     */
    SSE,

    /**
     * 可流式 HTTP。
     */
    STREAMABLE_HTTP
}
