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

import com.iboot.kernel.security.Constants;
import com.iboot.kernel.security.SessionKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;

import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SessionAwareAuthorizationService} 的会话与在线映射清理测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class SessionAwareAuthorizationServiceTest {

    private static final String SESSION_ID = "sid-auth";

    private OAuth2AuthorizationService delegate;

    private RedisTemplate<String, Object> redisTemplate;

    private ValueOperations<String, Object> values;

    private SessionAwareAuthorizationService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        delegate = mock(OAuth2AuthorizationService.class);
        redisTemplate = mock(RedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        service = new SessionAwareAuthorizationService(delegate, redisTemplate);
    }

    /**
     * CLI 会话撤销只清理 cli 在线映射，不影响门户映射或旧键。
     */
    @Test
    void removeCliSessionCleansOnlyCliMapping() {
        OAuth2Authorization authorization = mock(OAuth2Authorization.class);
        when(authorization.getId()).thenReturn(SESSION_ID);
        when(values.get(Constants.LOGIN_TOKEN_KEY + SESSION_ID))
                .thenReturn(Map.of(Constants.USER_ID, 7L, Constants.CLIENT_TYPE, "cli"));
        when(values.get(SessionKeys.onlineTokenKey(7L, "cli"))).thenReturn(SESSION_ID);

        service.remove(authorization);

        verify(delegate).remove(authorization);
        verify(redisTemplate).delete(Constants.LOGIN_TOKEN_KEY + SESSION_ID);
        verify(redisTemplate).delete(SessionKeys.onlineTokenKey(7L, "cli"));
        verify(redisTemplate, never()).delete(SessionKeys.onlineTokenKey(7L, "web"));
        verify(redisTemplate, never()).delete(SessionKeys.legacyOnlineTokenKey(7L));
    }

    /**
     * 会话记录缺失时按 web 兼容清理在线映射与旧键。
     */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void missingSessionFallsBackToWebAndLegacyCleanup() {
        OAuth2Authorization authorization = mock(OAuth2Authorization.class);
        when(authorization.getId()).thenReturn(SESSION_ID);
        OAuth2Authorization.Token accessToken = mock(OAuth2Authorization.Token.class);
        when(accessToken.getClaims()).thenReturn(Map.of("userId", 7L));
        when(authorization.getAccessToken()).thenReturn(accessToken);
        when(values.get(SessionKeys.onlineTokenKey(7L, "web"))).thenReturn(SESSION_ID);
        when(values.get(SessionKeys.legacyOnlineTokenKey(7L))).thenReturn(SESSION_ID);

        service.remove(authorization);

        verify(redisTemplate).delete(SessionKeys.onlineTokenKey(7L, "web"));
        verify(redisTemplate).delete(SessionKeys.legacyOnlineTokenKey(7L));
        verify(redisTemplate, never()).delete(SessionKeys.onlineTokenKey(7L, "cli"));
    }

    /**
     * 无会话记录且无访问令牌声明时不触碰在线映射。
     */
    @Test
    void missingUserIdLeavesOnlineMappingsUntouched() {
        OAuth2Authorization authorization = mock(OAuth2Authorization.class);
        when(authorization.getId()).thenReturn(SESSION_ID);
        when(authorization.getAccessToken()).thenReturn(null);

        service.remove(authorization);

        verify(redisTemplate).delete(Constants.LOGIN_TOKEN_KEY + SESSION_ID);
        verify(redisTemplate, never()).delete(SessionKeys.onlineTokenKey(7L, SessionKeys.WEB));
        verify(redisTemplate, never()).delete(SessionKeys.legacyOnlineTokenKey(7L));
        verify(redisTemplate, never()).delete(SessionKeys.onlineTokenKey(7L, SessionKeys.CLI));
    }
}
