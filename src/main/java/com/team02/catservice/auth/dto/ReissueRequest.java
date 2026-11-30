package com.team02.catservice.auth.dto;

import jakarta.validation.constraints.NotBlank;

// 토큰 재발급 요청: 로그인(또는 직전 재발급) 때 받은 Refresh Token
public record ReissueRequest(
        @NotBlank(message = "Refresh Token은 필수입니다.")
        String refreshToken
) {
}