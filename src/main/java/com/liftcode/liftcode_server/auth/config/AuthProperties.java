package com.liftcode.liftcode_server.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Settings for signing in and for the tokens the server issues. The client IDs are in
 * {@code application.properties}; set {@code liftcode.auth.access-token.private-key} and {@code public-key} in
 * {@code .env}. The server does not start without them.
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
        if (accessToken == null || accessToken.privateKey() == null || accessToken.publicKey() == null) {
            throw new IllegalStateException(
                    "Set liftcode.auth.access-token.private-key and liftcode.auth.access-token.public-key");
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
     * @param privateKey the P-256 private key that signs access tokens with ES256, as a PKCS#8 PEM or its Base64 body
     * @param publicKey  its public key, as an X.509 PEM or its Base64 body. The server publishes it at
     *                   {@code /.well-known/jwks.json}.
     * @param ttl        how long an access token is valid. A sign-out takes effect for issued access tokens only
     *                   after this time.
     */
    public record AccessToken(String privateKey, String publicKey, @DefaultValue("15m") Duration ttl) {}
}
