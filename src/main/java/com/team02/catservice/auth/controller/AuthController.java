package com.team02.catservice.auth.controller;

import com.team02.catservice.auth.dto.LoginRequest;
import com.team02.catservice.auth.dto.ReissueRequest;
import com.team02.catservice.auth.dto.SignupRequest;
import com.team02.catservice.auth.dto.TokenResponse;
import com.team02.catservice.auth.service.AuthService;
import com.team02.catservice.global.response.ApiResponse;
import com.team02.catservice.global.security.SecurityUtil;
import com.team02.catservice.member.dto.MemberResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;

    // 회원가입
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED) // 성공하면 201 응답
    public ApiResponse<MemberResponse> signup(@Valid @RequestBody SignupRequest request) {
        MemberResponse response = authService.signup(request);
        return ApiResponse.created("회원가입이 완료되었습니다.", response);
    }

    // 로그인
    @PostMapping("/login")
    public ApiResponse<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        TokenResponse response = authService.login(request);
        return ApiResponse.ok("로그인되었습니다.", response);
    }

    // 토큰 재발급 (로그인 없이 Refresh Token으로 요청, SecurityConfig에서 공개)
    @PostMapping("/reissue")
    public ApiResponse<TokenResponse> reissue(@Valid @RequestBody ReissueRequest request) {
        TokenResponse response = authService.reissue(request);
        return ApiResponse.ok("토큰이 재발급되었습니다.", response);
    }

    // 로그아웃 (Access Token 필요, 로그인한 회원의 Refresh Token 삭제)
    @PostMapping("/logout")
    public ApiResponse<Void> logout() {
        authService.logout(SecurityUtil.getCurrentMemberId());
        return ApiResponse.ok("로그아웃되었습니다.");
    }
}