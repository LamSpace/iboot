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

import com.iboot.auth.domain.model.AuthUser;
import com.iboot.kernel.security.Constants;
import com.iboot.kernel.security.SessionKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SessionRevocationLogoutHandler} 的 web 会话撤销测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class SessionRevocationLogoutHandlerTest {

    private RedisTemplate<String, Object> redisTemplate;

    private ValueOperations<String, Object> values;

    private SessionRevocationLogoutHandler handler;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(RedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        handler = new SessionRevocationLogoutHandler(redisTemplate);
    }

    /**
     * 表单登出只撤销 web 类型在线映射，不影响 CLI 会话。
     */
    @Test
    void logoutRevokesOnlyWebSession() {
        String webKey = SessionKeys.onlineTokenKey(7L, SessionKeys.WEB);
        when(values.get(webKey)).thenReturn("sid-web");

        handler.logout(new MockHttpServletRequest(), new MockHttpServletResponse(), authentication());

        verify(redisTemplate).delete(Constants.LOGIN_TOKEN_KEY + "sid-web");
        verify(redisTemplate).delete(webKey);
        verify(redisTemplate, never()).delete(SessionKeys.onlineTokenKey(7L, SessionKeys.CLI));
        verify(redisTemplate, never()).delete(SessionKeys.legacyOnlineTokenKey(7L));
    }

    /**
     * web 新键缺失时兼容清理旧键与匹配会话。
     */
    @Test
    void logoutFallsBackToLegacyWebMapping() {
        String legacyKey = SessionKeys.legacyOnlineTokenKey(7L);
        when(values.get(legacyKey)).thenReturn("sid-legacy");

        handler.logout(new MockHttpServletRequest(), new MockHttpServletResponse(), authentication());

        verify(redisTemplate).delete(Constants.LOGIN_TOKEN_KEY + "sid-legacy");
        verify(redisTemplate).delete(legacyKey);
        verify(redisTemplate, never()).delete(SessionKeys.onlineTokenKey(7L, SessionKeys.CLI));
    }

    /**
     * 仅存在 CLI 会话时表单登出不删除任何会话。
     */
    @Test
    void logoutWithoutWebMappingLeavesCliSession() {
        handler.logout(new MockHttpServletRequest(), new MockHttpServletResponse(), authentication());

        verify(redisTemplate, never()).delete(anyString());
    }

    private Authentication authentication() {
        PortalUserPrincipal principal = new PortalUserPrincipal(
                new AuthUser(7L, "alice", "encoded", "Alice", null, 3L, 1, List.of(1L)),
                List.of("user:list"), List.of("admin"),
                "127.0.0.1", "browser", "Linux", LocalDateTime.now());
        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(principal);
        return authentication;
    }
}
