package com.liftcode.liftcode_server.account.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.liftcode.liftcode_server.account.config.AccountDeletionProperties;
import com.liftcode.liftcode_server.auth.service.AppleIdTokenVerifier;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exception.ServiceUnavailableException;
import com.liftcode.liftcode_server.exception.UnauthenticatedException;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

/**
 * Disconnects LiftCode from a user's Apple account. Apple requires this when an account that signs in with Apple
 * is deleted.
 */
@Component
public class AppleAccountClient {

    private static final String APPLE = "https://appleid.apple.com";
    private static final Duration CLIENT_SECRET_TTL = Duration.ofMinutes(5);

    private final RestClient restClient;
    private final AppleIdTokenVerifier idTokenVerifier;
    private final AccountDeletionProperties.Apple properties;
    /** Null when the Apple key is not configured. */
    private final ECPrivateKey privateKey;

    public AppleAccountClient(
            RestClient restClient, AppleIdTokenVerifier idTokenVerifier, AccountDeletionProperties properties) {
        this.restClient = restClient;
        this.idTokenVerifier = idTokenVerifier;
        this.properties = properties.apple();
        this.privateKey = this.properties.isConfigured() ? parsePrivateKey(this.properties.privateKey()) : null;
    }

    /**
     * Exchanges an authorization code, which works once and for five minutes, for a refresh token.
     *
     * @throws InvalidRequestException     when the code is wrong, used, or expired
     * @throws ServiceUnavailableException when Apple cannot answer or rejects LiftCode's key
     */
    public AppleAuthorization exchange(String authorizationCode) {
        MultiValueMap<String, String> form = clientForm();
        form.add("grant_type", "authorization_code");
        form.add("code", authorizationCode);

        TokenResponse tokens;
        try {
            tokens = restClient.post().uri(APPLE + "/auth/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(TokenResponse.class);
        } catch (HttpClientErrorException.BadRequest e) {
            if (e.getResponseBodyAsString().contains("invalid_grant")) {
                throw new InvalidRequestException("Invalid or expired Apple authorization code", e);
            }
            throw new ServiceUnavailableException("Apple rejected the authorization code request", e);
        } catch (RestClientException e) {
            throw new ServiceUnavailableException("Apple did not exchange the authorization code", e);
        }
        if (tokens == null || tokens.idToken() == null || tokens.refreshToken() == null) {
            throw new ServiceUnavailableException("Apple returned no tokens for the authorization code");
        }
        try {
            return new AppleAuthorization(idTokenVerifier.verify(tokens.idToken()), tokens.refreshToken());
        } catch (UnauthenticatedException e) {
            throw new ServiceUnavailableException("Could not verify the ID token from Apple", e);
        }
    }

    /** Throws when Apple does not confirm. Apple also confirms a token that was revoked before. */
    public void revoke(String refreshToken) {
        MultiValueMap<String, String> form = clientForm();
        form.add("token", refreshToken);
        form.add("token_type_hint", "refresh_token");
        restClient.post().uri(APPLE + "/auth/revoke")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .toBodilessEntity();
    }

    private MultiValueMap<String, String> clientForm() {
        if (privateKey == null) {
            throw new ServiceUnavailableException("Account deletion needs liftcode.account-deletion.apple");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", properties.clientId());
        form.add("client_secret", clientSecret());
        return form;
    }

    /** Apple's client secret is a short-lived JWT signed with the developer's key. */
    private String clientSecret() {
        Instant now = Instant.now();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(properties.keyId()).build(),
                new JWTClaimsSet.Builder()
                        .issuer(properties.teamId())
                        .subject(properties.clientId())
                        .audience(APPLE)
                        .issueTime(Date.from(now))
                        .expirationTime(Date.from(now.plus(CLIENT_SECRET_TTL)))
                        .build());
        try {
            jwt.sign(new ECDSASigner(privateKey));
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not sign the Apple client secret", e);
        }
        return jwt.serialize();
    }

    /** Accepts the {@code .p8} contents with real line breaks or with {@code \n} in their place. */
    private static ECPrivateKey parsePrivateKey(String pem) {
        String base64 = pem.replace("\\n", "").replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        try {
            byte[] key = Base64.getDecoder().decode(base64);
            return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(key));
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            // The cause is left out because its message can contain part of the key.
            throw new IllegalStateException("liftcode.account-deletion.apple.private-key is not a .p8 key");
        }
    }

    private record TokenResponse(
            @JsonProperty("id_token") String idToken,
            @JsonProperty("refresh_token") String refreshToken) {}
}
