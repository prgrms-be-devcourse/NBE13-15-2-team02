package com.team02.catservice.auth.oauth;

import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;

// 카카오 인증 단계 실패(취소·state 불일치·토큰 교환 실패) 시 401 응답 (교안 08 KakaoOAuthFailureHandler)
@Component
public class KakaoOAuthFailureHandler implements AuthenticationFailureHandler {

    // 실패 응답을 GlobalExceptionHandler로 넘겨 팀 공통 에러 형식으로 내보내는 창구
    private final HandlerExceptionResolver resolver;

    public KakaoOAuthFailureHandler(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) {
        // 실패한 로그인 왕복의 임시 세션 정리 → 다음 로그인은 시작 주소부터 새로
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        // 카카오가 준 오류 원문은 응답에 내보내지 않고 고정된 메시지만 (401 OAUTH_LOGIN_FAILED)
        resolver.resolveException(request, response, null, new BusinessException(ErrorCode.OAUTH_LOGIN_FAILED));
    }
}