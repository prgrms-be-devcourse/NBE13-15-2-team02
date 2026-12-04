package com.team02.catservice.auth.oauth;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

// 카카오 로그인 시작·콜백 주소만 담당하는 별도 보안 설정 (교안 08 KakaoSecurityConfig)
// 나머지 API는 기존 SecurityConfig(STATELESS·JWT)가 그대로 담당
@Configuration
@RequiredArgsConstructor
public class KakaoSecurityConfig {

    private final KakaoOAuthSuccessHandler successHandler;   // 성공 → 우리 토큰 발급 (4-3)
    private final KakaoOAuthFailureHandler failureHandler;   // 실패 → 401 (4-4)

    @Bean
    // 숫자가 작은 설정부터 검사 → 카카오 주소면 기존 SecurityConfig보다 먼저 이 설정이 잡음
    @Order(1)
    public SecurityFilterChain kakaoFilterChain(HttpSecurity http) throws Exception {
        // 로그인 시작(/oauth2/...)과 카카오 콜백(/login/oauth2/...) 주소일 때만 이 설정 사용
        http.securityMatcher("/oauth2/**", "/login/oauth2/**")
                // 로그인 전에 들어오는 주소라 모두 허용 (그래도 카카오가 준 code·state 검사는 실행됨)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                // 시작~콜백 사이에 state를 기억할 임시 세션 허용 (기존 API 설정의 STATELESS는 그대로)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                // 이 설정은 기본 CSRF 정책 유지
                .csrf(Customizer.withDefaults())
                // application.yaml의 카카오 설정으로 로그인 흐름 구성 + 성공·실패 처리기 연결
                .oauth2Login(oauth -> oauth.successHandler(successHandler).failureHandler(failureHandler));
        return http.build();
    }
}