package com.team02.catservice.auth.listener;

import com.team02.catservice.auth.service.AuthService;
import com.team02.catservice.member.event.MemberWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

// 회원이 탈퇴하면 그 회원의 Refresh Token을 지워서 재발급을 막는다
// (member는 auth를 참조할 수 없어서, 탈퇴 이벤트를 auth가 받아서 처리)
@Component
@RequiredArgsConstructor
public class MemberWithdrawnEventListener {

    private final AuthService authService;

    @EventListener
    public void handle(MemberWithdrawnEvent event) {
        authService.logout(event.memberId());   // 로그아웃과 같은 일: Refresh Token 삭제
    }
}