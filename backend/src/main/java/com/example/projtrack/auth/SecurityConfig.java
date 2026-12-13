package com.example.projtrack.auth;

import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.integration.IntegrationAuthFilter;
import com.example.projtrack.integration.IntegrationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.http.SessionCreationPolicy;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(IntegrationProperties.class)
public class SecurityConfig {

    /**
     * 연동 API (/api/integration/**, slice-integration.md §A). 모든 프로필에서 같은 체인을 먼저 탄다.
     * 서비스 토큰 + 요청 사용자 헤더로만 인증하고, local의 X-Dev-User는 이 경로에서 쓰지 않는다.
     */
    @Bean
    @Order(1)
    SecurityFilterChain integrationSecurity(HttpSecurity http, IntegrationProperties props,
                                            AppUserRepository userRepo) throws Exception {
        http
            .securityMatcher("/api/integration/**")
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .addFilterBefore(new IntegrationAuthFilter(props, userRepo), UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> auth.anyRequest().authenticated());
        return http.build();
    }

    /**
     * local 프로필: 모든 요청을 개발 사용자로 자동 인증.
     * 기본 사용자는 {@code local.dev-user}(시드의 PM), {@code X-Dev-User} 헤더로 전환 가능.
     * 사업 권한은 ProjectAccessChecker가 시드 데이터 기준으로 실제 검사한다.
     */
    @Bean
    @Profile("local")
    SecurityFilterChain localSecurity(HttpSecurity http,
                                      @Value("${local.dev-user:kminj}") String devUser) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .addFilterBefore(new LocalDevUserFilter(devUser), UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    /**
     * local 외 프로필: springdoc·actuator health는 공개, 나머지는 인증 필요.
     * X-Dev-User 헤더를 읽는 필터가 없으므로 헤더는 무시된다.
     *
     * <p>OnlyOffice 문서 서버 요청은 사용자 세션이 없으므로 Spring Security 인증을 열고 애플리케이션에서 JWT 서명을 검사한다.</p>
     * <ul>
     *   <li>저장 콜백: 문서 서버만 호출하므로 항상 열어 둔다</li>
     *   <li>파일 스트리밍: <b>Bearer 토큰이 있는 요청(문서 서버)만</b> 연다. 브라우저 요청은 그대로 인증을 요구해
     *       로그인 세션이 없으면 401을 받는다 (PDF 미리보기 iframe도 세션 쿠키로 인증)</li>
     * </ul>
     * 로그인은 {@code /api/auth/login}(AD, docs/plans/pilot-auth-deploy.md). 세션 쿠키 + CSRF.
     */
    @Bean
    @Profile("!local")
    SecurityFilterChain defaultSecurity(HttpSecurity http) throws Exception {
        http
            // 세션 쿠키로 인증하므로 CSRF를 켠다 (결정 PD-5). SPA 방식: XSRF-TOKEN 쿠키 → 요청 헤더 X-XSRF-TOKEN
            // 문서 서버 콜백은 서명(JWT)으로 검사하므로 제외
            .csrf(c -> c.spa().ignoringRequestMatchers("/api/v1/onlyoffice/callback"))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(
                    "/v3/api-docs/**",
                    "/swagger-ui/**",
                    "/swagger-ui.html",
                    "/actuator/health",
                    "/api/v1/onlyoffice/callback",
                    "/api/auth/login",
                    "/api/auth/config",
                    "/api/auth/logout"
                ).permitAll()
                .requestMatchers(SecurityConfig::isDocumentServerStream).permitAll()
                // 오류 응답(/error 전달)은 인증을 다시 묻지 않는다. 없으면 403(CSRF 등)이 401로 바뀐다
                .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                .anyRequest().authenticated()
            )
            // 로그인 화면은 프론트가 띄운다. 인증이 없으면 401만 (브라우저 기본 로그인 창 없음)
            .exceptionHandling(e -> e.authenticationEntryPoint(
                new org.springframework.security.web.authentication.HttpStatusEntryPoint(org.springframework.http.HttpStatus.UNAUTHORIZED)));
        return http.build();
    }

    /** /api/files/stream + Authorization: Bearer → 문서 서버 요청 (서명 검증은 OnlyOfficeService) */
    static boolean isDocumentServerStream(HttpServletRequest request) {
        String auth = request.getHeader("Authorization");
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return "/api/files/stream".equals(path) && auth != null && auth.startsWith("Bearer ");
    }
}
