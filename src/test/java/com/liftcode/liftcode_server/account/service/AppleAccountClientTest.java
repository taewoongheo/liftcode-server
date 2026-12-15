package com.liftcode.liftcode_server.account.service;

import com.liftcode.liftcode_server.account.config.AccountDeletionProperties;
import com.liftcode.liftcode_server.auth.AppleIdTokens;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exception.ServiceUnavailableException;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AppleAccountClientTest {

    private static final KeyPair KEYS = ecKeyPair();

    private final RestClient.Builder restClientBuilder = RestClient.builder();
    private final MockRestServiceServer apple = MockRestServiceServer.bindTo(restClientBuilder).build();
    private final AppleAccountClient client = client(pem("\n"));

    @Test
    @DisplayName("인증 코드를 refresh token 으로 바꾸고 Apple 계정 ID 를 함께 돌려준다")
    void exchangeCode() {
        apple.expect(requestTo("https://appleid.apple.com/auth/token"))
                .andExpect(method(POST))
                .andExpect(form(form -> {
                    assertThat(form).containsEntry("grant_type", "authorization_code")
                            .containsEntry("code", "code-1")
                            .containsEntry("client_id", "com.liftcode.test");
                    assertClientSecret(form.get("client_secret"));
                }))
                .andRespond(withSuccess("""
                        {"access_token": "a", "token_type": "Bearer", "expires_in": 3600,
                         "refresh_token": "apple-refresh", "id_token": "%s"}
                        """.formatted(AppleIdTokens.sign("apple-sub-1")), MediaType.APPLICATION_JSON));

        assertThat(client.exchange("code-1")).isEqualTo(new AppleAuthorization("apple-sub-1", "apple-refresh"));
        apple.verify();
    }

    @Test
    @DisplayName("이미 썼거나 만료된 인증 코드는 클라이언트의 잘못된 요청이다")
    void rejectUsedCode() {
        apple.expect(requestTo("https://appleid.apple.com/auth/token")).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body("{\"error\": \"invalid_grant\"}"));

        assertThatThrownBy(() -> client.exchange("used")).isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("Apple 이 서버의 키를 거부하면 클라이언트 잘못으로 돌리지 않는다")
    void reportRejectedKeyAsUnavailable() {
        apple.expect(requestTo("https://appleid.apple.com/auth/token")).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body("{\"error\": \"invalid_client\"}"));

        assertThatThrownBy(() -> client.exchange("code-1")).isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    @DisplayName("Apple 서버 오류는 일시적인 오류로 알린다")
    void reportAppleOutage() {
        apple.expect(requestTo("https://appleid.apple.com/auth/token")).andRespond(withServerError());

        assertThatThrownBy(() -> client.exchange("code-1")).isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    @DisplayName("refresh token 을 폐기한다")
    void revoke() {
        apple.expect(requestTo("https://appleid.apple.com/auth/revoke"))
                .andExpect(method(POST))
                .andExpect(form(form -> {
                    assertThat(form).containsEntry("token", "apple-refresh")
                            .containsEntry("token_type_hint", "refresh_token")
                            .containsEntry("client_id", "com.liftcode.test");
                    assertClientSecret(form.get("client_secret"));
                }))
                .andRespond(withSuccess());

        client.revoke("apple-refresh");
        apple.verify();
    }

    @Test
    @DisplayName("Apple 이 폐기를 확인해 주지 않으면 예외를 던진다")
    void throwWhenRevokeFails() {
        apple.expect(requestTo("https://appleid.apple.com/auth/revoke")).andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> client.revoke("apple-refresh")).isInstanceOf(RestClientException.class);
    }

    @Test
    @DisplayName("private key 는 줄바꿈이 \\n 문자로 적혀 있어도 읽는다")
    void acceptEscapedLineBreaksInKey() {
        assertThatCode(() -> client(pem("\\n"))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("private key 형식이 틀리면 시작할 때 실패하고, 메시지에 키를 남기지 않는다")
    void rejectMalformedKey() {
        assertThatThrownBy(() -> client("not-a-key"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("not-a-key")
                .hasNoCause();
    }

    @Test
    @DisplayName("Apple 키 설정을 일부만 채우면 시작할 때 실패한다")
    void rejectPartialConfiguration() {
        assertThatThrownBy(() -> new AccountDeletionProperties.Apple("com.liftcode.test", "TEAM", null, null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Apple 키가 없으면 요청을 보내지 않고 실패한다")
    void failWithoutKey() {
        AppleAccountClient unconfigured = new AppleAccountClient(restClientBuilder.build(), AppleIdTokens.verifier(),
                new AccountDeletionProperties(new AccountDeletionProperties.Apple("com.liftcode.test", null, null, null),
                        new AccountDeletionProperties.RevenueCat(null)));

        assertThatThrownBy(() -> unconfigured.exchange("code-1")).isInstanceOf(ServiceUnavailableException.class);
    }

    private AppleAccountClient client(String privateKey) {
        return new AppleAccountClient(restClientBuilder.build(), AppleIdTokens.verifier(),
                new AccountDeletionProperties(
                        new AccountDeletionProperties.Apple("com.liftcode.test", "TEAM", "KEY", privateKey),
                        new AccountDeletionProperties.RevenueCat(null)));
    }

    private static void assertClientSecret(String clientSecret) throws Exception {
        SignedJWT jwt = SignedJWT.parse(clientSecret);
        assertThat(jwt.verify(new ECDSAVerifier((ECPublicKey) KEYS.getPublic()))).isTrue();
        assertThat(jwt.getHeader().getKeyID()).isEqualTo("KEY");
        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("TEAM");
        assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo("com.liftcode.test");
        assertThat(jwt.getJWTClaimsSet().getAudience()).containsExactly("https://appleid.apple.com");
        assertThat(jwt.getJWTClaimsSet().getExpirationTime()).isInTheFuture();
    }

    private static RequestMatcher form(FormAssertion assertion) {
        return request -> {
            String body = ((MockClientHttpRequest) request).getBodyAsString();
            Map<String, String> form = UriComponentsBuilder.newInstance().query(body).build()
                    .getQueryParams().toSingleValueMap();
            form.replaceAll((name, value) -> URLDecoder.decode(value, StandardCharsets.UTF_8));
            try {
                assertion.check(form);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        };
    }

    private static String pem(String lineBreak) {
        String base64 = Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(KEYS.getPrivate().getEncoded());
        return ("-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----\n").replace("\n", lineBreak);
    }

    private static KeyPair ecKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private interface FormAssertion {
        void check(Map<String, String> form) throws Exception;
    }
}
