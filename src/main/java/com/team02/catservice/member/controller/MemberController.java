package com.team02.catservice.member.controller;

import com.team02.catservice.global.response.ApiResponse;
import com.team02.catservice.global.security.SecurityUtil;
import com.team02.catservice.member.dto.MemberProfileResponse;
import com.team02.catservice.member.dto.MemberResponse;
import com.team02.catservice.member.service.MemberService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.DeleteMapping;

@RestController
@RequestMapping("/api/v1/members")
@RequiredArgsConstructor
public class MemberController {
    private final MemberService memberService;

    // 내 정보 조회 (로그인 필요)
    @GetMapping("/me")
    public ApiResponse<MemberResponse> getMyInfo() {
        MemberResponse response = memberService.getMyInfo(SecurityUtil.getCurrentMemberId());
        return ApiResponse.ok("내 정보를 조회했습니다.", response);
    }

    // 다른 회원 프로필 조회 (공개)
    @GetMapping("/{memberId}")
    public ApiResponse<MemberProfileResponse> getProfile(@PathVariable Long memberId) {
        MemberProfileResponse response = memberService.getProfile(memberId);
        return ApiResponse.ok("회원 프로필을 조회했습니다.", response);
    }

    // 회원 탈퇴 (로그인 필요, 상태만 WITHDRAWN으로 바꾸고 Refresh Token 삭제)
    @DeleteMapping("/me")
    public ApiResponse<Void> withdraw() {
        memberService.withdraw(SecurityUtil.getCurrentMemberId());
        return ApiResponse.ok("회원 탈퇴가 완료되었습니다.");
    }
}