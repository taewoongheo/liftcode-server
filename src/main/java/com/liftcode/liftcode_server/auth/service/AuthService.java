package com.liftcode.liftcode_server.auth.service;

import com.liftcode.liftcode_server.auth.domain.IdentityProvider;
import com.liftcode.liftcode_server.auth.domain.RefreshToken;
import com.liftcode.liftcode_server.auth.dto.TokenResponse;
import com.liftcode.liftcode_server.auth.repository.RefreshTokenRepository;
import com.liftcode.liftcode_server.exception.UnauthenticatedException;
import com.liftcode.liftcode_server.user.domain.User;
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
    private final AppleIdTokenVerifier appleIdTokenVerifier;
    private final UserIdentityService userIdentityService;
    private final AccessTokenIssuer accessTokenIssuer;
    private final RefreshTokenRepository refreshTokenRepository;

    /** Signs in with a Google ID token and returns new tokens for this device. */
    public TokenResponse loginWithGoogle(String idToken) {
        GoogleAccount account = googleIdTokenVerifier.verify(idToken);
        return login(IdentityProvider.GOOGLE, account.subject(), userName(account.name(), account.email()));
    }

    /**
     * Signs in with an Apple identity token and returns new tokens for this device.
     *
     * @param name the name the app received from Apple, or null. Used only when this sign-in creates the user.
     */
    public TokenResponse loginWithApple(String identityToken, String name) {
        String subject = appleIdTokenVerifier.verify(identityToken);
        return login(IdentityProvider.APPLE, subject, userName(name));
    }

    /**
     * The first sign-in of a provider account creates its user. Not transactional, so that a lookup after a
     * failed concurrent insert runs in a new transaction.
     */
    private TokenResponse login(IdentityProvider provider, String subject, String name) {
        User user;
        try {
            user = userIdentityService.findOrCreateUser(provider, subject, name);
        } catch (DataIntegrityViolationException e) {
            // A concurrent first sign-in of the same account created the user; read it.
            user = userIdentityService.findOrCreateUser(provider, subject, name);
        }
        String refreshToken = RefreshTokenValues.generate();
        refreshTokenRepository.save(new RefreshToken(user, RefreshTokenValues.hash(refreshToken)));
        return tokens(user, refreshToken);
    }

    /**
     * Returns a new access token for a signed-in device. The refresh token is not rotated, so the response
     * returns the same one.
     */
    @Transactional(readOnly = true)
    public TokenResponse refresh(String refreshToken) {
        User user = refreshTokenRepository.findUserByTokenHash(RefreshTokenValues.hash(refreshToken))
                .orElseThrow(() -> new UnauthenticatedException("Invalid refresh token"));
        return tokens(user, refreshToken);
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

    private TokenResponse tokens(User user, String refreshToken) {
        return new TokenResponse(user.getId(), user.getName(), accessTokenIssuer.issue(user.getId()), refreshToken);
    }

    /** Uses the first non-blank candidate, then a default, cut to the column length. */
    private static String userName(String... candidates) {
        String name = firstNonBlank(candidates);
        int[] codePoints = name.codePoints().limit(MAX_USER_NAME_LENGTH).toArray();
        return new String(codePoints, 0, codePoints.length).strip();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.strip();
            }
        }
        return DEFAULT_USER_NAME;
    }
}
