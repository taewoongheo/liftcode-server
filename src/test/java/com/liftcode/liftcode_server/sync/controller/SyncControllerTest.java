package com.liftcode.liftcode_server.sync.controller;

import com.liftcode.liftcode_server.auth.GoogleIdTokens;
import com.liftcode.liftcode_server.auth.service.AccessTokenIssuer;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class SyncControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccessTokenIssuer accessTokenIssuer;

    @Autowired
    private JwtEncoder jwtEncoder;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("Program 생성이 반영되면 200 과 APPLIED 결과로 응답한다")
    void respondAppliedForValidCreate() throws Exception {
        User user = userRepository.save(new User("tester"));

        mockMvc.perform(post("/sync")
                        .header("Authorization", bearer(user.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createProgramBody("""
                                {"name": "ProgramA", "progressStartedAt": "2026-11-26T09:00:00Z"}""")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].status").value("APPLIED"))
                .andExpect(jsonPath("$.results[0].resources[0].version").value(0));
    }

    @Test
    @DisplayName("values 검증에 실패하면 400 과 문제가 된 필드를 담은 오류로 응답한다")
    void respondBadRequestForInvalidValues() throws Exception {
        User user = userRepository.save(new User("tester"));

        mockMvc.perform(post("/sync")
                        .header("Authorization", bearer(user.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createProgramBody("""
                                {"progressStartedAt": "2026-11-26T09:00:00Z"}""")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Missing or invalid value for field 'name'"));
    }

    @Test
    @DisplayName("요청 본문을 읽을 수 없으면 400 으로 응답하고 내부 클래스 이름을 드러내지 않는다")
    void respondBadRequestForUnreadableBody() throws Exception {
        User user = userRepository.save(new User("tester"));
        // 현재 클라이언트는 enum 을 소문자로 보낸다.
        String body = createProgramBody("""
                {"name": "ProgramA", "progressStartedAt": "2026-11-26T09:00:00Z"}""")
                .replace("\"PROGRAM\"", "\"program\"");

        mockMvc.perform(post("/sync")
                        .header("Authorization", bearer(user.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value(not(containsString("com.liftcode"))));
    }

    @Test
    @DisplayName("지원하지 않는 HTTP 메서드는 405 와 Spring 이 만든 메시지로 응답한다")
    void respondMethodNotAllowedWithMessage() throws Exception {
        mockMvc.perform(get("/sync").header("Authorization", bearer(UUID.randomUUID())))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "POST"))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Method 'GET' is not supported."));
    }

    @Test
    @DisplayName("access token 없이 요청하면 401 로 응답한다")
    void rejectRequestWithoutAccessToken() throws Exception {
        mockMvc.perform(post("/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createProgramBody("""
                                {"name": "ProgramA", "progressStartedAt": "2026-11-26T09:00:00Z"}""")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Google ID token 을 access token 으로 보내면 401 로 응답한다")
    void rejectGoogleIdTokenAsAccessToken() throws Exception {
        mockMvc.perform(post("/sync/pull")
                        .header("Authorization", "Bearer " + GoogleIdTokens.sign("google-sub-1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pullBody()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("만료된 access token 이면 401 로 응답한다")
    void rejectExpiredAccessToken() throws Exception {
        User user = userRepository.save(new User("tester"));
        Instant past = Instant.now().minus(1, ChronoUnit.HOURS);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(user.getId().toString())
                .issuedAt(past.minus(15, ChronoUnit.MINUTES))
                .expiresAt(past)
                .build();
        String expired = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.ES256).type("JWT").build(), claims)).getTokenValue();

        mockMvc.perform(post("/sync/pull")
                        .header("Authorization", "Bearer " + expired)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pullBody()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("access token 의 사용자 데이터를 pull 한다")
    void pullForTokenUser() throws Exception {
        User user = userRepository.save(new User("tester"));

        mockMvc.perform(post("/sync/pull")
                        .header("Authorization", bearer(user.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pullBody()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("첫 동기화는 본문 없이 요청하고 access token 의 사용자 데이터를 모두 받는다")
    void readAllForTokenUser() throws Exception {
        User user = userRepository.save(new User("tester"));
        mockMvc.perform(post("/sync")
                .header("Authorization", bearer(user.getId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createProgramBody("""
                        {"name": "ProgramA", "progressStartedAt": "2026-11-26T09:00:00Z"}""")));

        mockMvc.perform(post("/sync/initial").header("Authorization", bearer(user.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastSequence").isNumber())
                .andExpect(jsonPath("$.resources.length()").value(1))
                .andExpect(jsonPath("$.resources[0].resourceType").value("PROGRAM"))
                .andExpect(jsonPath("$.resources[0].version").value(0))
                .andExpect(jsonPath("$.resources[0].state.name").value("ProgramA"));
    }

    @Test
    @DisplayName("작업이 100개를 넘는 push 는 400 으로 거부한다")
    void rejectPushOverOperationLimit() throws Exception {
        User user = userRepository.save(new User("tester"));
        String operation = """
                {"operationId": "%s", "occurredAt": "2026-11-26T09:00:00Z", "changes": []}""";
        String operations = String.join(",", IntStream.range(0, 101)
                .mapToObj(i -> operation.formatted(UUID.randomUUID()))
                .toList());

        mockMvc.perform(post("/sync")
                        .header("Authorization", bearer(user.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"deviceId": "%s", "operations": [%s]}""".formatted(UUID.randomUUID(), operations)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A push must carry 0 to 100 operations"));
    }

    @Test
    @DisplayName("deviceId 가 없는 push 는 400 으로 거부한다")
    void rejectPushWithoutDeviceId() throws Exception {
        User user = userRepository.save(new User("tester"));

        mockMvc.perform(post("/sync")
                        .header("Authorization", bearer(user.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"operations": []}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Device ID is required"));
    }

    private String bearer(UUID userId) {
        return "Bearer " + accessTokenIssuer.issue(userId);
    }

    private static String pullBody() {
        return """
                {"deviceId": "%s", "afterSequence": 0}""".formatted(UUID.randomUUID());
    }

    private static String createProgramBody(String values) {
        return """
                {
                  "deviceId": "%s",
                  "operations": [{
                    "operationId": "%s",
                    "occurredAt": "2026-11-26T09:00:00Z",
                    "changes": [{
                      "resourceType": "PROGRAM",
                      "resourceId": "%s",
                      "changeKind": "CREATE",
                      "baseVersion": null,
                      "values": %s
                    }]
                  }]
                }""".formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), values);
    }
}
