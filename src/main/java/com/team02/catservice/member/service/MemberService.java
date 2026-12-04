package com.team02.catservice.member.service;

import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import com.team02.catservice.member.dto.MemberProfileResponse;
import com.team02.catservice.member.dto.MemberResponse;
import com.team02.catservice.member.dto.MemberUpdateRequest;                       // [수정]
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.member.entity.MemberStatus;
import com.team02.catservice.member.event.MemberWithdrawnEvent;
import com.team02.catservice.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MemberService {

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;   // 탈퇴 이벤트 발행용

    // 다른 도메인이 회원을 가져가는 통로 (탈퇴 회원도 그대로 돌려줌 → "탈퇴한 회원" 표시는 각 도메인에서)
    public Member getMember(Long memberId) {
        return memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
    }

    @Transactional
    public Member register(String loginId, String rawPassword, String nickname) {
        // 아이디 중복일 경우(409)
        if (memberRepository.existsByLoginId(loginId)) {
            throw new BusinessException(ErrorCode.DUPLICATE_LOGIN_ID);
        }
        // 닉네임 중복일 경우(409)
        if (memberRepository.existsByNickname(nickname)) {
            throw new BusinessException(ErrorCode.DUPLICATE_NICKNAME);
        }
        // 비밀번호 암호화해서 Member 생성
        Member member = new Member(loginId, passwordEncoder.encode(rawPassword), nickname);

        // 저장 및 리턴
        return memberRepository.save(member);
    }

    // 카카오 첫 로그인: 임시 아이디와 임의 비밀번호로 회원 생성
    @Transactional
    public Member registerKakao(String kakaoNickname) {
        String tempLoginId = "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String encodedPassword = passwordEncoder.encode(UUID.randomUUID().toString());

        Member member = Member.createKakaoMember(tempLoginId, encodedPassword, uniqueNickname(kakaoNickname));
        return memberRepository.save(member);
    }

    // 연결 번호가 정해지면 아이디를 "o + 연결 번호"로 확정 (예: o5)
    @Transactional
    public void assignKakaoLoginId(Member member, String loginId) {
        member.assignLoginId(loginId);
    }

    // 닉네임은 중복 불가라서, 카카오 닉네임이 이미 있으면 뒤에 숫자 4자리를 붙임
    private String uniqueNickname(String kakaoNickname) {
        String base = (kakaoNickname == null || kakaoNickname.isBlank()) ? "카카오회원" : kakaoNickname.strip();
        if (base.length() > 15) {
            base = base.substring(0, 15);
        }
        String candidate = base;
        while (memberRepository.existsByNickname(candidate)) {
            candidate = base + ThreadLocalRandom.current().nextInt(1000, 10000);
        }
        return candidate;
    }

    // 로그인: 아이디·비밀번호가 맞는지 확인하고 회원을 돌려줌 (틀리면 401)
    public Member authenticate(String loginId, String rawPassword) {
        // 1. 아이디로 회원 찾기
        Member member = memberRepository.findByLoginId(loginId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_FAILED));

        // 2. 탈퇴했거나, 비밀번호가 없거나(카카오 가입)
        if (member.getStatus() == MemberStatus.WITHDRAWN || member.getPassword() == null || !passwordEncoder.matches(rawPassword, member.getPassword())) {
            throw new BusinessException(ErrorCode.LOGIN_FAILED);
        }
        // 3. 다 통과하면 회원 리턴
        return member;
    }

    // 내 정보 조회 (GET /members/me)
    public MemberResponse getMyInfo(Long memberId) {
        return MemberResponse.from(getActiveMember(memberId));
    }

    // 다른 회원 프로필 조회 (GET /members/{memberId}, 공개)
    public MemberProfileResponse getProfile(Long memberId) {
        return MemberProfileResponse.from(getActiveMember(memberId));
    }

    // [수정] 내 정보 수정 (PATCH /members/me): 보낸 값만 바꿈
    @Transactional
    public MemberResponse updateMyInfo(Long memberId, MemberUpdateRequest request) {
        // 0. 아무것도 안 보냈으면 400
        if (request.nickname() == null && request.newPassword() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "수정할 값이 없습니다.");
        }
        Member member = getActiveMember(memberId);   // 없거나 탈퇴했으면 404

        // 1. 닉네임: 지금 내 닉네임과 다를 때만 중복 검사 후 변경
        if (request.nickname() != null && !request.nickname().equals(member.getNickname())) {
            if (memberRepository.existsByNickname(request.nickname())) {
                throw new BusinessException(ErrorCode.DUPLICATE_NICKNAME);   // 409
            }
            member.changeNickname(request.nickname());
        }

        // 2. 비밀번호: 현재 비밀번호가 맞을 때만 새 비밀번호(해시)로 변경
        if (request.newPassword() != null) {
            if (request.currentPassword() == null
                    || member.getPassword() == null   // 카카오 가입 회원은 비밀번호가 없음
                    || !passwordEncoder.matches(request.currentPassword(), member.getPassword())) {
                throw new BusinessException(ErrorCode.INVALID_INPUT, "현재 비밀번호가 올바르지 않습니다.");
            }
            member.changePassword(passwordEncoder.encode(request.newPassword()));
        }

        return MemberResponse.from(member);
    }

    // 회원 탈퇴 (DELETE /members/me): 상태만 WITHDRAWN으로 바꾸고, 탈퇴 이벤트 발행
    // member는 auth를 참조할 수 없어서(README 참조 규칙), Refresh Token 삭제는 auth가 이벤트를 받아서 처리
    @Transactional
    public void withdraw(Long memberId) {
        Member member = getActiveMember(memberId);   // 없거나 이미 탈퇴했으면 404
        member.withdraw();
        eventPublisher.publishEvent(new MemberWithdrawnEvent(memberId));
    }

    // 탈퇴하지 않은 회원만 돌려줌 (없거나 탈퇴했으면 404)
    private Member getActiveMember(Long memberId) {
        Member member = getMember(memberId);
        if (member.getStatus() == MemberStatus.WITHDRAWN) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }
        return member;
    }
}