package com.team02.catservice.auth.repository;

import com.team02.catservice.auth.entity.OAuthAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OAuthAccountRepository extends JpaRepository<OAuthAccount, Long> {
    // 제공자 이름 + 제공자가 준 사용자 번호로 연결 찾기 (교안 08 그대로)
    Optional<OAuthAccount> findByProviderAndProviderUserId(String provider, String providerUserId);
}