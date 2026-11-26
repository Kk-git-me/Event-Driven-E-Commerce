package com.ecommerce.identity.repository;

import com.ecommerce.identity.domain.OAuthAccountEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface OAuthAccountRepository extends JpaRepository<OAuthAccountEntity, UUID> {
    Optional<OAuthAccountEntity> findByProviderAndProviderUserId(String provider, String providerUserId);
    Optional<OAuthAccountEntity> findByUserId(UUID userId);
}
