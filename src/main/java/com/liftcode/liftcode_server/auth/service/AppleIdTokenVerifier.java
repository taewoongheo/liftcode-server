package com.liftcode.liftcode_server.auth.service;

import com.liftcode.liftcode_server.auth.config.AuthProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Verifies an Apple identity token the app received from Sign in with Apple. Apple's keys are fetched and cached.
 */
@Component
public class AppleIdTokenVerifier {

    private static final String APPLE_JWK_SET_URI = "https://appleid.apple.com/auth/keys";
    private static final Set<String> APPLE_ISSUERS = Set.of("https://appleid.apple.com");

    private final IdTokenVerifier verifier;

    @Autowired
    public AppleIdTokenVerifier(AuthProperties properties) {
        this(NimbusJwtDecoder.withJwkSetUri(APPLE_JWK_SET_URI).build(), properties.apple().clientIds());
    }

    /**
     * Verifies tokens with the keys of {@code decoder}, which tests build from their own key pair.
     */
    public AppleIdTokenVerifier(NimbusJwtDecoder decoder, List<String> clientIds) {
        this.verifier = new IdTokenVerifier("Apple", decoder, APPLE_ISSUERS, clientIds);
    }

    /**
     * Returns the Apple account ID ({@code sub}), which is the same on every device of the user. The token does
     * not carry the user's name.
     */
    public String verify(String identityToken) {
        return verifier.verify(identityToken).getSubject();
    }
}
