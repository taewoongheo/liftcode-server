package com.liftcode.liftcode_server.auth.service;

import com.liftcode.liftcode_server.auth.GoogleIdTokens;
import com.liftcode.liftcode_server.exception.UnauthenticatedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtClaimNames;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static com.liftcode.liftcode_server.auth.GoogleIdTokens.CLIENT_ID;
import static com.liftcode.liftcode_server.auth.GoogleIdTokens.OTHER_APP_CLIENT_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GoogleIdTokenVerifierTest {

    private final GoogleIdTokenVerifier verifier = GoogleIdTokens.verifier();

    @Test
    @DisplayName("Google 이 LiftCode 에 발급한 유효한 토큰이면 계정 정보를 돌려준다")
    void acceptValidToken() {
        GoogleAccount account = verifier.verify(GoogleIdTokens.sign("google-sub-1"));

        assertThat(account).isEqualTo(new GoogleAccount("google-sub-1", "Tester", "tester@example.com"));
    }

    @Test
    @DisplayName("issuer 는 scheme 이 없는 accounts.google.com 도 받는다")
    void acceptIssuerWithoutScheme() {
        String token = GoogleIdTokens.sign("google-sub-1", claims -> claims.issuer("accounts.google.com"));

        assertThat(verifier.verify(token).subject()).isEqualTo("google-sub-1");
    }

    @Test
    @DisplayName("Google 이 다른 앱에 발급한 진짜 토큰은 서명이 맞아도 거부한다")
    void rejectTokenIssuedToAnotherApp() {
        // 다른 앱 운영자가 자기 앱에 로그인한 사용자의 토큰을 그대로 보내는 경우
        String token = GoogleIdTokens.sign("google-sub-1",
                claims -> claims.audience(List.of(OTHER_APP_CLIENT_ID)));

        assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    @DisplayName("aud 에 LiftCode client ID 가 포함되어 있으면 받는다")
    void acceptAudienceContainingClientId() {
        String token = GoogleIdTokens.sign("google-sub-1",
                claims -> claims.audience(List.of(OTHER_APP_CLIENT_ID, CLIENT_ID)));

        assertThat(verifier.verify(token).subject()).isEqualTo("google-sub-1");
    }

    @Test
    @DisplayName("Google 이 아닌 issuer 의 토큰은 거부한다")
    void rejectOtherIssuer() {
        String token = GoogleIdTokens.sign("google-sub-1", claims -> claims.issuer("https://evil.example.com"));

        assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    @DisplayName("만료된 토큰은 거부한다")
    void rejectExpiredToken() {
        Instant past = Instant.now().minus(2, ChronoUnit.HOURS);
        String token = GoogleIdTokens.sign("google-sub-1",
                claims -> claims.issuedAt(past.minus(1, ChronoUnit.HOURS)).expiresAt(past));

        assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    @DisplayName("exp 가 없는 토큰은 거부한다")
    void rejectTokenWithoutExpiry() {
        String token = GoogleIdTokens.sign("google-sub-1", claims -> claims.claims(c -> c.remove(JwtClaimNames.EXP)));

        assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    @DisplayName("Google 키가 아닌 키로 서명한 토큰은 거부한다")
    void rejectTokenSignedWithAnotherKey() {
        String token = GoogleIdTokens.signWith(GoogleIdTokens.rsaKeyPair(), "google-sub-1", claims -> {});

        assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    @DisplayName("payload 를 바꾼 토큰은 거부한다")
    void rejectTamperedToken() {
        String token = GoogleIdTokens.sign("google-sub-1");
        String otherPayload = GoogleIdTokens.sign("google-sub-2").split("\\.")[1];
        String[] parts = token.split("\\.");
        String tampered = parts[0] + "." + otherPayload + "." + parts[2];

        assertThatThrownBy(() -> verifier.verify(tampered)).isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    @DisplayName("JWT 형식이 아니면 거부한다")
    void rejectMalformedToken() {
        assertThatThrownBy(() -> verifier.verify("not-a-jwt")).isInstanceOf(UnauthenticatedException.class);
    }
}
