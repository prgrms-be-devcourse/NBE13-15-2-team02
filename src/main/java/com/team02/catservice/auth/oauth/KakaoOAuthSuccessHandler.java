package com.team02.catservice.auth.oauth;

import com.team02.catservice.auth.dto.TokenResponse;
import com.team02.catservice.auth.service.AuthService;
import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

// 카카오 로그인 성공 시: 카카오 id·닉네임으로 회원 연결 → 우리 토큰 2개를 JSON으로 응답 (교안 08 KakaoOAuthSuccessHandler)
@Component
public class KakaoOAuthSuccessHandler implements AuthenticationSuccessHandler {

    private final AuthService authService;
    // 실패 응답을 GlobalExceptionHandler로 넘겨 팀 공통 에러 형식으로 내보내는 창구 (JwtAuthenticationEntryPoint와 같은 방식)
    private final HandlerExceptionResolver resolver;

    public KakaoOAuthSuccessHandler(AuthService authService,
                                    @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.authService = authService;
        this.resolver = resolver;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        // oauth2Login에만 연결한 처리기라 OAuth2 인증 결과로 해석
        OAuth2AuthenticationToken oauth = (OAuth2AuthenticationToken) authentication;
        // user-name-attribute: id → 카카오 회원번호 (우리 회원 번호가 아님)
        String kakaoId = oauth.getName();

        // 로그인 시작~콜백에 쓴 임시 세션 정리 (토큰 자체를 취소하는 건 아님)
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }

        // 카카오 회원번호가 없으면 회원 연결·토큰 발급을 하지 않음 (교안: 400)
        if (kakaoId == null || kakaoId.isBlank()) {
            resolver.resolveException(request, response, null, new BusinessException(ErrorCode.INVALID_INPUT));
            return;
        }

        TokenResponse tokens;
        try {
            tokens = authService.kakaoLogin(kakaoId, nickname(oauth));
        } catch (BusinessException e) {
            // 탈퇴한 회원처럼 우리 규칙으로 막힌 경우 (401)
            resolver.resolveException(request, response, null, e);
            return;
        } catch (RuntimeException e) {
            // 회원·연결 저장 실패 (500). 자세한 오류 내용은 응답에 내보내지 않음 (교안: OAUTH_LINK_FAILED)
            resolver.resolveException(request, response, null, new BusinessException(ErrorCode.OAUTH_LINK_FAILED));
            return;
        }

        // 토큰 발급 응답은 캐시에 남기지 않음
        response.setHeader("Cache-Control", "no-store");
        response.setStatus(HttpServletResponse.SC_OK);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json");
        // 일반 로그인(POST /auth/login)과 같은 모양: {status, message, data: {accessToken, refreshToken}}
        response.getWriter().write(
                "{\"status\":200,\"message\":\"카카오 로그인되었습니다.\",\"data\":{"
                        + "\"accessToken\":\"" + tokens.accessToken() + "\","
                        + "\"refreshToken\":\"" + tokens.refreshToken() + "\"}}");
    }

    // 카카오 응답의 kakao_account → profile → nickname 순서로 닉네임을 꺼냄 (없으면 null → 기본 이름은 MemberService가 정함)
    private static String nickname(OAuth2AuthenticationToken oauth) {
        Object account = oauth.getPrincipal().getAttributes().get("kakao_account");
        if (!(account instanceof Map<?, ?> accountMap)) {
            return null;
        }
        Object profile = accountMap.get("profile");
        if (!(profile instanceof Map<?, ?> profileMap)) {
            return null;
        }
        Object name = profileMap.get("nickname");
        return (name == null) ? null : name.toString();
    }
}