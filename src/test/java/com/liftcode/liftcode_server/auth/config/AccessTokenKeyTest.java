package com.liftcode.liftcode_server.auth.config;

import com.nimbusds.jose.jwk.ECKey;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessTokenKeyTest {

    @Test
    @DisplayName("공개 키만 공개하고, 키 ID 와 ES256 을 함께 알린다")
    void publishOnlyThePublicKey() throws Exception {
        KeyPair pair = keyPair("secp256r1");

        ECKey published = (ECKey) AccessTokenKey.of(base64(pair.getPrivate().getEncoded()), base64(pair.getPublic().getEncoded()))
                .publicJwkSet().getKeys().getFirst();

        assertThat(published.isPrivate()).isFalse();
        assertThat(published.toJSONObject()).doesNotContainKey("d");
        assertThat(published.getKeyID()).isNotBlank();
        assertThat(published.getAlgorithm().getName()).isEqualTo("ES256");
    }

    @Test
    @DisplayName("줄바꿈이 \\n 으로 적힌 PEM 도 읽는다")
    void readPemWithEscapedLineBreaks() throws Exception {
        KeyPair pair = keyPair("secp256r1");
        String privatePem = "-----BEGIN PRIVATE KEY-----\\n" + base64(pair.getPrivate().getEncoded()) + "\\n-----END PRIVATE KEY-----";
        String publicPem = "-----BEGIN PUBLIC KEY-----\n" + base64(pair.getPublic().getEncoded()) + "\n-----END PUBLIC KEY-----";

        assertThat(AccessTokenKey.of(privatePem, publicPem).publicJwkSet().getKeys()).hasSize(1);
    }

    @Test
    @DisplayName("공개 키가 개인 키의 짝이 아니면 서버가 뜨지 않는다")
    void rejectMismatchedKeys() throws Exception {
        KeyPair pair = keyPair("secp256r1");
        KeyPair other = keyPair("secp256r1");

        assertThatThrownBy(() -> AccessTokenKey.of(base64(pair.getPrivate().getEncoded()), base64(other.getPublic().getEncoded())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must be the P-256 public key of access-token.private-key");
    }

    @Test
    @DisplayName("P-256 이 아닌 키나 EC 키가 아닌 값이면 서버가 뜨지 않는다")
    void rejectOtherKeys() throws Exception {
        KeyPair p384 = keyPair("secp384r1");
        KeyPair p256 = keyPair("secp256r1");

        assertThatThrownBy(() -> AccessTokenKey.of(base64(p384.getPrivate().getEncoded()), base64(p384.getPublic().getEncoded())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("P-256");
        assertThatThrownBy(() -> AccessTokenKey.of("not a key", base64(p256.getPublic().getEncoded())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("private-key is not an EC key");
    }

    private static KeyPair keyPair(String curve) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec(curve));
        return generator.generateKeyPair();
    }

    private static String base64(byte[] der) {
        return Base64.getEncoder().encodeToString(der);
    }
}
