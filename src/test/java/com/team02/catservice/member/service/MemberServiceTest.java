package com.team02.catservice.member.service;

import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.member.entity.Provider;
import com.team02.catservice.member.repository.MemberRepository;
import com.team02.catservice.member.entity.MemberStatus;
import com.team02.catservice.member.event.MemberWithdrawnEvent;
import com.team02.catservice.member.dto.MemberUpdateRequest;
import org.springframework.context.ApplicationEventPublisher;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("회원 서비스")
class MemberServiceTest {

    private static final String RAW_PASSWORD = "password1234";

    // DB 대신 쓰는 가짜 Repository (대답을 미리 정해 둘 수 있음)
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    // 비밀번호 암호화는 진짜 BCrypt 사용 (해시·비교까지 실제로 확인)
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    // 스프링 없이 직접 조립
    // 이벤트 발행도 가짜로 (발행됐는지만 확인)
    private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
    private final MemberService memberService = new MemberService(memberRepository, passwordEncoder, eventPublisher);

    // 비밀번호가 BCrypt로 저장된 테스트 회원
    private Member member() {
        return new Member("tester", passwordEncoder.encode(RAW_PASSWORD), "테스터");
    }

    @Nested
    @DisplayName("회원가입")
    class Register {

        @Test
        @DisplayName("성공하면 비밀번호는 원문이 아니라 해시로 저장된다")
        void savesHashedPassword() {
            when(memberRepository.existsByLoginId("newbie")).thenReturn(false);
            when(memberRepository.existsByNickname("새회원")).thenReturn(false);
            when(memberRepository.save(any(Member.class))).thenAnswer(call -> call.getArgument(0)); // 받은 회원 그대로 돌려줌

            Member saved = memberService.register("newbie", RAW_PASSWORD, "새회원");

            assertThat(saved.getLoginId()).isEqualTo("newbie");
            assertThat(saved.getPassword()).isNotEqualTo(RAW_PASSWORD);                   // 원문 저장 X
            assertThat(passwordEncoder.matches(RAW_PASSWORD, saved.getPassword())).isTrue(); // 해시는 원문과 맞음
        }

        @Test
        @DisplayName("이미 있는 아이디면 409 DUPLICATE_LOGIN_ID, 저장하지 않는다")
        void duplicateLoginId() {
            when(memberRepository.existsByLoginId("tester")).thenReturn(true);

            assertErrorCode(() -> memberService.register("tester", RAW_PASSWORD, "새닉네임"), ErrorCode.DUPLICATE_LOGIN_ID);
            verify(memberRepository, never()).save(any());   // save가 한 번도 안 불렸는지 확인
        }

        @Test
        @DisplayName("이미 있는 닉네임이면 409 DUPLICATE_NICKNAME, 저장하지 않는다")
        void duplicateNickname() {
            when(memberRepository.existsByLoginId("newbie")).thenReturn(false);
            when(memberRepository.existsByNickname("테스터")).thenReturn(true);

            assertErrorCode(() -> memberService.register("newbie", RAW_PASSWORD, "테스터"), ErrorCode.DUPLICATE_NICKNAME);
            verify(memberRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("로그인 확인")
    class Authenticate {

        @Test
        @DisplayName("아이디·비밀번호가 맞으면 회원을 돌려준다")
        void success() {
            Member member = member();
            when(memberRepository.findByLoginId("tester")).thenReturn(Optional.of(member));

            Member result = memberService.authenticate("tester", RAW_PASSWORD);

            assertThat(result).isSameAs(member);
        }

        @Test
        @DisplayName("없는 아이디 → 401 LOGIN_FAILED")
        void unknownLoginId() {
            when(memberRepository.findByLoginId("nobody")).thenReturn(Optional.empty());

            assertErrorCode(() -> memberService.authenticate("nobody", RAW_PASSWORD), ErrorCode.LOGIN_FAILED);
        }

        @Test
        @DisplayName("비밀번호가 틀리면 → 401 LOGIN_FAILED (없는 아이디와 같은 응답)")
        void wrongPassword() {
            when(memberRepository.findByLoginId("tester")).thenReturn(Optional.of(member()));

            assertErrorCode(() -> memberService.authenticate("tester", "wrong1234"), ErrorCode.LOGIN_FAILED);
        }

        @Test
        @DisplayName("탈퇴한 회원 → 401 LOGIN_FAILED")
        void withdrawnMember() {
            Member member = member();
            member.withdraw();
            when(memberRepository.findByLoginId("tester")).thenReturn(Optional.of(member));

            assertErrorCode(() -> memberService.authenticate("tester", RAW_PASSWORD), ErrorCode.LOGIN_FAILED);
        }

        @Test
        @DisplayName("비밀번호가 없는 회원(카카오 가입) → 401 LOGIN_FAILED")
        void memberWithoutPassword() {
            Member kakaoMember = new Member("kakao", null, "카카오회원");
            when(memberRepository.findByLoginId("kakao")).thenReturn(Optional.of(kakaoMember));

            assertErrorCode(() -> memberService.authenticate("kakao", RAW_PASSWORD), ErrorCode.LOGIN_FAILED);
        }
    }

    @Nested
    @DisplayName("회원 조회")
    class GetMember {

        @Test
        @DisplayName("없는 회원 번호 → 404 MEMBER_NOT_FOUND")
        void notFound() {
            when(memberRepository.findById(99L)).thenReturn(Optional.empty());

            assertErrorCode(() -> memberService.getMember(99L), ErrorCode.MEMBER_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("내 정보 수정")
    class Update {

        @Test
        @DisplayName("닉네임만 보내면 닉네임이 바뀐다")
        void changeNickname() {
            Member member = member();
            when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
            when(memberRepository.existsByNickname("새닉네임")).thenReturn(false);

            memberService.updateMyInfo(1L, new MemberUpdateRequest("새닉네임", null, null));

            assertThat(member.getNickname()).isEqualTo("새닉네임");
        }

        @Test
        @DisplayName("지금 내 닉네임을 그대로 보내면 중복 검사 없이 통과한다")
        void sameNickname() {
            Member member = member();   // 닉네임 "테스터"
            when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

            memberService.updateMyInfo(1L, new MemberUpdateRequest("테스터", null, null));

            verify(memberRepository, never()).existsByNickname(any());   // 중복 검사를 안 했는지
        }

        @Test
        @DisplayName("다른 회원이 쓰는 닉네임 → 409 DUPLICATE_NICKNAME")
        void duplicateNickname() {
            when(memberRepository.findById(1L)).thenReturn(Optional.of(member()));
            when(memberRepository.existsByNickname("남의닉네임")).thenReturn(true);

            assertErrorCode(() -> memberService.updateMyInfo(1L, new MemberUpdateRequest("남의닉네임", null, null)),
                    ErrorCode.DUPLICATE_NICKNAME);
        }

        @Test
        @DisplayName("아무것도 안 보내면 400 INVALID_INPUT")
        void nothingToUpdate() {
            assertErrorCode(() -> memberService.updateMyInfo(1L, new MemberUpdateRequest(null, null, null)),
                    ErrorCode.INVALID_INPUT);
        }

        @Test
        @DisplayName("현재 비밀번호가 맞으면 새 비밀번호(해시)로 바뀐다")
        void changePassword() {
            Member member = member();
            when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

            memberService.updateMyInfo(1L, new MemberUpdateRequest(null, RAW_PASSWORD, "newpass1234"));

            assertThat(passwordEncoder.matches("newpass1234", member.getPassword())).isTrue();   // 새 비밀번호와 맞음
            assertThat(passwordEncoder.matches(RAW_PASSWORD, member.getPassword())).isFalse();   // 옛 비밀번호는 안 맞음
        }

        @Test
        @DisplayName("현재 비밀번호가 틀리면 400, 비밀번호는 그대로")
        void wrongCurrentPassword() {
            Member member = member();
            String before = member.getPassword();
            when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

            assertErrorCode(() -> memberService.updateMyInfo(1L, new MemberUpdateRequest(null, "wrong1234", "newpass1234")),
                    ErrorCode.INVALID_INPUT);
            assertThat(member.getPassword()).isEqualTo(before);   // 안 바뀌었는지
        }
    }

    @Nested
    @DisplayName("회원 탈퇴")
    class Withdraw {

        @Test
        @DisplayName("성공하면 상태가 WITHDRAWN이 되고 탈퇴 이벤트를 발행한다")
        void success() {
            Member member = member();
            when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

            memberService.withdraw(1L);

            assertThat(member.getStatus()).isEqualTo(MemberStatus.WITHDRAWN);
            verify(eventPublisher).publishEvent(new MemberWithdrawnEvent(1L));   // 이벤트가 발행됐는지
        }

        @Test
        @DisplayName("이미 탈퇴한 회원 → 404 MEMBER_NOT_FOUND, 이벤트 발행 안 함")
        void alreadyWithdrawn() {
            Member member = member();
            member.withdraw();
            when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

            assertErrorCode(() -> memberService.withdraw(1L), ErrorCode.MEMBER_NOT_FOUND);
            verify(eventPublisher, never()).publishEvent(any(Object.class));
        }
    }

    @Nested
    @DisplayName("카카오 첫 로그인 회원 생성")
    class RegisterKakao {

        @Test
        @DisplayName("닉네임이 없으면 '카카오회원'으로 만들고, 가입 방식은 KAKAO, 임시 아이디는 t로 시작한다")
        void defaultNickname() {
            when(memberRepository.save(any(Member.class))).thenAnswer(call -> call.getArgument(0)); // 받은 회원 그대로 돌려줌

            Member saved = memberService.registerKakao(null);

            assertThat(saved.getNickname()).isEqualTo("카카오회원");
            assertThat(saved.getProvider()).isEqualTo(Provider.KAKAO);
            assertThat(saved.getLoginId()).startsWith("t").hasSize(13);   // "t" + 12글자
        }

        @Test
        @DisplayName("15자보다 긴 닉네임은 앞 15자만 쓴다 (숫자 4자리가 붙어도 20자 이내)")
        void truncatesLongNickname() {
            when(memberRepository.save(any(Member.class))).thenAnswer(call -> call.getArgument(0));

            Member saved = memberService.registerKakao("abcdefghijklmnopqrst");   // 20자

            assertThat(saved.getNickname()).isEqualTo("abcdefghijklmno");        // 앞 15자
        }

        @Test
        @DisplayName("이미 있는 닉네임이면 뒤에 숫자 4자리를 붙인다")
        void duplicateNicknameGetsNumber() {
            when(memberRepository.existsByNickname("나비")).thenReturn(true);    // "나비"는 이미 있음
            when(memberRepository.save(any(Member.class))).thenAnswer(call -> call.getArgument(0));

            Member saved = memberService.registerKakao("나비");

            assertThat(saved.getNickname()).matches("나비\\d{4}");               // 나비1234 같은 모양
        }
    }

    private void assertErrorCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(expected);
    }
}