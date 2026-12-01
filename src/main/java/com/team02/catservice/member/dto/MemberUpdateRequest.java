package com.team02.catservice.member.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// 내 정보 수정 요청 (바꿀 값만 보내면 됨, 안 보낸 값은 null)
public record MemberUpdateRequest(
        @Size(min = 2, max = 20, message = "닉네임은 2~20자입니다.")
        String nickname,

        String currentPassword,   // 비밀번호를 바꿀 때만 필요 (본인 확인용)

        @Size(min = 8, max = 72, message = "비밀번호는 8~72자입니다.")
        @Pattern(regexp = "^[\\x21-\\x7E]+$", message = "비밀번호는 영문, 숫자, 특수문자만 사용할 수 있습니다.")
        String newPassword
) {
        
}