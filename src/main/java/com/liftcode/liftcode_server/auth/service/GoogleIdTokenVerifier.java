package com.liftcode.liftcode_server.auth.service;

import com.liftcode.liftcode_server.auth.config.AuthProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Verifies a Google ID token the app received from Google Sign-In. Google's keys are fetched and cached.
 */
@Component
public class GoogleIdTokenVerifier {

    private static final String GOOGLE_JWK_SET_URI = "https://www.googleapis.com/oauth2/v3/certs";
    /** Google issues ID tokens with either form of its issuer. */
    private static final Set<String> GOOGLE_ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

    private final IdTokenVerifier verifier;

    @Autowired
    public GoogleIdTokenVerifier(AuthProperties properties) {
        this(NimbusJwtDecoder.withJwkSetUri(GOOGLE_JWK_SET_URI).build(), properties.google().clientIds());
    }

    /**
     * Verifies tokens with the keys of {@code decoder}, which tests build from their own key pair.
     */
    public GoogleIdTokenVerifier(NimbusJwtDecoder decoder, List<String> clientIds) {
        this.verifier = new IdTokenVerifier("Google", decoder, GOOGLE_ISSUERS, clientIds);
    }

    public GoogleAccount verify(String idToken) {
        Jwt jwt = verifier.verify(idToken);
        return new GoogleAccount(jwt.getSubject(), jwt.getClaimAsString("name"), jwt.getClaimAsString("email"));
    }
}
