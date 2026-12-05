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
 * 代表用户换取下游访问令牌的客户端。
 *
 * <p>调用方服务以自己的机密客户端身份向认证服务请求交换，拿到限定受众与权限的派生令牌。
 * 实现类在失败时必须抛出 {@link TokenExchangeException}，不得回退到原始令牌或匿名调用。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public interface TokenExchangeClient {

    /**
     * 交换派生令牌。
     *
     * @param subjectToken 当前用户的原始访问令牌
     * @param audience 目标服务受众
     * @param scopes 请求的权限码集合，可为空
     * @return 派生令牌原文
     * @throws TokenExchangeException 交换未启用、认证服务不可用或请求被拒绝时抛出
     */
    String exchange(String subjectToken, String audience, Set<String> scopes);
}
