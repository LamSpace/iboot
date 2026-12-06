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

package com.iboot.ai.application.service.agent;

import java.util.Map;

/**
 * 一次声明式触发请求。
 *
 * <p>调用方只上报事件、业务引用、幂等键与引用型变量；智能体与 Prompt 由服务端配置决定。
 *
 * @param event    事件名
 * @param sourceRef 业务引用
 * @param eventId  幂等键
 * @param variables 业务变量；只应放 ID 类引用，不放正文
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentTriggerRequest(String event,
                                  String sourceRef,
                                  String eventId,
                                  Map<String, String> variables) {
}
