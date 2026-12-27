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

import com.iboot.auth.application.service.CredentialAuthenticator;
import com.iboot.auth.domain.model.AuthUser;
import com.iboot.kernel.security.Constants;
import com.iboot.kernel.security.SessionKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PortalTokenCustomizerTest {

    private RedisTemplate<String, Object> redisTemplate;

    private ValueOperations<String, Object> values;

    private CredentialAuthenticator authenticator;

    private AuthServerProperties properties;

    private PortalTokenCustomizer customizer;

    private PortalUserPrincipal principal;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(RedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        authenticator = mock(CredentialAuthenticator.class);
        when(authenticator.sessionTimeoutMinutes()).thenReturn(30L);
        properties = new AuthServerProperties();
        customizer = new PortalTokenCustomizer(redisTemplate, authenticator, properties);
        principal = new PortalUserPrincipal(
                new AuthUser(7L, "alice", "encoded", "Alice", null, 3L, 1, List.of(1L)),
                List.of("user:list"), List.of("admin"),
                "127.0.0.1", "curl", "Linux", LocalDateTime.now());
    }

    @Test
    void portalLoginEvictsPreviousPortalSessionAndWritesWebMapping() {
        customizer.customize(context(properties.getClientId(),
                AuthorizationGrantType.AUTHORIZATION_CODE, "sid-portal"));

        verify(authenticator).evictPreviousSession(7L, "web");
        verify(values).set(eq(Constants.LOGIN_TOKEN_KEY + "sid-portal"), any(),
                eq(30L), eq(TimeUnit.MINUTES));
        verify(values).set(eq(SessionKeys.onlineTokenKey(7L, "web")), eq("sid-portal"),
                eq(30L), eq(TimeUnit.MINUTES));
        assertThat(sessionClientType("sid-portal")).isEqualTo("web");
    }

    @Test
    void cliLoginEvictsOnlyCliSessionAndWritesCliMapping() {
        customizer.customize(context(properties.getCliClientId(),
                AuthorizationGrantType.AUTHORIZATION_CODE, "sid-cli"));

        verify(authenticator).evictPreviousSession(7L, "cli");
        verify(authenticator, never()).evictPreviousSession(7L, "web");
        verify(values).set(eq(Constants.LOGIN_TOKEN_KEY + "sid-cli"), any(),
                eq(30L), eq(TimeUnit.MINUTES));
        verify(values).set(eq(SessionKeys.onlineTokenKey(7L, "cli")), eq("sid-cli"),
                eq(30L), eq(TimeUnit.MINUTES));
        verify(values, never()).set(eq(SessionKeys.onlineTokenKey(7L, "web")), any(),
                anyLong(), any());
        assertThat(sessionClientType("sid-cli")).isEqualTo("cli");
    }

    @Test
    void portalRefreshKeepsWebMappingWithoutEviction() {
        customizer.customize(context(properties.getClientId(),
                AuthorizationGrantType.REFRESH_TOKEN, "sid-portal"));

        verify(authenticator, never()).evictPreviousSession(anyLong(), anyString());
        verify(values).set(eq(SessionKeys.onlineTokenKey(7L, "web")), eq("sid-portal"),
                eq(30L), eq(TimeUnit.MINUTES));
    }

    @Test
    void cliRefreshKeepsCliMappingWithoutEviction() {
        customizer.customize(context(properties.getCliClientId(),
                AuthorizationGrantType.REFRESH_TOKEN, "sid-cli"));

        verify(authenticator, never()).evictPreviousSession(anyLong(), anyString());
        verify(values).set(eq(SessionKeys.onlineTokenKey(7L, "cli")), eq("sid-cli"),
                eq(30L), eq(TimeUnit.MINUTES));
        verify(values, never()).set(eq(SessionKeys.onlineTokenKey(7L, "web")), any(),
                anyLong(), any());
    }

    @Test
    void unknownClientFallsBackToSanitizedClientId() {
        customizer.customize(context("custom-cli", AuthorizationGrantType.AUTHORIZATION_CODE, "sid-custom"));

        verify(authenticator).evictPreviousSession(7L, "custom-cli");
        verify(values).set(eq(SessionKeys.onlineTokenKey(7L, "custom-cli")), eq("sid-custom"),
                eq(30L), eq(TimeUnit.MINUTES));
        assertThat(sessionClientType("sid-custom")).isEqualTo("custom-cli");
    }

    @Test
    void invalidClientIdFallsBackToOther() {
        customizer.customize(context("bad client", AuthorizationGrantType.AUTHORIZATION_CODE, "sid-invalid"));

        verify(authenticator).evictPreviousSession(7L, "other");
        verify(values).set(eq(SessionKeys.onlineTokenKey(7L, "other")), eq("sid-invalid"),
                eq(30L), eq(TimeUnit.MINUTES));
        assertThat(sessionClientType("sid-invalid")).isEqualTo("other");
    }

    @Test
    void serviceTokenCarriesServiceClaimsWithoutSession() {
        AuthServerProperties.ServiceClient serviceClient = new AuthServerProperties.ServiceClient();
        serviceClient.setAudiences(List.of("iboot-ai"));
        serviceClient.setScopes(List.of("ai:agent:use", "job:log"));
        properties.getTokenExchange().getServiceClients().put("iboot-job", serviceClient);

        JwtEncodingContext context = mock(JwtEncodingContext.class);
        RegisteredClient client = RegisteredClient.withId("iboot-job")
                .clientId("iboot-job")
                .clientAuthenticationMethod(org.springframework.security.oauth2.core.ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .scope("ai:agent:use")
                .build();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder();
        when(context.getTokenType()).thenReturn(OAuth2TokenType.ACCESS_TOKEN);
        when(context.getAuthorizationGrantType()).thenReturn(AuthorizationGrantType.CLIENT_CREDENTIALS);
        when(context.getRegisteredClient()).thenReturn(client);
        when(context.getAuthorizedScopes()).thenReturn(Set.of("ai:agent:use"));
        when(context.getClaims()).thenReturn(claims);

        customizer.customize(context);

        JwtClaimsSet result = claims.build();
        assertThat(result.getSubject()).isEqualTo("service:iboot-job");
        assertThat((Object) result.getClaim(Constants.TOKEN_TYPE)).isEqualTo(Constants.SERVICE_TOKEN_TYPE);
        assertThat((Object) result.getClaim(Constants.CLIENT_ID)).isEqualTo("iboot-job");
        assertThat((Object) result.getClaim(Constants.USER_ID)).isEqualTo(Constants.SYSTEM_USER_ID);
        assertThat(result.getAudience()).containsExactly("iboot-ai");
        assertThat((Object) result.getClaim(Constants.PERMISSIONS)).isEqualTo(List.of("ai:agent:use"));
        assertThat((Object) result.getClaim("nickname")).isNull();
        assertThat((Object) result.getClaim(Constants.DEPT_ID)).isNull();
        assertThat((Object) result.getClaim(Constants.ROLES)).isNull();
        verify(values, never()).set(any(), any(), anyLong(), any());
    }

    @SuppressWarnings("unchecked")
    private String sessionClientType(String sessionId) {
        ArgumentCaptor<Object> sessionCaptor = ArgumentCaptor.forClass(Object.class);
        verify(values).set(eq(Constants.LOGIN_TOKEN_KEY + sessionId), sessionCaptor.capture(),
                eq(30L), eq(TimeUnit.MINUTES));
        return (String) ((Map<String, Object>) sessionCaptor.getValue()).get(Constants.CLIENT_TYPE);
    }

    private JwtEncodingContext context(String clientId, AuthorizationGrantType grantType,
                                       String sessionId) {
        JwtEncodingContext context = mock(JwtEncodingContext.class);
        RegisteredClient client = RegisteredClient.withId(clientId)
                .clientId(clientId)
                .clientAuthenticationMethod(org.springframework.security.oauth2.core.ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://localhost/callback")
                .scope("api")
                .build();
        OAuth2Authorization authorization = mock(OAuth2Authorization.class);
        when(authorization.getId()).thenReturn(sessionId);
        when(context.getTokenType()).thenReturn(OAuth2TokenType.ACCESS_TOKEN);
        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(principal);
        when(context.getPrincipal()).thenReturn(authentication);
        when(context.getRegisteredClient()).thenReturn(client);
        when(context.getAuthorizationGrantType()).thenReturn(grantType);
        when(context.getAuthorization()).thenReturn(authorization);
        when(context.getClaims()).thenReturn(JwtClaimsSet.builder());
        return context;
    }
}
