package com.liftcode.liftcode_server.auth.service;

import com.liftcode.liftcode_server.auth.domain.IdentityProvider;
import com.liftcode.liftcode_server.auth.domain.RefreshToken;
import com.liftcode.liftcode_server.auth.dto.TokenResponse;
import com.liftcode.liftcode_server.auth.repository.RefreshTokenRepository;
import com.liftcode.liftcode_server.exception.UnauthenticatedException;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    static final String DEFAULT_USER_NAME = "LiftCode account";
    /** {@code users.name} is varchar(255); PostgreSQL counts characters, not UTF-16 units. */
    private static final int MAX_USER_NAME_LENGTH = 255;

    private final GoogleIdTokenVerifier googleIdTokenVerifier;
    private final UserIdentityService userIdentityService;
    private final AccessTokenIssuer accessTokenIssuer;
    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;

    /**
     * Signs in with a Google ID token and returns new tokens for this device. The first sign-in of a Google
     * account creates its user. Not transactional, so that a lookup after a failed concurrent insert runs in a
     * new transaction.
     */
    public TokenResponse loginWithGoogle(String idToken) {
        GoogleAccount account = googleIdTokenVerifier.verify(idToken);
        String name = userName(account);
        UUID userId;
        try {
            userId = userIdentityService.findOrCreateUser(IdentityProvider.GOOGLE, account.subject(), name);
        } catch (DataIntegrityViolationException e) {
            // A concurrent first sign-in of the same account created the user; read it.
            userId = userIdentityService.findOrCreateUser(IdentityProvider.GOOGLE, account.subject(), name);
        }
        return issueTokens(userId);
    }

    /**
     * Returns a new access token for a signed-in device. The refresh token is not rotated, so the response
     * returns the same one.
     */
    @Transactional(readOnly = true)
    public TokenResponse refresh(String refreshToken) {
        UUID userId = refreshTokenRepository.findUserIdByTokenHash(RefreshTokenValues.hash(refreshToken))
                .orElseThrow(() -> new UnauthenticatedException("Invalid refresh token"));
        return new TokenResponse(userId, accessTokenIssuer.issue(userId), refreshToken);
    }

    /**
     * Signs this device out by deleting its refresh token. Succeeds when the token is already gone, so the app
     * can retry. Access tokens already issued stay valid until they expire.
     */
    @Transactional
    public void logout(String refreshToken) {
        refreshTokenRepository.deleteByTokenHash(RefreshTokenValues.hash(refreshToken));
    }

    /**
     * Signs every device of the user out by deleting all their refresh tokens. Access tokens already issued
     * stay valid until they expire.
     */
    @Transactional
    public void logoutAll(UUID userId) {
        refreshTokenRepository.deleteAllByUserId(userId);
    }

    private TokenResponse issueTokens(UUID userId) {
        String refreshToken = RefreshTokenValues.generate();
        refreshTokenRepository.save(
                new RefreshToken(userRepository.getReferenceById(userId), RefreshTokenValues.hash(refreshToken)));
        return new TokenResponse(userId, accessTokenIssuer.issue(userId), refreshToken);
    }

    /** Uses the Google name, then the email address, then a default, cut to the column length. */
    private static String userName(GoogleAccount account) {
        String name = firstNonBlank(account.name(), account.email(), DEFAULT_USER_NAME);
        int[] codePoints = name.codePoints().limit(MAX_USER_NAME_LENGTH).toArray();
        return new String(codePoints, 0, codePoints.length).strip();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.strip();
            }
        }
        throw new IllegalArgumentException("No non-blank value");
    }
}
