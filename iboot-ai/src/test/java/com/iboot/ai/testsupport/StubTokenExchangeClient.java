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

package com.iboot.ai.testsupport;

import com.iboot.kernel.security.exchange.TokenExchangeClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 测试用的令牌交换客户端。
 *
 * <p>返回可辨识的派生令牌并记录每次调用的受众与 scope，用于断言调用点确实走了交换，
 * 而不是转发原始令牌。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public final class StubTokenExchangeClient implements TokenExchangeClient {

    private static final String PREFIX = "derived-";

    private final List<String> calls = new ArrayList<>();

    private final boolean passthrough;

    /**
     * 创建返回带前缀派生令牌的桩。
     */
    public StubTokenExchangeClient() {
        this(false);
    }

    /**
     * 创建桩。
     *
     * @param passthrough 为 {@code true} 时原样返回主体令牌，用于需要匹配既有契约桩的测试
     */
    public StubTokenExchangeClient(boolean passthrough) {
        this.passthrough = passthrough;
    }

    /**
     * 交换并记录调用参数。
     *
     * @param subjectToken 原始令牌
     * @param audience 目标受众
     * @param scopes 请求权限
     * @return 派生令牌
     */
    @Override
    public String exchange(String subjectToken, String audience, Set<String> scopes) {
        calls.add(audience + ":" + scopes);
        return passthrough ? subjectToken : PREFIX + subjectToken;
    }

    /**
     * 获取调用记录。
     *
     * @return 每次调用的「受众:scope」描述
     */
    public List<String> calls() {
        return calls;
    }
}
