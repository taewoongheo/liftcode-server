package com.liftcode.liftcode_server.auth.controller;

import com.jayway.jsonpath.JsonPath;
import com.liftcode.liftcode_server.auth.AppleIdTokens;
import com.liftcode.liftcode_server.auth.GoogleIdTokens;
import com.liftcode.liftcode_server.auth.domain.IdentityProvider;
import com.liftcode.liftcode_server.auth.repository.RefreshTokenRepository;
import com.liftcode.liftcode_server.auth.repository.UserIdentityRepository;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.liftcode.liftcode_server.auth.GoogleIdTokens.OTHER_APP_CLIENT_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
@Import({GoogleIdTokens.Config.class, AppleIdTokens.Config.class})
class AuthControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserIdentityRepository userIdentityRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("처음 Google 로그인하면 사용자와 Google 계정 연결을 만들고 토큰을 발급한다")
    void createUserOnFirstGoogleLogin() throws Exception {
        long usersBefore = userRepository.count();

        Tokens tokens = loginWithGoogle("google-sub-1");

        assertThat(userRepository.count()).isEqualTo(usersBefore + 1);
        assertThat(userRepository.findById(tokens.userId()).orElseThrow().getName()).isEqualTo("Tester");
        assertThat(userIdentityRepository.findByProviderAndProviderSubject(IdentityProvider.GOOGLE, "google-sub-1"))
                .hasValueSatisfying(identity -> assertThat(identity.getUser().getId()).isEqualTo(tokens.userId()));
        assertThat(tokens.accessToken()).isNotBlank();
        assertThat(tokens.refreshToken()).isNotBlank();
    }

    @Test
    @DisplayName("DB 에는 refresh token 원문이 아니라 해시만 저장한다")
    void storeOnlyRefreshTokenHash() throws Exception {
        Tokens tokens = loginWithGoogle("google-sub-1");

        assertThat(refreshTokenRepository.findAll())
                .extracting(token -> token.getTokenHash())
                .doesNotContain(tokens.refreshToken())
                .allSatisfy(hash -> assertThat(hash).hasSize(64));
    }

    @Test
    @DisplayName("같은 Google 계정으로 다시 로그인하면 같은 사용자에게 새 refresh token 을 발급한다")
    void reuseUserOnSecondGoogleLogin() throws Exception {
        Tokens phone = loginWithGoogle("google-sub-1");
        long usersAfterFirstLogin = userRepository.count();

        Tokens tablet = loginWithGoogle("google-sub-1");

        assertThat(tablet.userId()).isEqualTo(phone.userId());
        assertThat(tablet.refreshToken()).isNotEqualTo(phone.refreshToken());
        assertThat(userRepository.count()).isEqualTo(usersAfterFirstLogin);
    }

    @Test
    @DisplayName("다른 Google 계정이면 다른 사용자가 된다")
    void separateUsersForDifferentGoogleAccounts() throws Exception {
        Tokens first = loginWithGoogle("google-sub-1");
        Tokens second = loginWithGoogle("google-sub-2");

        assertThat(second.userId()).isNotEqualTo(first.userId());
    }

    @Test
    @DisplayName("Google 이 다른 앱에 발급한 토큰으로 로그인하면 401 로 응답하고 사용자를 만들지 않는다")
    void rejectGoogleTokenIssuedToAnotherApp() throws Exception {
        long usersBefore = userRepository.count();
        String idToken = GoogleIdTokens.sign("google-sub-1", claims -> claims.audience(List.of(OTHER_APP_CLIENT_ID)));

        postJson("/auth/google", "{\"idToken\": \"%s\"}".formatted(idToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.message").value("Invalid Google ID token"));

        assertThat(userRepository.count()).isEqualTo(usersBefore);
    }

    @Test
    @DisplayName("idToken 이 없으면 400 으로 응답한다")
    void rejectMissingIdToken() throws Exception {
        postJson("/auth/google", "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("Google 로그인 응답은 첫 로그인 때 저장한 이름을 돌려준다")
    void returnStoredNameOnGoogleLogin() throws Exception {
        loginWithGoogle("google-sub-1");
        String renamed = GoogleIdTokens.sign("google-sub-1", claims -> claims.claim("name", "Renamed"));

        Tokens second = tokens(postJson("/auth/google", "{\"idToken\": \"%s\"}".formatted(renamed))
                .andExpect(status().isOk()));

        assertThat(second.name()).isEqualTo("Tester");
    }

    @Test
    @DisplayName("처음 Apple 로그인하면 앱이 보낸 이름으로 사용자를 만들고 토큰을 발급한다")
    void createUserOnFirstAppleLogin() throws Exception {
        long usersBefore = userRepository.count();

        Tokens tokens = loginWithApple("apple-sub-1", "김리프트");

        assertThat(userRepository.count()).isEqualTo(usersBefore + 1);
        assertThat(tokens.name()).isEqualTo("김리프트");
        assertThat(userRepository.findById(tokens.userId()).orElseThrow().getName()).isEqualTo("김리프트");
        assertThat(userIdentityRepository.findByProviderAndProviderSubject(IdentityProvider.APPLE, "apple-sub-1"))
                .hasValueSatisfying(identity -> assertThat(identity.getUser().getId()).isEqualTo(tokens.userId()));
        pull(tokens.accessToken()).andExpect(status().isOk());
    }

    @Test
    @DisplayName("다른 기기에서 이름 없이 다시 Apple 로그인하면 같은 사용자와 저장된 이름을 돌려준다")
    void returnStoredNameOnSecondAppleLogin() throws Exception {
        Tokens phone = loginWithApple("apple-sub-1", "김리프트");

        Tokens tablet = loginWithApple("apple-sub-1", null);

        assertThat(tablet.userId()).isEqualTo(phone.userId());
        assertThat(tablet.name()).isEqualTo("김리프트");
        assertThat(tablet.refreshToken()).isNotEqualTo(phone.refreshToken());
    }

    @Test
    @DisplayName("첫 Apple 로그인에 이름이 없으면 기본 이름을 쓴다")
    void useDefaultNameWithoutAppleName() throws Exception {
        assertThat(loginWithApple("apple-sub-1", null).name()).isEqualTo("LiftCode account");
        assertThat(loginWithApple("apple-sub-2", "  ").name()).isEqualTo("LiftCode account");
    }

    @Test
    @DisplayName("Google 과 Apple 계정은 이메일과 sub 가 같아도 다른 사용자가 된다")
    void separateUsersForGoogleAndApple() throws Exception {
        Tokens google = loginWithGoogle("same-sub");
        String identityToken = AppleIdTokens.sign("same-sub", claims -> claims.claim("email", "tester@example.com"));

        Tokens apple = tokens(postJson("/auth/apple", "{\"identityToken\": \"%s\"}".formatted(identityToken))
                .andExpect(status().isOk()));

        assertThat(apple.userId()).isNotEqualTo(google.userId());
    }

    @Test
    @DisplayName("Google 토큰으로 Apple 로그인하거나 Apple 토큰으로 Google 로그인하면 401 로 응답한다")
    void rejectTokenOfTheOtherProvider() throws Exception {
        postJson("/auth/apple", "{\"identityToken\": \"%s\"}".formatted(GoogleIdTokens.sign("google-sub-1")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid Apple ID token"));
        postJson("/auth/google", "{\"idToken\": \"%s\"}".formatted(AppleIdTokens.sign("apple-sub-1")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("identityToken 이 없으면 400 으로 응답한다")
    void rejectMissingIdentityToken() throws Exception {
        postJson("/auth/apple", "{\"name\": \"김리프트\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("refresh 하면 같은 사용자의 새 access token 과 같은 refresh token 을 돌려준다")
    void refreshAccessToken() throws Exception {
        Tokens tokens = loginWithGoogle("google-sub-1");

        Tokens refreshed = refresh(tokens.refreshToken());

        assertThat(refreshed.userId()).isEqualTo(tokens.userId());
        assertThat(refreshed.name()).isEqualTo("Tester");
        assertThat(refreshed.refreshToken()).isEqualTo(tokens.refreshToken());
        pull(refreshed.accessToken()).andExpect(status().isOk());
    }

    @Test
    @DisplayName("모르는 refresh token 이면 401 로 응답한다")
    void rejectUnknownRefreshToken() throws Exception {
        postJson("/auth/refresh", "{\"refreshToken\": \"unknown\"}")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    @DisplayName("로그아웃한 기기의 refresh token 은 더 쓸 수 없고 다른 기기는 그대로 쓸 수 있다")
    void logoutOnlyThisDevice() throws Exception {
        Tokens phone = loginWithGoogle("google-sub-1");
        Tokens tablet = loginWithGoogle("google-sub-1");

        postJson("/auth/logout", "{\"refreshToken\": \"%s\"}".formatted(phone.refreshToken()))
                .andExpect(status().isNoContent());

        postJson("/auth/refresh", "{\"refreshToken\": \"%s\"}".formatted(phone.refreshToken()))
                .andExpect(status().isUnauthorized());
        postJson("/auth/refresh", "{\"refreshToken\": \"%s\"}".formatted(tablet.refreshToken()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("이미 지워진 refresh token 으로 로그아웃해도 204 로 응답한다")
    void logoutIsIdempotent() throws Exception {
        Tokens tokens = loginWithGoogle("google-sub-1");
        String body = "{\"refreshToken\": \"%s\"}".formatted(tokens.refreshToken());

        postJson("/auth/logout", body).andExpect(status().isNoContent());
        postJson("/auth/logout", body).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("모든 기기에서 로그아웃하면 그 사용자의 refresh token 이 모두 무효가 되고 다른 사용자는 영향이 없다")
    void logoutAllDevices() throws Exception {
        Tokens phone = loginWithGoogle("google-sub-1");
        Tokens tablet = loginWithGoogle("google-sub-1");
        Tokens otherUser = loginWithGoogle("google-sub-2");

        mockMvc.perform(post("/auth/logout-all").header("Authorization", "Bearer " + phone.accessToken()))
                .andExpect(status().isNoContent());

        postJson("/auth/refresh", "{\"refreshToken\": \"%s\"}".formatted(phone.refreshToken()))
                .andExpect(status().isUnauthorized());
        postJson("/auth/refresh", "{\"refreshToken\": \"%s\"}".formatted(tablet.refreshToken()))
                .andExpect(status().isUnauthorized());
        postJson("/auth/refresh", "{\"refreshToken\": \"%s\"}".formatted(otherUser.refreshToken()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("access token 없이 모든 기기 로그아웃을 요청하면 401 로 응답한다")
    void rejectLogoutAllWithoutAccessToken() throws Exception {
        mockMvc.perform(post("/auth/logout-all")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("로그아웃해도 이미 발급된 access token 은 만료될 때까지 쓸 수 있다")
    void issuedAccessTokenOutlivesLogout() throws Exception {
        Tokens tokens = loginWithGoogle("google-sub-1");

        postJson("/auth/logout", "{\"refreshToken\": \"%s\"}".formatted(tokens.refreshToken()))
                .andExpect(status().isNoContent());

        pull(tokens.accessToken()).andExpect(status().isOk());
    }

    private Tokens loginWithGoogle(String subject) throws Exception {
        String body = "{\"idToken\": \"%s\"}".formatted(GoogleIdTokens.sign(subject));
        return tokens(postJson("/auth/google", body).andExpect(status().isOk()));
    }

    private Tokens loginWithApple(String subject, String name) throws Exception {
        String body = "{\"identityToken\": \"%s\", \"name\": %s}"
                .formatted(AppleIdTokens.sign(subject), name == null ? null : "\"" + name + "\"");
        return tokens(postJson("/auth/apple", body).andExpect(status().isOk()));
    }

    private Tokens refresh(String refreshToken) throws Exception {
        String body = "{\"refreshToken\": \"%s\"}".formatted(refreshToken);
        return tokens(postJson("/auth/refresh", body).andExpect(status().isOk()));
    }

    private ResultActions pull(String accessToken) throws Exception {
        return mockMvc.perform(post("/sync/pull")
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deviceId\": \"%s\", \"afterSequence\": 0}".formatted(UUID.randomUUID())));
    }

    private ResultActions postJson(String path, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static Tokens tokens(ResultActions result) throws Exception {
        String json = result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return new Tokens(
                UUID.fromString(JsonPath.read(json, "$.userId")),
                JsonPath.read(json, "$.name"),
                JsonPath.read(json, "$.accessToken"),
                JsonPath.read(json, "$.refreshToken"));
    }

    private record Tokens(UUID userId, String name, String accessToken, String refreshToken) {}
}
