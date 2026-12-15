package com.liftcode.liftcode_server.account.controller;

import com.jayway.jsonpath.JsonPath;
import com.liftcode.liftcode_server.account.domain.AccountDeletionJob;
import com.liftcode.liftcode_server.account.repository.AccountDeletionJobRepository;
import com.liftcode.liftcode_server.account.service.AppleAccountClient;
import com.liftcode.liftcode_server.account.service.AppleAuthorization;
import com.liftcode.liftcode_server.account.service.RevenueCatClient;
import com.liftcode.liftcode_server.auth.AppleIdTokens;
import com.liftcode.liftcode_server.auth.GoogleIdTokens;
import com.liftcode.liftcode_server.exception.ServiceUnavailableException;
import com.liftcode.liftcode_server.gym.domain.Gym;
import com.liftcode.liftcode_server.gym.domain.GymSelection;
import com.liftcode.liftcode_server.gym.repository.GymRepository;
import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.program.domain.ProgramItem;
import com.liftcode.liftcode_server.program.domain.ProgramSelection;
import com.liftcode.liftcode_server.program.repository.ProgramItemRepository;
import com.liftcode.liftcode_server.program.repository.ProgramRepository;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import com.liftcode.liftcode_server.workout.domain.Workout;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
@Import({GoogleIdTokens.Config.class, AppleIdTokens.Config.class})
class AccountControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ProgramRepository programRepository;

    @Autowired
    private ProgramItemRepository programItemRepository;

    @Autowired
    private GymRepository gymRepository;

    @Autowired
    private AccountDeletionJobRepository jobRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private AppleAccountClient appleAccountClient;

    @MockitoBean
    private RevenueCatClient revenueCatClient;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("계정을 삭제하면 사용자와 모든 데이터가 바로 사라지고 외부 서비스에 할 일이 남는다")
    void deleteAccountWithAllData() throws Exception {
        Login user = loginWithGoogle("google-sub-1");
        Login other = loginWithGoogle("google-sub-2");
        saveData(user.userId());
        saveData(other.userId());

        delete(user, "{}").andExpect(status().isNoContent());

        assertThat(userRepository.existsById(user.userId())).isFalse();
        for (String table : List.of("programs", "program_items", "program_selections", "workouts", "gyms", "gym_selections",
                "training_logs", "exercise_logs", "set_logs")) {
            assertThat(count(table)).as(table + " 에는 다른 사용자의 데이터만 남는다").isEqualTo(1);
        }
        assertThat(userRepository.existsById(other.userId())).isTrue();
        assertThat(jobRepository.findAll()).singleElement().satisfies(job -> {
            assertThat(job.getUserId()).isEqualTo(user.userId());
            assertThat(job.getAppleRefreshToken()).isNull();
        });
        // 외부 서비스는 요청 안에서 부르지 않는다.
        verifyNoInteractions(appleAccountClient, revenueCatClient);
    }

    @Test
    @DisplayName("users 를 참조하는 모든 외래 키는 사용자와 함께 지워진다")
    void everyForeignKeyToUsersCascades() {
        List<String> blocking = jdbcTemplate.queryForList("""
                select conrelid::regclass || '.' || conname from pg_constraint
                where contype = 'f' and confrelid = 'users'::regclass and confdeltype <> 'c'
                """, String.class);

        assertThat(blocking).isEmpty();
    }

    @Test
    @DisplayName("삭제한 계정의 토큰으로는 sync 도 refresh 도 할 수 없다")
    void rejectTokensOfDeletedUser() throws Exception {
        Login user = loginWithGoogle("google-sub-1");
        delete(user, "{}").andExpect(status().isNoContent());

        postJson("/sync/pull", user, "{\"deviceId\": \"%s\", \"afterSequence\": 0}".formatted(UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        postJson("/sync", user, "{\"deviceId\": \"%s\", \"operations\": []}".formatted(UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
        postJson("/auth/refresh", null, "{\"refreshToken\": \"%s\"}".formatted(user.refreshToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("응답을 받지 못해 다시 요청해도 성공하고 할 일은 늘지 않는다")
    void succeedWhenAlreadyDeleted() throws Exception {
        Login user = loginWithGoogle("google-sub-1");
        delete(user, "{}").andExpect(status().isNoContent());

        delete(user, "{}").andExpect(status().isNoContent());

        assertThat(jobRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("삭제한 뒤 같은 Google 계정으로 로그인하면 새 사용자가 된다")
    void createNewUserAfterDeletion() throws Exception {
        Login user = loginWithGoogle("google-sub-1");
        delete(user, "{}").andExpect(status().isNoContent());

        assertThat(loginWithGoogle("google-sub-1").userId()).isNotEqualTo(user.userId());
    }

    @Test
    @DisplayName("Apple 사용자는 인증 코드를 바꾼 refresh token 을 할 일에 남긴다")
    void storeAppleRefreshToken() throws Exception {
        Login user = loginWithApple("apple-sub-1");
        when(appleAccountClient.exchange("code-1")).thenReturn(new AppleAuthorization("apple-sub-1", "apple-refresh"));

        delete(user, "{\"appleAuthorizationCode\": \"code-1\"}").andExpect(status().isNoContent());

        assertThat(userRepository.existsById(user.userId())).isFalse();
        assertThat(jobRepository.findAll()).extracting(AccountDeletionJob::getAppleRefreshToken)
                .containsExactly("apple-refresh");
    }

    @Test
    @DisplayName("Apple 사용자가 인증 코드를 보내지 않으면 400 으로 응답하고 아무것도 지우지 않는다")
    void requireAppleAuthorizationCode() throws Exception {
        Login user = loginWithApple("apple-sub-1");

        delete(user, "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        assertNothingDeleted(user);
    }

    @Test
    @DisplayName("다른 Apple 계정의 인증 코드면 400 으로 응답하고 아무것도 지우지 않는다")
    void rejectCodeOfAnotherAppleAccount() throws Exception {
        Login user = loginWithApple("apple-sub-1");
        when(appleAccountClient.exchange(any())).thenReturn(new AppleAuthorization("apple-sub-2", "apple-refresh"));

        delete(user, "{\"appleAuthorizationCode\": \"code-1\"}").andExpect(status().isBadRequest());

        assertNothingDeleted(user);
    }

    @Test
    @DisplayName("Apple 이 인증 코드를 바꿔 주지 못하면 503 으로 응답하고 아무것도 지우지 않는다")
    void deleteNothingWhenAppleIsDown() throws Exception {
        Login user = loginWithApple("apple-sub-1");
        when(appleAccountClient.exchange(any())).thenThrow(new ServiceUnavailableException("internal detail"));

        delete(user, "{\"appleAuthorizationCode\": \"code-1\"}").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("Temporarily unavailable. Try again later."));

        assertNothingDeleted(user);
    }

    @Test
    @DisplayName("access token 없이 요청하면 401 로 응답한다")
    void requireAccessToken() throws Exception {
        postJson("/account/delete", null, "{}").andExpect(status().isUnauthorized());
    }

    private void assertNothingDeleted(Login user) {
        assertThat(userRepository.existsById(user.userId())).isTrue();
        assertThat(jobRepository.count()).isZero();
    }

    /** Saves one row in each table, with the program and the gym selected. */
    private void saveData(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow();
        Program program = programRepository.save(new Program(UUID.randomUUID(), user, "Program", Instant.now()));
        ProgramItem item = programItemRepository.save(new ProgramItem(UUID.randomUUID(), program, "a0"));
        entityManager.persist(new Workout(UUID.randomUUID(), user, item, "Workout"));
        Gym gym = gymRepository.save(new Gym(UUID.randomUUID(), user, "Gym"));
        entityManager.persist(new ProgramSelection(UUID.randomUUID(), user, program));
        entityManager.persist(new GymSelection(UUID.randomUUID(), user, gym));
        entityManager.flush();
        entityManager.clear();

        UUID trainingLogId = UUID.randomUUID();
        UUID exerciseLogId = UUID.randomUUID();
        jdbcTemplate.update("""
                insert into training_logs
                    (id, user_id, type, source_workout_id, workout_name_snapshot, notes, duration_seconds,
                     started_at, completed_at, created_at)
                values (?, ?, 'WORKOUT', ?, 'Workout', '', 3600, now() - interval '1 hour', now(), now())
                """, trainingLogId, userId, UUID.randomUUID());
        jdbcTemplate.update("""
                insert into exercise_logs (id, training_log_id, position, superset_with_next, exercise_key, tracking_type)
                values (?, ?, 0, false, 'bench_press', 'WEIGHT_REPS')
                """, exerciseLogId, trainingLogId);
        jdbcTemplate.update("""
                insert into set_logs (id, exercise_log_id, position, actual_reps, actual_weight, actual_weight_unit, set_type)
                values (?, ?, 0, 10, 60, 'KG', 'WORKING')
                """, UUID.randomUUID(), exerciseLogId);
    }

    private long count(String table) {
        return jdbcTemplate.queryForObject("select count(*) from " + table, Long.class);
    }

    private Login loginWithGoogle(String subject) throws Exception {
        return login("/auth/google", "{\"idToken\": \"%s\"}".formatted(GoogleIdTokens.sign(subject)));
    }

    private Login loginWithApple(String subject) throws Exception {
        return login("/auth/apple", "{\"identityToken\": \"%s\"}".formatted(AppleIdTokens.sign(subject)));
    }

    private Login login(String path, String body) throws Exception {
        String json = postJson(path, null, body).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return new Login(UUID.fromString(JsonPath.read(json, "$.userId")),
                JsonPath.read(json, "$.accessToken"), JsonPath.read(json, "$.refreshToken"));
    }

    private ResultActions delete(Login login, String body) throws Exception {
        entityManager.flush();
        entityManager.clear();
        return postJson("/account/delete", login, body);
    }

    private ResultActions postJson(String path, Login login, String body) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(body);
        if (login != null) {
            request.header("Authorization", "Bearer " + login.accessToken());
        }
        return mockMvc.perform(request);
    }

    private record Login(UUID userId, String accessToken, String refreshToken) {}
}
