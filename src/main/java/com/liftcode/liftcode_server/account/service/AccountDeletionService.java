package com.liftcode.liftcode_server.account.service;

import com.liftcode.liftcode_server.account.config.AccountDeletionProperties;
import com.liftcode.liftcode_server.auth.domain.IdentityProvider;
import com.liftcode.liftcode_server.auth.domain.UserIdentity;
import com.liftcode.liftcode_server.auth.repository.UserIdentityRepository;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exception.ServiceUnavailableException;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Deletes a user's account. The user's data is gone when {@link #deleteAccount} returns. Apple and RevenueCat are
 * told afterwards by {@link AccountDeletionJobRunner}, so an outage there does not keep the data here.
 */
@Service
@RequiredArgsConstructor
public class AccountDeletionService {

    private final AccountDeletionProperties properties;
    private final UserRepository userRepository;
    private final UserIdentityRepository userIdentityRepository;
    private final AppleAccountClient appleAccountClient;
    private final UserDeletionService userDeletionService;

    /**
     * Succeeds when the user is already gone, so the app can retry after a lost response. When it throws, nothing
     * was deleted. Not transactional, so that the request to Apple does not hold a database connection.
     *
     * @param appleAuthorizationCode required for a user who signs in with Apple, otherwise ignored
     */
    public void deleteAccount(UUID userId, String appleAuthorizationCode) {
        if (!userRepository.existsById(userId)) {
            return;
        }
        if (!properties.revenueCat().isConfigured()) {
            throw new ServiceUnavailableException("Account deletion needs liftcode.account-deletion.revenue-cat");
        }
        String appleRefreshToken = userIdentityRepository.findByUserIdAndProvider(userId, IdentityProvider.APPLE)
                .map(identity -> appleRefreshToken(identity, appleAuthorizationCode))
                .orElse(null);
        userDeletionService.deleteUser(userId, appleRefreshToken);
    }

    /**
     * Exchanges the code now, because it works only once and for five minutes, and a retry may run much later.
     * The refresh token does not expire.
     */
    private String appleRefreshToken(UserIdentity identity, String authorizationCode) {
        if (authorizationCode == null || authorizationCode.isBlank()) {
            throw new InvalidRequestException("Apple authorization code is required");
        }
        AppleAuthorization authorization = appleAccountClient.exchange(authorizationCode);
        if (!authorization.subject().equals(identity.getProviderSubject())) {
            throw new InvalidRequestException("Apple authorization code belongs to another Apple account");
        }
        return authorization.refreshToken();
    }
}
