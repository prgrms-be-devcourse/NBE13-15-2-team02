package com.team02.catservice.auth.service;

import com.team02.catservice.auth.entity.OAuthAccount;
import com.team02.catservice.auth.repository.OAuthAccountRepository;
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.member.service.MemberService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 외부 계정(카카오)을 우리 회원과 연결 (교안 08 OAuthAccountService)
@Service
@RequiredArgsConstructor
public class OAuthAccountService {

    private final OAuthAccountRepository oauthAccountRepository;
    private final MemberService memberService;

    // provider + 외부 id로 연결을 먼저 찾고, 없을 때만 새 회원과 연결을 만든다
    @Transactional
    public Member link(String provider, String providerUserId, String nickname) {
        return oauthAccountRepository.findByProviderAndProviderUserId(provider, providerUserId)
                .map(OAuthAccount::getMember)                                  // 재로그인: 기존 회원
                .orElseGet(() -> create(provider, providerUserId, nickname));  // 첫 로그인: 새로 만들기
    }

    // 회원 저장 → 연결 저장 → 연결 번호로 아이디 확정 (link의 트랜잭션 안에서 함께 처리)
    private Member create(String provider, String providerUserId, String nickname) {
        Member member = memberService.registerKakao(nickname);
        OAuthAccount account = oauthAccountRepository.save(new OAuthAccount(member, provider, providerUserId));
        memberService.assignKakaoLoginId(member, "o" + account.getId());
        return member;
    }
}