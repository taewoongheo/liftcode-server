package com.liftcode.liftcode_server.auth;

import com.liftcode.liftcode_server.auth.service.GoogleIdTokenVerifier;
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
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Consumer;

/**
 * Signs Google-shaped ID tokens with a test key pair that stands in for Google's keys.
 */
public final class GoogleIdTokens {

    /** Matches {@code liftcode.auth.google.client-ids} in the test properties. */
    public static final String CLIENT_ID = "liftcode-test.apps.googleusercontent.com";
    public static final String OTHER_APP_CLIENT_ID = "other-app.apps.googleusercontent.com";

    public static final KeyPair GOOGLE_KEYS = rsaKeyPair();

    private GoogleIdTokens() {}

    /** A valid LiftCode token for {@code subject}, changed by {@code customizer}. */
    public static String sign(String subject, Consumer<JwtClaimsSet.Builder> customizer) {
        return signWith(GOOGLE_KEYS, subject, customizer);
    }

    public static String sign(String subject) {
        return sign(subject, claims -> {});
    }

    public static String signWith(KeyPair keys, String subject, Consumer<JwtClaimsSet.Builder> customizer) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer("https://accounts.google.com")
                .audience(List.of(CLIENT_ID))
                .subject(subject)
                .claim("name", "Tester")
                .claim("email", "tester@example.com")
                .issuedAt(now)
                .expiresAt(now.plus(1, ChronoUnit.HOURS));
        customizer.accept(claims);
        NimbusJwtEncoder encoder = NimbusJwtEncoder
                .withKeyPair((RSAPublicKey) keys.getPublic(), (RSAPrivateKey) keys.getPrivate())
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).type("JWT").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    public static GoogleIdTokenVerifier verifier() {
        return new GoogleIdTokenVerifier(
                NimbusJwtDecoder.withPublicKey((RSAPublicKey) GOOGLE_KEYS.getPublic()).build(), List.of(CLIENT_ID));
    }

    public static KeyPair rsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Replaces the verifier that fetches Google's keys with one that trusts the test key pair. */
    @TestConfiguration
    public static class Config {

        @Bean
        @Primary
        public GoogleIdTokenVerifier testGoogleIdTokenVerifier() {
            return verifier();
        }
    }
}
