package com.liftcode.liftcode_server.auth.service;

import com.liftcode.liftcode_server.exception.UnauthenticatedException;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Checks an ID token with the provider's public keys instead of asking the provider about each token. A token
 * passes when the provider signed it, it has not expired, and its {@code aud} is one of LiftCode's client IDs.
 * The audience check rejects a valid token that the provider issued to another app, which that app could
 * otherwise replay to sign in as its user.
 */
final class IdTokenVerifier {

    private final String provider;
    private final JwtDecoder decoder;

    /**
     * @param provider the provider's name in error messages
     * @param decoder  decodes tokens with the provider's keys; its validator is replaced
     */
    IdTokenVerifier(String provider, NimbusJwtDecoder decoder, Set<String> issuers, List<String> clientIds) {
        decoder.setJwtValidator(validator(Set.copyOf(issuers), List.copyOf(clientIds)));
        this.provider = provider;
        this.decoder = decoder;
    }

    /** Returns the verified token. Its subject is not blank. */
    Jwt verify(String idToken) {
        Jwt jwt;
        try {
            jwt = decoder.decode(idToken);
        } catch (JwtException e) {
            throw new UnauthenticatedException("Invalid " + provider + " ID token", e);
        }
        if (jwt.getSubject() == null || jwt.getSubject().isBlank()) {
            throw new UnauthenticatedException(provider + " ID token has no subject");
        }
        return jwt;
    }

    private static OAuth2TokenValidator<Jwt> validator(Set<String> issuers, List<String> clientIds) {
        JwtTimestampValidator timestamps = new JwtTimestampValidator();
        timestamps.setAllowEmptyExpiryClaim(false);
        OAuth2TokenValidator<Jwt> issuer = new JwtClaimValidator<>(
                JwtClaimNames.ISS, iss -> iss != null && issuers.contains(iss.toString()));
        OAuth2TokenValidator<Jwt> audience = new JwtClaimValidator<List<String>>(
                JwtClaimNames.AUD, aud -> aud != null && aud.stream().filter(Objects::nonNull).anyMatch(clientIds::contains));
        return new DelegatingOAuth2TokenValidator<>(JwtTypeValidator.jwt(), timestamps, issuer, audience);
    }
}
