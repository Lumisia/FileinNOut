package com.example.WaffleBear.config;

import com.example.WaffleBear.config.Filter.JwtFilter;
import com.example.WaffleBear.config.Filter.LoginFilter;

import com.example.WaffleBear.config.oauth2.OAuth2AuthenticationSuccessHandler;
import com.example.WaffleBear.config.oauth2.OAuth2AuthorizationRequestRepository;
import com.example.WaffleBear.user.service.OAuth2UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.ArrayList;
import java.util.List;

@Configuration
@RequiredArgsConstructor
@EnableWebSecurity // Security 설정을 활성화
public class SecurityConfig {
    @Value("${app.frontend-url}")
    private String frontendUrl;

    // 프론트 외 추가 허용 origin(콤마 구분). 별도 서브도메인 Swagger UI 등.
    @Value("${app.extra-cors-origins:}")
    private String extraCorsOrigins;

    private final AuthenticationConfiguration configuration;
    private final LoginFilter loginFilter;
    private final JwtFilter jwtFilter;
    private final OAuth2UserService oAuth2UserService;
    private final OAuth2AuthenticationSuccessHandler oAuth2AuthenticationSuccessHandler;
    private final OAuth2AuthorizationRequestRepository oAuth2AuthorizationRequestRepository;

    @Bean
    public SecurityFilterChain config(HttpSecurity http) throws Exception {
        http.cors(cors -> cors.configurationSource(corsConfigurationSource()));

        http.csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable);
        http.sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        http.oauth2Login(config -> {
            config.authorizationEndpoint(
                    endpoint -> endpoint.authorizationRequestRepository(oAuth2AuthorizationRequestRepository));
            config.userInfoEndpoint(
                    endpoint -> endpoint.userService(oAuth2UserService)
            );
            config.failureHandler((request, response, exception) -> {
                boolean conflict = exception instanceof OAuth2AuthenticationException oauth
                        && OAuth2UserService.ACCOUNT_CONFLICT.equals(oauth.getError().getErrorCode());
                String code = conflict ? OAuth2UserService.ACCOUNT_CONFLICT : "oauth2";
                response.sendRedirect(frontendUrl + "/login?error=" + code);
            });
            config.successHandler(oAuth2AuthenticationSuccessHandler);
        });

        // SecurityConfig.java 내 인가 설정 수정
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                // Actuator health/prometheus는 클러스터 내부 Prometheus 스크랩 대상이라 인증 없이 허용
                // (노출 엔드포인트는 application.yml management.endpoints.web.exposure에서 health,prometheus로 제한)
                .requestMatchers("/actuator/**").permitAll()
                .requestMatchers("/administrator/**").hasAuthority("ROLE_ADMIN")
                .requestMatchers("/workspace/*/versions", "/workspace/*/versions/**").authenticated()
                .requestMatchers("/user/**", "/workspace/**", "/login", "/error", "/file/**", "/auth/reissue", "/auth/logout", "/ws-stomp/**", "/notification/subscribe", "/sse/**", "/test/**").permitAll()
                .anyRequest().authenticated()
        );

        http.addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        http.addFilterBefore(loginFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
    //호

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowCredentials(true);

        List<String> originPatterns = new ArrayList<>(List.of(
                frontendUrl,
                "http://localhost:*",
                "http://127.0.0.1:*",
                "http://192.168.*:*",
                "http://10.*:*",
                "http://172.*:*"
        ));
        // app.extra-cors-origins(콤마 구분)에 지정된 origin 추가 (예: Swagger UI 서브도메인)
        if (extraCorsOrigins != null && !extraCorsOrigins.isBlank()) {
            for (String origin : extraCorsOrigins.split(",")) {
                String trimmed = origin.trim();
                if (!trimmed.isEmpty()) {
                    originPatterns.add(trimmed);
                }
            }
        }
        configuration.setAllowedOriginPatterns(originPatterns);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));

        // 핵심: 클라이언트(Axios)가 읽을 수 있도록 Authorization 헤더를 명시적으로 노출
        configuration.setExposedHeaders(List.of("Set-Cookie", "Authorization"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
