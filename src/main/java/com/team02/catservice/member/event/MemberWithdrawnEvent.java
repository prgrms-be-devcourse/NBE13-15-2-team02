package com.team02.catservice.member.event;

// 회원이 탈퇴했을 때 발행하는 이벤트 (auth가 받아서 Refresh Token을 지움)
public record MemberWithdrawnEvent(Long memberId) {
}