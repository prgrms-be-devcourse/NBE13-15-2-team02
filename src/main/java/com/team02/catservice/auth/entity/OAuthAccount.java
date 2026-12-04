package com.team02.catservice.auth.entity;

import com.team02.catservice.global.entity.BaseEntity;
import com.team02.catservice.member.entity.Member;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 외부 계정(카카오)과 우리 회원의 연결표 (교안 08 OAuthAccount)
@Entity
@Table(
        name = "oauth_account",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_oauth_provider_user",
                columnNames = {"provider", "provider_user_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OAuthAccount extends BaseEntity {

    // 연결된 우리 회원. 교안처럼 기본(EAGER) 조회: 로그인 성공 처리에서 회원 정보를 바로 읽기 위해
    @ManyToOne(optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    // 제공자 이름 (kakao)
    @Column(nullable = false, length = 20)
    private String provider;

    // 제공자가 준 사용자 번호 (카카오 응답의 최상위 id를 문자열로)
    @Column(name = "provider_user_id", nullable = false, length = 64)
    private String providerUserId;

    public OAuthAccount(Member member, String provider, String providerUserId) {
        this.member = member;
        this.provider = provider;
        this.providerUserId = providerUserId;
    }
}