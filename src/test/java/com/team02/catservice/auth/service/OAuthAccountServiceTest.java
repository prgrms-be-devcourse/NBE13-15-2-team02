package com.team02.catservice.auth.service;

import com.team02.catservice.auth.entity.OAuthAccount;
import com.team02.catservice.auth.repository.OAuthAccountRepository;
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.member.service.MemberService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("카카오 계정 연결 서비스")
class OAuthAccountServiceTest {

    // DB 대신 쓰는 가짜 Repository, 회원 생성도 가짜 (불렸는지만 확인)
    private final OAuthAccountRepository oauthAccountRepository = mock(OAuthAccountRepository.class);
    private final MemberService memberService = mock(MemberService.class);
    // 스프링 없이 직접 조립
    private final OAuthAccountService oauthAccountService = new OAuthAccountService(oauthAccountRepository, memberService);

    @Nested
    @DisplayName("카카오 계정 연결")
    class Link {

        @Test
        @DisplayName("이미 연결된 카카오 계정이면 그 회원을 그대로 돌려주고, 새 회원은 만들지 않는다")
        void existingLink() {
            Member member = Member.createKakaoMember("o1", "encoded", "나비");
            OAuthAccount account = new OAuthAccount(member, "kakao", "12345");
            when(oauthAccountRepository.findByProviderAndProviderUserId("kakao", "12345")).thenReturn(Optional.of(account));

            Member result = oauthAccountService.link("kakao", "12345", "나비");

            assertThat(result).isSameAs(member);                       // 같은 회원 (재로그인)
            verify(memberService, never()).registerKakao(any());       // 새 회원을 안 만들었는지
            verify(oauthAccountRepository, never()).save(any());       // 새 연결도 안 만들었는지
        }

        @Test
        @DisplayName("처음 보는 카카오 계정이면 회원과 연결을 만들고, 아이디를 'o + 연결 번호'로 정한다")
        void newLink() {
            Member newMember = Member.createKakaoMember("t123456789012", "encoded", "나비");
            when(oauthAccountRepository.findByProviderAndProviderUserId("kakao", "12345")).thenReturn(Optional.empty());
            when(memberService.registerKakao("나비")).thenReturn(newMember);
            when(oauthAccountRepository.save(any(OAuthAccount.class))).thenAnswer(call -> {
                OAuthAccount saved = call.getArgument(0);
                ReflectionTestUtils.setField(saved, "id", 10L);   // DB가 연결 번호 10을 붙여 준 것처럼
                return saved;
            });

            Member result = oauthAccountService.link("kakao", "12345", "나비");

            assertThat(result).isSameAs(newMember);
            verify(memberService).assignKakaoLoginId(newMember, "o10");   // 연결 번호 10 → 아이디 o10
        }
    }
}