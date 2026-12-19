package com.sporthub.repository;

import com.sporthub.entity.UserAuthProvider;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserAuthProviderRepository extends JpaRepository<UserAuthProvider, Long> {
    Optional<UserAuthProvider> findByProviderAndProviderSubject(String provider, String subject);

    Optional<UserAuthProvider> findByUser_IdAndProvider(Long userId, String provider);
}
