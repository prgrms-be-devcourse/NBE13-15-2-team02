package com.team02.catservice.global.security;

import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("JWT 생성·검증")
class JwtTokenProviderTest {

    // 테스트 전용 비밀 키 (32바이트 이상). 실제 JWT_SECRET과는 상관없음
    private static final String SECRET = "test-secret-key-for-jwt-token-provider-0123456789";
    private static final String OTHER_SECRET = "other-secret-key-for-forged-token-test-9876543210";

    // 스프링 없이 직접 만들어서 테스트 (Access 30분, Refresh 14일)
    private final JwtTokenProvider provider = new JwtTokenProvider(SECRET, 1800, 1209600);

    @Nested
    @DisplayName("정상 토큰")
    class Valid {

        @Test
        @DisplayName("Access Token을 검사하면 만들 때 넣은 회원 번호가 나온다")
        void accessTokenReturnsMemberId() {
            String token = provider.createAccessToken(7L);

            Long memberId = provider.getMemberIdFromAccessToken(token);

            assertThat(memberId).isEqualTo(7L);
        }

        @Test
        @DisplayName("같은 회원이라도 토큰은 매번 다르게 만들어진다 (jti)")
        void tokensAreUnique() {
            String first = provider.createAccessToken(1L);
            String second = provider.createAccessToken(1L);

            assertThat(first).isNotEqualTo(second);
        }
    }

    @Nested
    @DisplayName("거절되는 토큰")
    class Invalid {

        @Test
        @DisplayName("Refresh Token으로는 API를 부를 수 없다 → INVALID_TOKEN")
        void refreshTokenIsRejected() {
            String refreshToken = provider.createRefreshToken(1L);

            assertErrorCode(() -> provider.getMemberIdFromAccessToken(refreshToken), ErrorCode.INVALID_TOKEN);
        }

        @Test
        @DisplayName("다른 비밀 키로 만든 토큰(위조) → INVALID_TOKEN")
        void forgedTokenIsRejected() {
            JwtTokenProvider forger = new JwtTokenProvider(OTHER_SECRET, 1800, 1209600);
            String forged = forger.createAccessToken(1L);

            assertErrorCode(() -> provider.getMemberIdFromAccessToken(forged), ErrorCode.INVALID_TOKEN);
        }

        @Test
        @DisplayName("만료된 토큰 → TOKEN_EXPIRED")
        void expiredTokenIsRejected() {
            // 유효 시간을 -1초로 → 만들자마자 만료된 토큰
            JwtTokenProvider expiredProvider = new JwtTokenProvider(SECRET, -1, 1209600);
            String expired = expiredProvider.createAccessToken(1L);

            assertErrorCode(() -> provider.getMemberIdFromAccessToken(expired), ErrorCode.TOKEN_EXPIRED);
        }

        @Test
        @DisplayName("토큰 모양이 아닌 문자열 → INVALID_TOKEN")
        void malformedTokenIsRejected() {
            assertErrorCode(() -> provider.getMemberIdFromAccessToken("abc"), ErrorCode.INVALID_TOKEN);
        }
    }

    // 실행하면 BusinessException이 나고, 그 에러 코드가 기대값인지 확인하는 도우미
    private void assertErrorCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(expected);
    }
}