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
import io.jsonwebtoken.Claims;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AccessTokenAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenExchangeAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 令牌交换 provider 的语义测试。
 *
 * <p>覆盖成功签发、受众与 scope 校验、客户端授权类型、TTL 上限与指标记录；
 * 主体校验细节由 {@link TokenExchangeSubjectResolverTest} 覆盖。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@ExtendWith(OutputCaptureExtension.class)
class TokenExchangeAuthenticationProviderTest {

    private static final String ACCESS_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:access_token";

    private static final String SUBJECT_TOKEN = "subject-token";

    private TokenExchangeSubjectResolver subjectResolver;

    private JwtEncoder jwtEncoder;

    private SimpleMeterRegistry meterRegistry;

    private TokenExchangeAuthenticationProvider provider;

    private AuthServerProperties properties;

    @BeforeEach
    void setUp() {
        subjectResolver = mock(TokenExchangeSubjectResolver.class);
        jwtEncoder = mock(JwtEncoder.class);
        Jwt jwt = mock(Jwt.class);
        when(jwt.getTokenValue()).thenReturn("derived-token");
        when(jwtEncoder.encode(any())).thenReturn(jwt);
        meterRegistry = new SimpleMeterRegistry();
        properties = properties();
        provider = new TokenExchangeAuthenticationProvider(subjectResolver, jwtEncoder,
                properties, meterRegistry);
        TokenExchangeSubject subject = new TokenExchangeSubject(claims(null), false, false,
                Set.of("user:list", "job:list", "approval:approve"));
        when(subjectResolver.resolve(SUBJECT_TOKEN)).thenReturn(subject);
    }

    /**
     * 成功交换：签发收窄令牌并返回 issued_token_type。
     */
    @Test
    @DisplayName("成功签发收窄后的派生令牌")
    void issuesNarrowedToken() {
        AuthorizationGrantType grantType = AuthorizationGrantType.TOKEN_EXCHANGE;
        OAuth2TokenExchangeAuthenticationToken request = request(Set.of("iboot-system"),
                Set.of("user:list"), ACCESS_TOKEN_TYPE, grantType);

        OAuth2AccessTokenAuthenticationToken result =
                (OAuth2AccessTokenAuthenticationToken) provider.authenticate(request);

        assertThat(result.getAccessToken().getTokenValue()).isEqualTo("derived-token");
        assertThat(result.getAccessToken().getScopes()).containsExactly("user:list");
        assertThat(result.getAdditionalParameters().get("issued_token_type"))
                .isEqualTo(ACCESS_TOKEN_TYPE);

        ArgumentCaptor<JwtEncoderParameters> captor = ArgumentCaptor.forClass(JwtEncoderParameters.class);
        org.mockito.Mockito.verify(jwtEncoder).encode(captor.capture());
        JwtClaimsSet claims = captor.getValue().getClaims();
        assertThat(claims.getAudience()).containsExactly("iboot-system");
        assertThat((Object) claims.getClaim("act")).isEqualTo(Map.of("sub", "iboot-ai"));
        assertThat((Object) claims.getClaim(Constants.PERMISSIONS)).isEqualTo(List.of("user:list"));
        assertThat(claims.getId()).isEqualTo("session-jti");

        assertThat(meterRegistry.get("iboot.token.exchange")
                .tag("caller", "iboot-ai").tag("result", "success").counter().count())
                .isEqualTo(1.0);
    }

    /**
     * 审批服务受众在允许列表内时可以签发。
     */
    @Test
    @DisplayName("允许为审批服务签发派生令牌")
    void issuesTokenForWorkflowAudience() {
        OAuth2TokenExchangeAuthenticationToken request = request(Set.of("iboot-workflow"),
                Set.of("approval:approve"), ACCESS_TOKEN_TYPE,
                AuthorizationGrantType.TOKEN_EXCHANGE);

        OAuth2AccessTokenAuthenticationToken result =
                (OAuth2AccessTokenAuthenticationToken) provider.authenticate(request);

        assertThat(result.getAccessToken().getTokenValue()).isEqualTo("derived-token");
        ArgumentCaptor<JwtEncoderParameters> captor = ArgumentCaptor.forClass(JwtEncoderParameters.class);
        org.mockito.Mockito.verify(jwtEncoder).encode(captor.capture());
        JwtClaimsSet claims = captor.getValue().getClaims();
        assertThat(claims.getAudience()).containsExactly("iboot-workflow");
        assertThat((Object) claims.getClaim(Constants.PERMISSIONS))
                .isEqualTo(List.of("approval:approve"));
    }

    /**
     * 允许链式交换时，新调用方嵌套在最外层，原调用方保留。
     */
    @Test
    @DisplayName("链式交换保留 act 调用链")
    void chainsDerivedSubjectAndPreservesAct() {
        properties.getTokenExchange().getClients().get("iboot-ai").setAllowDerivedSubject(true);
        Map<String, Object> previousAct = Map.of("sub", "iboot-workflow");
        Claims subjectClaims = claimsWithAct(previousAct);
        when(subjectResolver.resolve(SUBJECT_TOKEN)).thenReturn(new TokenExchangeSubject(subjectClaims,
                false, false, Set.of("approval:approve")));

        provider.authenticate(request(Set.of("iboot-workflow"), Set.of("approval:approve"),
                ACCESS_TOKEN_TYPE, AuthorizationGrantType.TOKEN_EXCHANGE));

        ArgumentCaptor<JwtEncoderParameters> captor = ArgumentCaptor.forClass(JwtEncoderParameters.class);
        org.mockito.Mockito.verify(jwtEncoder).encode(captor.capture());
        assertThat((Object) captor.getValue().getClaims().getClaim("act"))
                .isEqualTo(Map.of("sub", "iboot-ai", "act", previousAct));
    }

    /**
     * 未显式允许的调用方不能使用派生令牌作为主体。
     */
    @Test
    @DisplayName("默认拒绝派生令牌作为主体")
    void rejectsDerivedSubjectByDefault() {
        Claims subjectClaims = claimsWithAct(Map.of("sub", "iboot-workflow"));
        when(subjectResolver.resolve(SUBJECT_TOKEN)).thenReturn(new TokenExchangeSubject(
                subjectClaims, false, false, Set.of("approval:approve")));

        assertError(request(Set.of("iboot-workflow"), Set.of("approval:approve"), ACCESS_TOKEN_TYPE,
                AuthorizationGrantType.TOKEN_EXCHANGE), "unauthorized_client");
    }

    /**
     * act 调用链超过上限时拒绝。
     */
    @Test
    @DisplayName("act 调用链超过上限时拒绝")
    void rejectsActChainTooDeep() {
        properties.getTokenExchange().getClients().get("iboot-ai").setAllowDerivedSubject(true);
        properties.getTokenExchange().setMaxActDepth(1);
        Map<String, Object> previousAct = Map.of("sub", "iboot-portal",
                "act", Map.of("sub", "iboot-workflow"));
        Claims subjectClaims = claimsWithAct(previousAct);
        when(subjectResolver.resolve(SUBJECT_TOKEN)).thenReturn(new TokenExchangeSubject(
                subjectClaims, false, false, Set.of("approval:approve")));

        assertError(request(Set.of("iboot-workflow"), Set.of("approval:approve"), ACCESS_TOKEN_TYPE,
                AuthorizationGrantType.TOKEN_EXCHANGE), "invalid_grant");
    }

    /**
     * 缺少受众时拒绝。
     */
    @Test
    @DisplayName("缺少目标受众时拒绝")
    void rejectsMissingAudience() {
        assertError(request(Set.of(), Set.of("user:list"), ACCESS_TOKEN_TYPE,
                AuthorizationGrantType.TOKEN_EXCHANGE), "invalid_request");
    }

    /**
     * 请求白名单外受众时拒绝。
     */
    @Test
    @DisplayName("受众不在白名单时拒绝")
    void rejectsAudienceOutsideAllowList() {
        assertError(request(Set.of("iboot-file"), Set.of("user:list"), ACCESS_TOKEN_TYPE,
                AuthorizationGrantType.TOKEN_EXCHANGE), "invalid_target");
    }

    /**
     * 请求主体不具备的权限时整笔拒绝。
     */
    @Test
    @DisplayName("scope 超出主体权限时拒绝")
    void rejectsScopeOutsideSubjectPermissions() {
        assertError(request(Set.of("iboot-system"), Set.of("job:remove"), ACCESS_TOKEN_TYPE,
                AuthorizationGrantType.TOKEN_EXCHANGE), "invalid_scope");
    }

    /**
     * 客户端未登记 token exchange 授权类型时拒绝。
     */
    @Test
    @DisplayName("客户端未授权 token exchange 时拒绝")
    void rejectsClientWithoutExchangeGrant() {
        OAuth2ClientAuthenticationToken client = client(RegisteredClient.withId("iboot-ai")
                .clientId("iboot-ai")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("https://example.test/callback")
                .build());
        OAuth2TokenExchangeAuthenticationToken request = request(client, Set.of("iboot-system"),
                Set.of("user:list"), ACCESS_TOKEN_TYPE);

        assertError(request, "unauthorized_client");
    }

    /**
     * 客户端未通过认证时拒绝。
     */
    @Test
    @DisplayName("客户端未认证时拒绝")
    void rejectsUnauthenticatedClient() {
        OAuth2ClientAuthenticationToken client = new OAuth2ClientAuthenticationToken(
                "iboot-ai", ClientAuthenticationMethod.CLIENT_SECRET_BASIC, null, Map.of());
        OAuth2TokenExchangeAuthenticationToken request = request(client, Set.of("iboot-system"),
                Set.of("user:list"), ACCESS_TOKEN_TYPE);

        assertThatThrownBy(() -> provider.authenticate(request))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        ex -> assertThat(ex.getError().getErrorCode()).isEqualTo("invalid_client"));
    }

    /**
     * PAT 主体的派生令牌不得超过 PAT 剩余有效期。
     */
    @Test
    @DisplayName("PAT 的派生令牌受剩余有效期约束")
    void capsPatLifetime() {
        Instant patExpiration = Instant.now().plusSeconds(60);
        TokenExchangeSubject subject = new TokenExchangeSubject(claims(Date.from(patExpiration)), true,
                false, Set.of("user:list"));
        when(subjectResolver.resolve(SUBJECT_TOKEN)).thenReturn(subject);

        provider.authenticate(request(Set.of("iboot-system"), Set.of("user:list"),
                ACCESS_TOKEN_TYPE, AuthorizationGrantType.TOKEN_EXCHANGE));

        ArgumentCaptor<JwtEncoderParameters> captor = ArgumentCaptor.forClass(JwtEncoderParameters.class);
        org.mockito.Mockito.verify(jwtEncoder).encode(captor.capture());
        assertThat(captor.getValue().getClaims().getExpiresAt()).isBeforeOrEqualTo(patExpiration);
    }

    /**
     * 显式允许时，服务令牌可以作为主体换出下游派生令牌。
     */
    @Test
    @DisplayName("服务令牌可换出下游派生令牌")
    void issuesDerivedTokenForServiceSubject() {
        properties.getTokenExchange().getClients().get("iboot-ai").setAllowServiceSubject(true);
        Claims subjectClaims = serviceClaims(Instant.now().plusSeconds(120));
        when(subjectResolver.resolve(SUBJECT_TOKEN)).thenReturn(new TokenExchangeSubject(
                subjectClaims, false, true, Set.of("job:log")));

        provider.authenticate(request(Set.of("iboot-job"), Set.of("job:log"),
                ACCESS_TOKEN_TYPE, AuthorizationGrantType.TOKEN_EXCHANGE));

        ArgumentCaptor<JwtEncoderParameters> captor = ArgumentCaptor.forClass(JwtEncoderParameters.class);
        org.mockito.Mockito.verify(jwtEncoder).encode(captor.capture());
        JwtClaimsSet claims = captor.getValue().getClaims();
        assertThat(claims.getSubject()).isEqualTo("service:iboot-job");
        assertThat(claims.getClaimAsString(Constants.TOKEN_TYPE)).isEqualTo(Constants.SERVICE_TOKEN_TYPE);
        assertThat(claims.getClaimAsString(Constants.CLIENT_ID)).isEqualTo("iboot-job");
        assertThat((Object) claims.getClaim(Constants.USER_ID)).isEqualTo(Constants.SYSTEM_USER_ID);
        assertThat((Object) claims.getClaim("nickname")).isNull();
        assertThat((Object) claims.getClaim(Constants.DEPT_ID)).isNull();
        assertThat((Object) claims.getClaim(Constants.ROLES)).isNull();
        assertThat(claims.getAudience()).containsExactly("iboot-job");
        assertThat((Object) claims.getClaim("act")).isEqualTo(Map.of("sub", "iboot-ai"));
    }

    /**
     * 未显式允许的调用方不能使用服务令牌作为主体。
     */
    @Test
    @DisplayName("默认拒绝服务令牌作为主体")
    void rejectsServiceSubjectByDefault() {
        Claims subjectClaims = serviceClaims(Instant.now().plusSeconds(120));
        when(subjectResolver.resolve(SUBJECT_TOKEN)).thenReturn(new TokenExchangeSubject(
                subjectClaims, false, true, Set.of("job:log")));

        assertError(request(Set.of("iboot-job"), Set.of("job:log"), ACCESS_TOKEN_TYPE,
                AuthorizationGrantType.TOKEN_EXCHANGE), "unauthorized_client");
    }

    /**
     * 服务主体派生令牌不得超过原服务令牌剩余有效期。
     */
    @Test
    @DisplayName("服务主体的派生令牌受剩余有效期约束")
    void capsServiceLifetime() {
        properties.getTokenExchange().getClients().get("iboot-ai").setAllowServiceSubject(true);
        Instant serviceExpiration = Instant.now().plusSeconds(60);
        Claims subjectClaims = serviceClaims(serviceExpiration);
        when(subjectResolver.resolve(SUBJECT_TOKEN)).thenReturn(new TokenExchangeSubject(
                subjectClaims, false, true, Set.of("job:log")));

        provider.authenticate(request(Set.of("iboot-job"), Set.of("job:log"),
                ACCESS_TOKEN_TYPE, AuthorizationGrantType.TOKEN_EXCHANGE));

        ArgumentCaptor<JwtEncoderParameters> captor = ArgumentCaptor.forClass(JwtEncoderParameters.class);
        org.mockito.Mockito.verify(jwtEncoder).encode(captor.capture());
        assertThat(captor.getValue().getClaims().getExpiresAt()).isBeforeOrEqualTo(serviceExpiration);
    }

    /**
     * 服务主体不能请求其 scope 之外的权限。
     */
    @Test
    @DisplayName("服务主体越界 scope 被拒绝")
    void rejectsServiceScopeOutsidePermissions() {
        properties.getTokenExchange().getClients().get("iboot-ai").setAllowServiceSubject(true);
        Claims subjectClaims = serviceClaims(Instant.now().plusSeconds(120));
        when(subjectResolver.resolve(SUBJECT_TOKEN)).thenReturn(new TokenExchangeSubject(
                subjectClaims, false, true, Set.of("job:log")));

        assertError(request(Set.of("iboot-job"), Set.of("approval:approve"), ACCESS_TOKEN_TYPE,
                AuthorizationGrantType.TOKEN_EXCHANGE), "invalid_scope");
    }

    /**
     * 交换审计可追溯且不记录令牌原文。
     *
     * @param output 捕获的日志
     */
    @Test
    @DisplayName("交换审计不记录令牌原文")
    void auditLogDoesNotContainTokenValues(CapturedOutput output) {
        provider.authenticate(request(Set.of("iboot-system"), Set.of("user:list"),
                ACCESS_TOKEN_TYPE, AuthorizationGrantType.TOKEN_EXCHANGE));

        assertThat(output.getAll()).contains("令牌交换成功", "caller=iboot-ai", "userId=7");
        assertThat(output.getAll()).doesNotContain(SUBJECT_TOKEN, "derived-token");
    }

    /**
     * 断言交换以指定错误码失败。
     *
     * @param request 交换请求
     * @param errorCode 期望错误码
     */
    private void assertError(OAuth2TokenExchangeAuthenticationToken request, String errorCode) {
        assertThatThrownBy(() -> provider.authenticate(request))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        ex -> assertThat(ex.getError().getErrorCode()).isEqualTo(errorCode));
        assertThat(meterRegistry.get("iboot.token.exchange")
                .tag("caller", "iboot-ai").tag("result", errorCode).counter().count())
                .isEqualTo(1.0);
    }

    /**
     * 构造交换请求。
     *
     * @param audiences 目标受众
     * @param scopes 请求 scope
     * @param subjectTokenType 主体令牌类型
     * @param grantType 客户端授权类型
     * @return 交换请求
     */
    private OAuth2TokenExchangeAuthenticationToken request(Set<String> audiences, Set<String> scopes,
                                                           String subjectTokenType,
                                                           AuthorizationGrantType grantType) {
        RegisteredClient registeredClient = RegisteredClient.withId("iboot-ai")
                .clientId("iboot-ai")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(grantType)
                .build();
        return request(client(registeredClient), audiences, scopes, subjectTokenType);
    }

    /**
     * 使用指定客户端构造交换请求。
     *
     * @param client 客户端认证对象
     * @param audiences 目标受众
     * @param scopes 请求 scope
     * @param subjectTokenType 主体令牌类型
     * @return 交换请求
     */
    private OAuth2TokenExchangeAuthenticationToken request(OAuth2ClientAuthenticationToken client,
                                                           Set<String> audiences, Set<String> scopes,
                                                           String subjectTokenType) {
        return new OAuth2TokenExchangeAuthenticationToken(
                ACCESS_TOKEN_TYPE, SUBJECT_TOKEN, subjectTokenType,
                client, null, null, Set.of(), audiences, scopes, Map.of());
    }

    /**
     * 构造已认证的客户端。
     *
     * @param registeredClient 客户端登记信息
     * @return 已认证的客户端
     */
    private OAuth2ClientAuthenticationToken client(RegisteredClient registeredClient) {
        OAuth2ClientAuthenticationToken client = new OAuth2ClientAuthenticationToken(
                registeredClient, ClientAuthenticationMethod.CLIENT_SECRET_BASIC, null);
        client.setAuthenticated(true);
        return client;
    }

    /**
     * 构造授权服务器配置。
     *
     * @return 配置对象
     */
    private AuthServerProperties properties() {
        AuthServerProperties properties = new AuthServerProperties();
        AuthServerProperties.ExchangeClient client = new AuthServerProperties.ExchangeClient();
        client.setSecret("secret");
        client.setAudiences(List.of("iboot-system", "iboot-workflow", "iboot-job"));
        properties.getTokenExchange().getClients().put("iboot-ai", client);
        return properties;
    }

    /**
     * 构造服务令牌主体声明。
     *
     * @param expiration 服务令牌过期时间
     * @return 声明对象
     */
    private Claims serviceClaims(Instant expiration) {
        Claims claims = claims(Date.from(expiration));
        when(claims.get(Constants.TOKEN_TYPE, String.class)).thenReturn(Constants.SERVICE_TOKEN_TYPE);
        when(claims.get(Constants.TOKEN_TYPE)).thenReturn(Constants.SERVICE_TOKEN_TYPE);
        when(claims.get(Constants.CLIENT_ID)).thenReturn("iboot-job");
        when(claims.get(Constants.CLIENT_ID, String.class)).thenReturn("iboot-job");
        when(claims.getSubject()).thenReturn("service:iboot-job");
        when(claims.get(Constants.USER_ID)).thenReturn(Constants.SYSTEM_USER_ID);
        when(claims.get("username")).thenReturn("iboot-job");
        return claims;
    }

    /**
     * 构造带 act 声明的派生令牌主体。
     *
     * @param act 既有 act 声明
     * @return 声明对象
     */
    private Claims claimsWithAct(Map<String, Object> act) {
        Claims claims = claims(null);
        when(claims.get(Constants.ACT)).thenReturn(act);
        return claims;
    }

    /**
     * 构造主体声明。
     *
     * @param expiration PAT 过期时间；门户令牌为 {@code null}
     * @return 声明对象
     */
    private Claims claims(Date expiration) {
        Claims claims = mock(Claims.class);
        when(claims.getId()).thenReturn("session-jti");
        when(claims.getSubject()).thenReturn("7");
        when(claims.get(Constants.USER_ID)).thenReturn(7L);
        when(claims.get("username")).thenReturn("alice");
        when(claims.getExpiration()).thenReturn(expiration);
        return claims;
    }
}
