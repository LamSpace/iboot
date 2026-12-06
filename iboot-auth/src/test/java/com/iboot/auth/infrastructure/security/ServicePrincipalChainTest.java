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
import com.iboot.kernel.security.JwkSetProvider;
import com.iboot.kernel.security.JwtAuthenticationFilter;
import com.iboot.kernel.security.JwtSecurityConfig;
import com.iboot.kernel.security.JwtTokenVerifier;
import com.iboot.kernel.security.SecurityUtils;
import com.iboot.kernel.security.SecurityWhitelistProperties;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AccessTokenAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenExchangeAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 服务主体从交换到内部资源端的链路测试。
 *
 * <p>覆盖服务令牌作为交换主体、派生令牌保留服务身份、资源端识别服务主体并校验受众；
 * 用于验证 auth 与 kernel 两个模块的契约没有在集成处断裂。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class ServicePrincipalChainTest {

    private static final String ISSUER = "https://iboot-auth";

    private static final String LEGACY_SECRET =
            "iboot-admin-secret-key-for-jwt-token-generation-minimum-256-bits";

    private RSAKey rsaKey;

    private JwtEncoder encoder;

    private JwkSetProvider jwkSetProvider;

    @BeforeEach
    void setUp() throws Exception {
        rsaKey = new RSAKeyGenerator(2048).keyID("chain-key").generate();
        encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(rsaKey)));
        jwkSetProvider = mock(JwkSetProvider.class);
        when(jwkSetProvider.resolve("chain-key")).thenReturn(rsaKey.toRSAPublicKey());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void serviceTokenChainsToInternalPath() throws Exception {
        AuthServerProperties properties = new AuthServerProperties();
        AuthServerProperties.ExchangeClient ai = new AuthServerProperties.ExchangeClient();
        ai.setSecret("ai-secret");
        ai.setAudiences(List.of("iboot-job"));
        ai.setAllowServiceSubject(true);
        properties.getTokenExchange().getClients().put("iboot-ai", ai);

        TokenExchangeSubjectResolver resolver = new TokenExchangeSubjectResolver(
                new JwtTokenVerifier(LEGACY_SECRET, jwkSetProvider, true),
                mock(RedisTemplate.class));
        TokenExchangeAuthenticationProvider provider = new TokenExchangeAuthenticationProvider(
                resolver, encoder, properties, new SimpleMeterRegistry());

        OAuth2AccessTokenAuthenticationToken result = (OAuth2AccessTokenAuthenticationToken)
                provider.authenticate(exchangeRequest(serviceToken()));
        String derived = result.getAccessToken().getTokenValue();

        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(
                new JwtTokenVerifier(LEGACY_SECRET, jwkSetProvider, true, "iboot-job"),
                mock(RedisTemplate.class), new JwtSecurityConfig(), new SecurityWhitelistProperties());
        MockHttpServletRequest request = new MockHttpServletRequest("GET",
                "/internal/agent-tools/job/1/logs");
        request.addHeader("Authorization", "Bearer " + derived);

        filter.doFilter(request, new MockHttpServletResponse(), mock(FilterChain.class));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityUtils.isServicePrincipal()).isTrue();
        assertThat(SecurityUtils.getCurrentClientId()).isEqualTo("iboot-job");
        assertThat(SecurityUtils.getCurrentUserId()).isEqualTo(Constants.SYSTEM_USER_ID);
        assertThat(SecurityUtils.getCurrentPermissions()).containsExactly("job:log");
    }

    private String serviceToken() {
        Instant now = Instant.now();
        return encoder.encode(JwtEncoderParameters.from(JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject("service:iboot-job")
                .id("service-jti")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(120))
                .audience(List.of("iboot-ai"))
                .claim(Constants.TOKEN_TYPE, Constants.SERVICE_TOKEN_TYPE)
                .claim(Constants.CLIENT_ID, "iboot-job")
                .claim(Constants.USER_ID, Constants.SYSTEM_USER_ID)
                .claim("username", "iboot-job")
                .claim(Constants.PERMISSIONS, List.of("ai:agent:use", "job:log"))
                .build())).getTokenValue();
    }

    private OAuth2TokenExchangeAuthenticationToken exchangeRequest(String subjectToken) {
        RegisteredClient registeredClient = RegisteredClient.withId("iboot-ai")
                .clientId("iboot-ai")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.TOKEN_EXCHANGE)
                .build();
        OAuth2ClientAuthenticationToken client = new OAuth2ClientAuthenticationToken(
                registeredClient, ClientAuthenticationMethod.CLIENT_SECRET_BASIC, null);
        client.setAuthenticated(true);
        return new OAuth2TokenExchangeAuthenticationToken(
                "urn:ietf:params:oauth:token-type:access_token",
                subjectToken,
                "urn:ietf:params:oauth:token-type:access_token",
                client, null, null, Set.of(), Set.of("iboot-job"), Set.of("job:log"), Map.of());
    }
}
