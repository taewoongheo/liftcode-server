package com.liftcode.liftcode_server.account.service;

import com.liftcode.liftcode_server.account.config.AccountDeletionProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RevenueCatClientTest {

    private final RestClient.Builder restClientBuilder = RestClient.builder();
    private final MockRestServiceServer revenueCat = MockRestServiceServer.bindTo(restClientBuilder).build();
    private final RevenueCatClient client = new RevenueCatClient(restClientBuilder.build(),
            new AccountDeletionProperties(new AccountDeletionProperties.Apple(null, null, null, null),
                    new AccountDeletionProperties.RevenueCat("secret")));
    private final UUID userId = UUID.randomUUID();

    @Test
    @DisplayName("사용자 ID 로 등록된 고객을 삭제한다")
    void deleteCustomer() {
        revenueCat.expect(requestTo("https://api.revenuecat.com/v1/subscribers/" + userId))
                .andExpect(method(DELETE))
                .andExpect(header("Authorization", "Bearer secret"))
                .andRespond(withSuccess());

        client.deleteCustomer(userId);
        revenueCat.verify();
    }

    @Test
    @DisplayName("이미 없는 고객은 삭제된 것으로 본다")
    void treatUnknownCustomerAsDeleted() {
        revenueCat.expect(requestTo("https://api.revenuecat.com/v1/subscribers/" + userId))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatCode(() -> client.deleteCustomer(userId)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("RevenueCat 이 실패하거나 키를 거부하면 예외를 던진다")
    void throwWhenNotConfirmed() {
        revenueCat.expect(requestTo("https://api.revenuecat.com/v1/subscribers/" + userId)).andRespond(withServerError());
        revenueCat.expect(requestTo("https://api.revenuecat.com/v1/subscribers/" + userId))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> client.deleteCustomer(userId)).isInstanceOf(RestClientException.class);
        assertThatThrownBy(() -> client.deleteCustomer(userId)).isInstanceOf(RestClientException.class);
    }
}
