package com.team02.catservice.auth.service;

import com.team02.catservice.auth.dto.LoginRequest;
import com.team02.catservice.auth.dto.ReissueRequest;
import com.team02.catservice.auth.dto.SignupRequest;
import com.team02.catservice.auth.dto.TokenResponse;
import com.team02.catservice.auth.entity.RefreshToken;
import com.team02.catservice.auth.repository.RefreshTokenRepository;
import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import com.team02.catservice.global.security.JwtTokenProvider;
import com.team02.catservice.member.dto.MemberResponse;
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.member.entity.MemberStatus;
import com.team02.catservice.member.service.MemberService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final MemberService memberService;
    private final JwtTokenProvider jwtTokenProvider;
    private final RefreshTokenRepository refreshTokenRepository;
    private final OAuthAccountService oauthAccountService;

    public MemberResponse signup(SignupRequest request) {
        // memberService.register(...)로 가입하고, 돌아온 Member 받기
        Member member = memberService.register(
                request.loginId(),
                request.password(),
                request.nickname()
        );
        // MemberResponse.from(...)으로 바꿔서 return
        return MemberResponse.from(member);
    }

    // 로그인 : 회원 확인 -> 토큰 2개 발급 -> Refresh Token 저장(있을 시 교체) -> 토큰 응답
    @Transactional
    public TokenResponse login(LoginRequest request) {
        // 아이디 & 비번 확인 (틀리면 401)
        Member member = memberService.authenticate(request.loginId(), request.password());
        return issueTokens(member);
    }

    // 카카오 로그인 : 카카오 계정에 연결된 회원(처음이면 새로 만듦)에게 토큰 2개 발급 (교안 08 성공 핸들러의 JWT 발급 부분)
    @Transactional
    public TokenResponse kakaoLogin(String kakaoId, String nickname) {
        Member member = oauthAccountService.link("kakao", kakaoId, nickname);

        // 탈퇴한 회원은 카카오로도 로그인할 수 없음 (일반 로그인과 같은 규칙)
        if (member.getStatus() == MemberStatus.WITHDRAWN) {
            throw new BusinessException(ErrorCode.OAUTH_LOGIN_FAILED);
        }
        return issueTokens(member);
    }

    // 일반·카카오 로그인 공통 : 토큰 2개 생성 -> Refresh Token 저장 또는 교체 -> 토큰 응답
    private TokenResponse issueTokens(Member member) {
        String accessToken = jwtTokenProvider.createAccessToken(member.getId());
        String refreshToken = jwtTokenProvider.createRefreshToken(member.getId());
        LocalDateTime expiresAt = LocalDateTime.now().plusSeconds(jwtTokenProvider.getRefreshExpirationSeconds());

        Optional<RefreshToken> saved = refreshTokenRepository.findByMemberId(member.getId());
        if (saved.isPresent()) {
            saved.get().rotate(refreshToken, expiresAt);
        } else {
            refreshTokenRepository.save(new RefreshToken(member, refreshToken, expiresAt));
        }
        return new TokenResponse(accessToken, refreshToken);
    }

    // 재발급 : Refresh Token 검사 -> DB에 저장된 최신 토큰과 같은지 확인 -> 새 토큰 2개 발급 + DB 교체
    @Transactional
    public TokenResponse reissue(ReissueRequest request) {
        String refreshToken = request.refreshToken();

        // 1. 도장·만료·종류(refresh) 검사 -> 회원 번호 (틀리면 401)
        Long memberId = jwtTokenProvider.getMemberIdFromRefreshToken(refreshToken);

        // 2. DB에 저장된 그 회원의 Refresh Token 찾기 (로그아웃해서 없으면 401)
        RefreshToken saved = refreshTokenRepository.findByMemberId(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_TOKEN));

        // 3. 보낸 토큰이 DB의 최신 토큰과 같은지 확인 (이미 한 번 쓴 옛 토큰이면 401)
        if (!saved.getToken().equals(refreshToken)) {
            throw new BusinessException(ErrorCode.INVALID_TOKEN);
        }

        // 4. 새 토큰 2개 만들고, DB의 Refresh Token을 새 것으로 교체 (rotate)
        String newAccessToken = jwtTokenProvider.createAccessToken(memberId);
        String newRefreshToken = jwtTokenProvider.createRefreshToken(memberId);
        LocalDateTime expiresAt = LocalDateTime.now().plusSeconds(jwtTokenProvider.getRefreshExpirationSeconds());
        saved.rotate(newRefreshToken, expiresAt);

        return new TokenResponse(newAccessToken, newRefreshToken);
    }

    // 로그아웃 : 그 회원의 Refresh Token을 DB에서 삭제 -> 이후 재발급 불가
    @Transactional
    public void logout(Long memberId) {
        refreshTokenRepository.findByMemberId(memberId)
                .ifPresent(refreshTokenRepository::delete);
    }
}