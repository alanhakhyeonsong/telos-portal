package io.telos.portal.web

import io.telos.portal.common.kubernetes.TokenReviewer
import io.telos.portal.provisioner.ProvisionerAdminApiEnabled
import io.telos.portal.provisioner.adapter.common.config.ProvisionerToolsProperties.CallerAuth
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.core.env.Environment
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher

/**
 * 보안 필터 체인 (design.md §3.11.5, ADR 0018).
 * - BFF: Keycloak OIDC 로그인(code + PKCE), 세션 쿠키만 브라우저로 간다. /api 는 미인증이면 401(리다이렉트 없음).
 *   CSRF 는 쿠키와 헤더(SPA 방식). 포털 API 와 로그인 경로 밖은 모두 거부한다(FE 는 별도 이미지 portal-web).
 * - 프로비저너 관리 API(/internal/provisioner): 관리 API 가 열린 실행(admin-api-enabled)에서만 있다. BFF 와 함께 프로비저너를 켠 실행과
 *   portal-api 배포에는 없다 (5-5 D2, P5g). 운영자 대조는 /api/platform (platform:Reconcile).
 *   - 로컬 make provision: 127.0.0.1 전용, 인증 없음.
 *   - 클러스터 안 프로비저너(caller-auth.enabled, 계획 provisioner-in-cluster PI-D4): portal-api SA 토큰을 TokenReview 로 확인한 호출만 받는다.
 *     세션·CSRF 가 없다. 그 밖은 401 UNAUTHENTICATED.
 * - 도구 이벤트 수신(/hooks 아래, 5-5 P4): 출처별 토큰(HookTokenFilter). 브라우저가 쓰지 않아 세션·CSRF 가 없다. 출처마다 자기 경로만 연다.
 * - BFF 설정이 없으면(프로비저너만 실행) 프로브(/healthz·/readyz) 말고는 모두 거부한다.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {
    @Bean
    @Order(1)
    @ProvisionerAdminApiEnabled
    fun provisionerAdminChain(
        http: HttpSecurity,
        problems: ApiSecurityProblems,
        writer: ProblemWriter,
        reviewers: ObjectProvider<TokenReviewer>,
        environment: Environment,
    ): SecurityFilterChain {
        http.securityMatcher("/internal/provisioner/**").csrf { it.disable() }
        val callerAuth =
            Binder.get(environment).bind("telos.provisioner.caller-auth", CallerAuth::class.java).orElseGet { CallerAuth() }
        if (!callerAuth.enabled) return http.authorizeHttpRequests { it.anyRequest().permitAll() }.build()
        val reviewer = checkNotNull(reviewers.ifAvailable) { "caller-auth 가 켜졌는데 TokenReview 클라이언트가 없다" }
        val allowed =
            callerAuth.allowedSubjects
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        check(allowed.isNotEmpty()) { "telos.provisioner.caller-auth.allowed-subjects 가 비었다" }
        return http
            .addFilterBefore(
                ProvisionerCallerFilter(reviewer, callerAuth.audience, allowed, writer),
                AnonymousAuthenticationFilter::class.java,
            ).authorizeHttpRequests { it.anyRequest().hasAuthority(ProvisionerCallerFilter.AUTHORITY) }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .requestCache { it.disable() }
            .exceptionHandling {
                it.authenticationEntryPoint(problems)
                it.accessDeniedHandler(problems)
            }.build()
    }

    @Bean
    @Order(0)
    @ConditionalOnExpression("\${telos.portal.delivery.enabled:false} or \${telos.portal.observe.enabled:false}")
    fun hooksChain(
        http: HttpSecurity,
        problems: ApiSecurityProblems,
        @Value("\${telos.portal.hooks.ci-engine-token:}") ciEngineToken: String,
        @Value("\${telos.portal.hooks.gitops-cd-token:}") gitopsCdToken: String,
        @Value("\${telos.portal.hooks.alerting-token:}") alertingToken: String,
    ): SecurityFilterChain {
        val tokens =
            HookTokenFilter(
                mapOf(
                    HookTokenFilter.CI_ENGINE to ciEngineToken,
                    HookTokenFilter.GITOPS_CD to gitopsCdToken,
                    HookTokenFilter.ALERTING to alertingToken,
                ),
            )
        return http
            .securityMatcher("/hooks/**")
            .addFilterBefore(tokens, AnonymousAuthenticationFilter::class.java)
            .authorizeHttpRequests {
                it.requestMatchers("/hooks/delivery/ci-engine").hasAuthority(HookTokenFilter.authority(HookTokenFilter.CI_ENGINE))
                it.requestMatchers("/hooks/delivery/gitops-cd").hasAuthority(HookTokenFilter.authority(HookTokenFilter.GITOPS_CD))
                it.requestMatchers("/hooks/observe/alertmanager").hasAuthority(HookTokenFilter.authority(HookTokenFilter.ALERTING))
                it.anyRequest().denyAll()
            }.sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .csrf { it.disable() }
            .requestCache { it.disable() }
            .exceptionHandling {
                it.authenticationEntryPoint(problems)
                it.accessDeniedHandler(problems)
            }.build()
    }

    @Bean
    @Order(2)
    @ConditionalOnProperty(prefix = "spring.security.oauth2.client.registration.keycloak", name = ["client-id"])
    fun bffChain(
        http: HttpSecurity,
        clients: ClientRegistrationRepository,
        problems: ApiSecurityProblems,
        @Value("\${telos.portal.post-login-path:/}") postLoginPath: String,
    ): SecurityFilterChain {
        // confidential client 라도 PKCE 를 붙인다. Keycloak client 가 S256 을 요구한다 (P1)
        val authorizationRequests =
            DefaultOAuth2AuthorizationRequestResolver(clients, "/oauth2/authorization").apply {
                setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce())
            }
        val oidcLogout = SpaLogoutSuccessHandler(clients).apply { setPostLogoutRedirectUri("{baseUrl}/") }
        return http
            .authorizeHttpRequests {
                it.requestMatchers("/login/**", "/oauth2/**", "/error").permitAll()
                // 프로브 (kubelet, 인증 없음). 상태 문자열만 준다(show-details never)
                it.requestMatchers("/healthz", "/readyz").permitAll()
                it.requestMatchers("/api/**").authenticated()
                // API 문서·Swagger UI: 로그인한 사용자만. springdoc 이 꺼져 있으면(기본) 처리기가 없어 404 다
                it.requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**").authenticated()
                it.anyRequest().denyAll()
            }.oauth2Login {
                it.authorizationEndpoint { e -> e.authorizationRequestResolver(authorizationRequests) }
                it.defaultSuccessUrl(postLoginPath, true)
            }.exceptionHandling {
                // /api 는 로그인 페이지로 보내지 않고 401 problem+json, 거부(403)는 경로와 관계없이 problem+json (CLAUDE.md §5-1)
                it.defaultAuthenticationEntryPointFor(problems, PathPatternRequestMatcher.pathPattern("/api/**"))
                it.accessDeniedHandler(problems)
            }.csrf { it.spa() }
            .logout {
                it.logoutUrl("/logout")
                it.logoutSuccessHandler(oidcLogout)
            }.build()
    }

    @Bean
    @Order(3)
    @ConditionalOnExpression("'\${spring.security.oauth2.client.registration.keycloak.client-id:}' == ''")
    fun denyAllChain(
        http: HttpSecurity,
        problems: ApiSecurityProblems,
    ): SecurityFilterChain =
        http
            .authorizeHttpRequests {
                // 프로브 (kubelet, 인증 없음, 클러스터 안 프로비저너). 상태 문자열만 준다(show-details never)
                it.requestMatchers("/healthz", "/readyz").permitAll()
                it.anyRequest().denyAll()
            }.exceptionHandling {
                it.authenticationEntryPoint(problems)
                it.accessDeniedHandler(problems)
            }.build()
}
