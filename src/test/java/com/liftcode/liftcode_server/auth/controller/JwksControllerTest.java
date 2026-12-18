package com.liftcode.liftcode_server.auth.controller;

import com.liftcode.liftcode_server.auth.service.AccessTokenIssuer;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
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

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class JwksControllerTest {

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
    @DisplayName("로그인 없이 공개 키만 받고, 그 공개 키로 서버가 발급한 access token 을 확인할 수 있다")
    void checkAnAccessTokenWithThePublishedKey() throws Exception {
        JWKSet published = JWKSet.parse(mockMvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        ECKey publicKey = (ECKey) published.getKeys().getFirst();

        SignedJWT token = SignedJWT.parse(accessTokenIssuer.issue(UUID.randomUUID()));

        assertThat(publicKey.isPrivate()).isFalse();
        assertThat(token.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
        assertThat(token.getHeader().getKeyID()).isEqualTo(publicKey.getKeyID());
        assertThat(token.verify(new ECDSAVerifier(publicKey))).isTrue();
    }

    @Test
    @DisplayName("같은 키 ID 를 붙여도 다른 키로 서명한 토큰은 401 로 응답한다")
    void rejectATokenSignedWithAnotherKey() throws Exception {
        User user = userRepository.save(new User("tester"));
        String keyId = SignedJWT.parse(accessTokenIssuer.issue(user.getId())).getHeader().getKeyID();
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair other = generator.generateKeyPair();
        Instant now = Instant.now();
        SignedJWT forged = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256).type(JOSEObjectType.JWT).keyID(keyId).build(),
                new JWTClaimsSet.Builder()
                        .subject(user.getId().toString())
                        .issueTime(Date.from(now))
                        .expirationTime(Date.from(now.plus(15, ChronoUnit.MINUTES)))
                        .build());
        forged.sign(new ECDSASigner((ECPrivateKey) other.getPrivate()));

        mockMvc.perform(post("/sync/pull")
                        .header("Authorization", "Bearer " + forged.serialize())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"deviceId": "%s", "afterSequence": 0}""".formatted(UUID.randomUUID())))
                .andExpect(status().isUnauthorized());
    }
}
