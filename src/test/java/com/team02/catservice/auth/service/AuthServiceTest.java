package com.team02.catservice.auth.service;

import com.team02.catservice.auth.dto.TokenResponse;
import com.team02.catservice.auth.entity.RefreshToken;
import com.team02.catservice.auth.repository.RefreshTokenRepository;
import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import com.team02.catservice.global.security.JwtTokenProvider;
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.member.service.MemberService;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("인증 서비스")
class AuthServiceTest {

    // 테스트 전용 비밀 키 (32바이트 이상). 실제 JWT_SECRET과는 상관없음
    private static final String SECRET = "test-secret-key-for-jwt-token-provider-0123456789";

    private final MemberService memberService = mock(MemberService.class);
    // 토큰 발급기는 진짜 사용 (발급된 토큰을 다시 풀어서 회원 번호까지 확인)
    private final JwtTokenProvider jwtTokenProvider = new JwtTokenProvider(SECRET, 1800, 1209600);
    private final RefreshTokenRepository refreshTokenRepository = mock(RefreshTokenRepository.class);
    private final OAuthAccountService oauthAccountService = mock(OAuthAccountService.class);
    // 스프링 없이 직접 조립
    private final AuthService authService =
            new AuthService(memberService, jwtTokenProvider, refreshTokenRepository, oauthAccountService);

    // 회원 번호가 붙은 카카오 회원 (DB 저장 없이 번호만 직접 넣음)
    private Member kakaoMember(Long id) {
        Member member = Member.createKakaoMember("o1", "encoded", "나비");
        ReflectionTestUtils.setField(member, "id", id);
        return member;
    }

    @Nested
    @DisplayName("카카오 로그인")
    class KakaoLogin {

        @Test
        @DisplayName("성공하면 그 회원 번호로 토큰 2개를 주고, Refresh Token을 새로 저장한다")
        void issuesTokens() {
            when(oauthAccountService.link("kakao", "12345", "나비")).thenReturn(kakaoMember(7L));
            when(refreshTokenRepository.findByMemberId(7L)).thenReturn(Optional.empty());   // 저장된 Refresh Token 없음

            TokenResponse tokens = authService.kakaoLogin("12345", "나비");

            assertThat(jwtTokenProvider.getMemberIdFromAccessToken(tokens.accessToken())).isEqualTo(7L);
            assertThat(jwtTokenProvider.getMemberIdFromRefreshToken(tokens.refreshToken())).isEqualTo(7L);
            verify(refreshTokenRepository).save(any(RefreshToken.class));   // Refresh Token을 저장했는지
        }

        @Test
        @DisplayName("탈퇴한 회원이면 401 OAUTH_LOGIN_FAILED, 토큰을 저장하지 않는다")
        void withdrawnMember() {
            Member member = kakaoMember(7L);
            member.withdraw();
            when(oauthAccountService.link("kakao", "12345", "나비")).thenReturn(member);

            assertErrorCode(() -> authService.kakaoLogin("12345", "나비"), ErrorCode.OAUTH_LOGIN_FAILED);
            verify(refreshTokenRepository, never()).save(any());
        }
    }

    private void assertErrorCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(expected);
    }
}