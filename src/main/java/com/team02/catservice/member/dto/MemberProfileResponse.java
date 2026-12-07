package com.team02.catservice.member.dto;

import com.team02.catservice.member.entity.Member;

import java.time.LocalDateTime;

// 다른 회원 프로필 조회 응답 (공개라서 로그인 아이디·권한은 빼고 닉네임·가입일만)
public record MemberProfileResponse(
        Long id,
        String nickname,
        LocalDateTime createdAt
) {
    public static MemberProfileResponse from(Member member) {
        return new MemberProfileResponse(
                member.getId(),
                member.getNickname(),
                member.getCreatedAt()
        );
    }
}