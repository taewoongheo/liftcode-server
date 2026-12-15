package com.liftcode.liftcode_server.account.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.stream.Stream;

import static org.springframework.util.StringUtils.hasText;

/**
 * Keys for the outside services that also hold data about a user. Set them in {@code .env}. The server starts
 * without them, but then refuses to delete an account that needs the missing one.
 */
@ConfigurationProperties("liftcode.account-deletion")
public record AccountDeletionProperties(@DefaultValue Apple apple, @DefaultValue RevenueCat revenueCat) {

    /**
     * @param clientId   the bundle ID of the app that requests the authorization code. Apple rejects a code
     *                   requested by an app with another bundle ID.
     * @param teamId     the Apple Developer team ID
     * @param keyId      the ID of the Sign in with Apple key
     * @param privateKey the contents of that key's {@code .p8} file
     */
    public record Apple(String clientId, String teamId, String keyId, String privateKey) {

        public Apple {
            long keyValues = Stream.of(teamId, keyId, privateKey).filter(value -> hasText(value)).count();
            if (keyValues != 0 && (keyValues != 3 || !hasText(clientId))) {
                throw new IllegalStateException("Set all of liftcode.account-deletion.apple.client-id, team-id, "
                        + "key-id, and private-key, or none of the last three");
            }
        }

        public boolean isConfigured() {
            return hasText(privateKey);
        }
    }

    /**
     * @param secretKey a RevenueCat secret API key, not the public SDK key in the app
     */
    public record RevenueCat(String secretKey) {

        public boolean isConfigured() {
            return hasText(secretKey);
        }
    }
}
