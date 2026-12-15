package com.liftcode.liftcode_server.auth.repository;

import com.liftcode.liftcode_server.auth.domain.IdentityProvider;
import com.liftcode.liftcode_server.auth.domain.UserIdentity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserIdentityRepository extends JpaRepository<UserIdentity, UUID> {

    Optional<UserIdentity> findByProviderAndProviderSubject(IdentityProvider provider, String providerSubject);
}
