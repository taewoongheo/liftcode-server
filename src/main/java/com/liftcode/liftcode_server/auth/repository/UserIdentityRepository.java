package com.liftcode.liftcode_server.auth.repository;

import com.liftcode.liftcode_server.auth.domain.IdentityProvider;
import com.liftcode.liftcode_server.auth.domain.UserIdentity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserIdentityRepository extends JpaRepository<UserIdentity, UUID> {

    /** Also loads the user, so that it can be read after the transaction. */
    @EntityGraph(attributePaths = "user")
    Optional<UserIdentity> findByProviderAndProviderSubject(IdentityProvider provider, String providerSubject);

    Optional<UserIdentity> findByUserIdAndProvider(UUID userId, IdentityProvider provider);
}
