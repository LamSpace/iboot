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

package com.iboot.kernel.security.exchange;

import java.util.Set;

/**
 * 内部服务获取服务令牌的客户端。
 *
 * <p>服务以自己的机密客户端身份请求 {@code client_credentials}，拿到限定受众与权限的
 * 短生命周期令牌。实现必须在失败时抛出 {@link ServiceTokenException}，不得回退到用户令牌、
 * PAT、匿名调用或长期共享 bearer。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public interface ServiceTokenClient {

    /**
     * 获取服务令牌。
     *
     * @param audience 目标受众
     * @param scopes 请求的权限码集合，可为空
     * @return 服务令牌原文
     * @throws ServiceTokenException 未启用、配置缺失、认证服务不可用或请求被拒绝时抛出
     */
    String token(String audience, Set<String> scopes);
}
