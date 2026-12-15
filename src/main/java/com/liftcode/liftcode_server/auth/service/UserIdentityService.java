package com.liftcode.liftcode_server.auth.service;

import com.liftcode.liftcode_server.auth.domain.IdentityProvider;
import com.liftcode.liftcode_server.auth.domain.UserIdentity;
import com.liftcode.liftcode_server.auth.repository.UserIdentityRepository;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserIdentityService {

    private final UserIdentityRepository userIdentityRepository;
    private final UserRepository userRepository;

    /**
     * Returns the user linked to the provider account, creating the user and the link on the first sign-in.
     * Two concurrent first sign-ins of one account both miss the lookup; the second insert then violates the
     * unique (provider, subject) constraint and throws, and its transaction rolls back without leaving a user.
     */
    @Transactional
    public User findOrCreateUser(IdentityProvider provider, String subject, String name) {
        return userIdentityRepository.findByProviderAndProviderSubject(provider, subject)
                .map(UserIdentity::getUser)
                .orElseGet(() -> {
                    User user = userRepository.save(new User(name));
                    userIdentityRepository.saveAndFlush(new UserIdentity(user, provider, subject));
                    return user;
                });
    }
}
