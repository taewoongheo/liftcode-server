package com.liftcode.liftcode_server.auth;

import com.liftcode.liftcode_server.auth.service.AppleIdTokenVerifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.security.KeyPair;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Consumer;

/**
 * Signs Apple-shaped identity tokens with a test key pair that stands in for Apple's keys. Like Apple's, they
 * have no {@code typ} header and no name.
 */
public final class AppleIdTokens {

    /** Matches {@code liftcode.auth.apple.client-ids} in the test properties. */
    public static final String BUNDLE_ID = "com.liftcode.test";
    public static final String OTHER_APP_BUNDLE_ID = "com.other.app";

    private static final KeyPair APPLE_KEYS = GoogleIdTokens.rsaKeyPair();

    private AppleIdTokens() {}

    /** A valid LiftCode token for {@code subject}, changed by {@code customizer}. */
    public static String sign(String subject, Consumer<JwtClaimsSet.Builder> customizer) {
        return signWith(APPLE_KEYS, subject, customizer);
    }

    public static String sign(String subject) {
        return sign(subject, claims -> {});
    }

    public static String signWith(KeyPair keys, String subject, Consumer<JwtClaimsSet.Builder> customizer) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer("https://appleid.apple.com")
                .audience(List.of(BUNDLE_ID))
                .subject(subject)
                .claim("email", "x7f2@privaterelay.appleid.com")
                .issuedAt(now)
                .expiresAt(now.plus(1, ChronoUnit.HOURS));
        customizer.accept(claims);
        NimbusJwtEncoder encoder = NimbusJwtEncoder
                .withKeyPair((RSAPublicKey) keys.getPublic(), (RSAPrivateKey) keys.getPrivate())
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    public static AppleIdTokenVerifier verifier() {
        return new AppleIdTokenVerifier(
                NimbusJwtDecoder.withPublicKey((RSAPublicKey) APPLE_KEYS.getPublic()).build(), List.of(BUNDLE_ID));
    }

    /** Replaces the verifier that fetches Apple's keys with one that trusts the test key pair. */
    @TestConfiguration
    public static class Config {

        @Bean
        @Primary
        public AppleIdTokenVerifier testAppleIdTokenVerifier() {
            return verifier();
        }
    }
}
