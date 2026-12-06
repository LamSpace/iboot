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

package com.iboot.auth.infrastructure.security;

import io.jsonwebtoken.Claims;

import java.util.Set;

/**
 * 令牌交换的主体快照。
 *
 * <p>由 {@link TokenExchangeSubjectResolver} 在验签与撤销校验后构造，只保留交换所需的声明与
 * 主体有效权限；不包含令牌原文。
 *
 * @param claims 已验签的令牌声明
 * @param pat 是否为个人访问令牌
 * @param service 是否为服务令牌
 * @param effectivePermissions 主体当前有效权限
 * @author iBoot Team
 * @since 1.0.0
 */
public record TokenExchangeSubject(Claims claims, boolean pat, boolean service,
                                   Set<String> effectivePermissions) {
}
