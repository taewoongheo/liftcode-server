package com.liftcode.liftcode_server.auth.service;

import com.liftcode.liftcode_server.auth.AppleIdTokens;
import com.liftcode.liftcode_server.auth.GoogleIdTokens;
import com.liftcode.liftcode_server.exception.UnauthenticatedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;

import static com.liftcode.liftcode_server.auth.AppleIdTokens.OTHER_APP_BUNDLE_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AppleIdTokenVerifierTest {

    private final AppleIdTokenVerifier verifier = AppleIdTokens.verifier();

    @Test
    @DisplayName("Apple 이 LiftCode 에 발급한 유효한 토큰이면 계정 ID 를 돌려준다")
    void acceptValidToken() {
        assertThat(verifier.verify(AppleIdTokens.sign("apple-sub-1"))).isEqualTo("apple-sub-1");
    }

    @Test
    @DisplayName("테스트 토큰은 Apple 토큰처럼 typ 헤더가 없다")
    void testTokenHasNoTypeHeader() {
        String header = AppleIdTokens.sign("apple-sub-1").split("\\.")[0];

        assertThat(new String(Base64.getUrlDecoder().decode(header), StandardCharsets.UTF_8)).doesNotContain("typ");
    }

    @Test
    @DisplayName("Apple 이 다른 앱에 발급한 토큰은 서명이 맞아도 거부한다")
    void rejectTokenIssuedToAnotherApp() {
        assertRejected(AppleIdTokens.sign("apple-sub-1", claims -> claims.audience(List.of(OTHER_APP_BUNDLE_ID))));
    }

    @Test
    @DisplayName("Apple 이 아닌 issuer 의 토큰은 거부한다")
    void rejectOtherIssuer() {
        assertRejected(AppleIdTokens.sign("apple-sub-1", claims -> claims.issuer("https://accounts.google.com")));
    }

    @Test
    @DisplayName("만료된 토큰은 거부한다")
    void rejectExpiredToken() {
        Instant now = Instant.now();

        assertRejected(AppleIdTokens.sign("apple-sub-1", claims -> claims
                .issuedAt(now.minus(2, ChronoUnit.HOURS))
                .expiresAt(now.minus(1, ChronoUnit.HOURS))));
    }

    @Test
    @DisplayName("Apple 키가 아닌 키로 서명한 토큰은 거부한다")
    void rejectTokenSignedWithAnotherKey() {
        assertRejected(AppleIdTokens.signWith(GoogleIdTokens.rsaKeyPair(), "apple-sub-1", claims -> {}));
    }

    private void assertRejected(String token) {
        assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(UnauthenticatedException.class);
    }
}
