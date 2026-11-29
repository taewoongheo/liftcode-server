package com.liftcode.liftcode_server.sync.controller;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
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

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("Program 생성이 반영되면 200 과 APPLIED 결과로 응답한다")
    void respondAppliedForValidCreate() throws Exception {
        User user = userRepository.save(new User("tester"));

        mockMvc.perform(post("/sync/{userId}", user.getId())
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

        mockMvc.perform(post("/sync/{userId}", user.getId())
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

        mockMvc.perform(post("/sync/{userId}", user.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value(not(containsString("com.liftcode"))));
    }

    @Test
    @DisplayName("지원하지 않는 HTTP 메서드는 405 와 Spring 이 만든 메시지로 응답한다")
    void respondMethodNotAllowedWithMessage() throws Exception {
        mockMvc.perform(get("/sync/{userId}", UUID.randomUUID()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "POST"))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Method 'GET' is not supported."));
    }

    @Test
    @DisplayName("서버 내부 오류는 500 과 일반 오류 메시지로 응답한다")
    void respondInternalErrorForServerFailure() throws Exception {
        // 사용자가 없으면 서비스가 IllegalStateException 을 던진다.
        mockMvc.perform(post("/sync/{userId}", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createProgramBody("""
                                {"name": "ProgramA", "progressStartedAt": "2026-11-26T09:00:00Z"}""")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("Internal server error"));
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
