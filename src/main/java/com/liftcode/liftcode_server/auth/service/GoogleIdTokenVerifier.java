package com.liftcode.liftcode_server.auth.service;

import com.liftcode.liftcode_server.auth.config.AuthProperties;
import com.liftcode.liftcode_server.exception.UnauthenticatedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Verifies a Google ID token the app received from Google Sign-In. The server checks the token itself with
 * Google's public keys instead of asking Google about each token. The keys are fetched from Google and cached.
 * A token passes when Google signed it, it has not expired, and its {@code aud} is one of LiftCode's client IDs.
 * The audience check rejects a valid token that Google issued to another app, which that app could otherwise
 * replay to sign in as its user.
 */
@Component
public class GoogleIdTokenVerifier {

    private static final String GOOGLE_JWK_SET_URI = "https://www.googleapis.com/oauth2/v3/certs";
    /** Google issues ID tokens with either form of its issuer. */
    private static final Set<String> GOOGLE_ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

    private final JwtDecoder decoder;

    @Autowired
    public GoogleIdTokenVerifier(AuthProperties properties) {
        this(NimbusJwtDecoder.withJwkSetUri(GOOGLE_JWK_SET_URI).build(), properties.google().clientIds());
    }

    /**
     * Verifies tokens with the keys of {@code decoder}, which tests build from their own key pair.
     */
    public GoogleIdTokenVerifier(NimbusJwtDecoder decoder, List<String> clientIds) {
        decoder.setJwtValidator(validator(List.copyOf(clientIds)));
        this.decoder = decoder;
    }

    public GoogleAccount verify(String idToken) {
        Jwt jwt;
        try {
            jwt = decoder.decode(idToken);
        } catch (JwtException e) {
            throw new UnauthenticatedException("Invalid Google ID token", e);
        }
        if (jwt.getSubject() == null || jwt.getSubject().isBlank()) {
            throw new UnauthenticatedException("Google ID token has no subject");
        }
        return new GoogleAccount(jwt.getSubject(), jwt.getClaimAsString("name"), jwt.getClaimAsString("email"));
    }

    private static OAuth2TokenValidator<Jwt> validator(List<String> clientIds) {
        JwtTimestampValidator timestamps = new JwtTimestampValidator();
        timestamps.setAllowEmptyExpiryClaim(false);
        OAuth2TokenValidator<Jwt> issuer = new JwtClaimValidator<>(
                JwtClaimNames.ISS, iss -> iss != null && GOOGLE_ISSUERS.contains(iss.toString()));
        OAuth2TokenValidator<Jwt> audience = new JwtClaimValidator<List<String>>(
                JwtClaimNames.AUD, aud -> aud != null && aud.stream().filter(Objects::nonNull).anyMatch(clientIds::contains));
        return new DelegatingOAuth2TokenValidator<>(JwtTypeValidator.jwt(), timestamps, issuer, audience);
    }
}
