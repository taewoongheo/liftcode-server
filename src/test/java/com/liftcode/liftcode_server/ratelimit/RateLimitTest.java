package com.liftcode.liftcode_server.ratelimit;

import com.liftcode.liftcode_server.auth.service.AccessTokenIssuer;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class RateLimitTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccessTokenIssuer accessTokenIssuer;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("한 사용자가 1분에 30번을 넘게 요청하면 429 와 Retry-After 로 응답하고, 다른 사용자는 그대로 통과한다")
    void refuseOnlyTheUserOverTheLimit() throws Exception {
        User sender = userRepository.save(new User("sender"));
        User other = userRepository.save(new User("other"));
        for (int i = 0; i < 30; i++) {
            pull(sender).andExpect(status().isOk());
        }

        pull(sender)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "2"))
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
        pull(other).andExpect(status().isOk());
    }

    private ResultActions pull(User user) throws Exception {
        return mockMvc.perform(post("/sync/pull")
                .header("Authorization", "Bearer " + accessTokenIssuer.issue(user.getId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"deviceId": "%s", "afterSequence": 0}""".formatted(UUID.randomUUID())));
    }
}
