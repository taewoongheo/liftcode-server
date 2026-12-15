package com.liftcode.liftcode_server.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * Settings for signing in and for the tokens the server issues. The client IDs are in
 * {@code application.properties}; set {@code liftcode.auth.access-token.secret} in {@code .env}. The server does
 * not start without them.
 *
 * @param google      the Google OAuth clients whose ID tokens the server accepts
 * @param apple       the apps whose Apple identity tokens the server accepts
 * @param accessToken the key and lifetime of the access tokens the server signs
 */
@ConfigurationProperties("liftcode.auth")
public record AuthProperties(Google google, Apple apple, AccessToken accessToken) {

    public AuthProperties {
        if (google == null || google.clientIds() == null || google.clientIds().isEmpty()) {
            throw new IllegalStateException("Set liftcode.auth.google.client-ids");
        }
        if (apple == null || apple.clientIds() == null || apple.clientIds().isEmpty()) {
            throw new IllegalStateException("Set liftcode.auth.apple.client-ids");
        }
        if (accessToken == null || accessToken.secret() == null) {
            throw new IllegalStateException("Set liftcode.auth.access-token.secret");
        }
    }

    /**
     * @param clientIds the client IDs a Google ID token's {@code aud} must contain one of. A token Google issued
     *                  to another app carries that app's client ID and is rejected.
     */
    public record Google(List<String> clientIds) {}

    /**
     * @param clientIds the bundle IDs of the app. Apple uses the bundle ID as the {@code aud} of an identity token
     *                  issued to a native app.
     */
    public record Apple(List<String> clientIds) {}

    /**
     * @param secret the HMAC key for HS256, at least 32 bytes in UTF-8
     * @param ttl    how long an access token is valid. A sign-out takes effect for issued access tokens only
     *               after this time.
     */
    public record AccessToken(String secret, @DefaultValue("15m") Duration ttl) {

        private static final int MIN_SECRET_BYTES = 32;

        public AccessToken {
            if (secret != null && secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
                throw new IllegalStateException(
                        "liftcode.auth.access-token.secret must be at least " + MIN_SECRET_BYTES + " bytes");
            }
        }
    }
}
