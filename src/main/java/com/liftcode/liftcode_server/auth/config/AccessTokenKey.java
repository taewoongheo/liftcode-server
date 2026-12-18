package com.liftcode.liftcode_server.auth.config;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * The P-256 key pair that signs access tokens with ES256. The server keeps the private key; the public key is
 * published in the JWK set, so that another service, such as the exercise asset worker, can check an access token
 * without being able to sign one. The key ID is the key's thumbprint, so a new key gets a new ID.
 */
public final class AccessTokenKey {

    private final ECKey key;

    private AccessTokenKey(ECKey key) {
        this.key = key;
    }

    /**
     * Reads the key pair and checks that its halves belong together, so that a server with mismatched keys fails
     * to start instead of issuing tokens that no one can check.
     *
     * @param privateKey a PKCS#8 private key, as PEM or as its Base64 body
     * @param publicKey  the matching X.509 public key, as PEM or as its Base64 body
     */
    static AccessTokenKey of(String privateKey, String publicKey) {
        ECPrivateKey ecPrivateKey = parse(privateKey, "private-key",
                (factory, der) -> (ECPrivateKey) factory.generatePrivate(new PKCS8EncodedKeySpec(der)));
        ECPublicKey ecPublicKey = parse(publicKey, "public-key",
                (factory, der) -> (ECPublicKey) factory.generatePublic(new X509EncodedKeySpec(der)));
        requirePair(ecPrivateKey, ecPublicKey);
        try {
            ECKey key = new ECKey.Builder(Curve.P_256, ecPublicKey)
                    .privateKey(ecPrivateKey)
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.ES256)
                    .keyIDFromThumbprint()
                    .build();
            return new AccessTokenKey(key);
        } catch (JOSEException | IllegalStateException e) {
            throw new IllegalStateException("liftcode.auth.access-token keys must be a P-256 key pair");
        }
    }

    /** The key with its private half, for signing. */
    ECKey signingKey() {
        return key;
    }

    /** The JWK set with only the public key, safe to publish. */
    public JWKSet publicJwkSet() {
        return new JWKSet(key.toPublicJWK());
    }

    private static void requirePair(ECPrivateKey privateKey, ECPublicKey publicKey) {
        try {
            JWSObject probe = new JWSObject(new JWSHeader(JWSAlgorithm.ES256), new Payload("probe"));
            probe.sign(new ECDSASigner(privateKey));
            if (probe.verify(new ECDSAVerifier(publicKey))) {
                return;
            }
        } catch (JOSEException e) {
            // A key on another curve cannot sign or check ES256; reported below.
        }
        throw new IllegalStateException(
                "liftcode.auth.access-token.public-key must be the P-256 public key of access-token.private-key");
    }

    private interface KeyReader<K> {
        K read(KeyFactory factory, byte[] der) throws GeneralSecurityException;
    }

    /** Accepts PEM with real line breaks or with {@code \n} in their place, or the Base64 body alone. */
    private static <K> K parse(String pem, String property, KeyReader<K> reader) {
        String base64 = pem.replace("\\n", "").replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        try {
            return reader.read(KeyFactory.getInstance("EC"), Base64.getDecoder().decode(base64));
        } catch (IllegalArgumentException | ClassCastException | GeneralSecurityException e) {
            // The cause is left out because its message can contain part of the key.
            throw new IllegalStateException("liftcode.auth.access-token." + property + " is not an EC key");
        }
    }
}
