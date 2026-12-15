package com.liftcode.liftcode_server.account.service;

import com.liftcode.liftcode_server.account.config.AccountDeletionProperties;
import com.liftcode.liftcode_server.exception.ServiceUnavailableException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.UUID;

/**
 * Deletes a user's customer record at RevenueCat, where the app registers purchases under the user ID. This does
 * not cancel a subscription; only the user can do that in the store.
 */
@Component
@RequiredArgsConstructor
public class RevenueCatClient {

    private static final String SUBSCRIBER_URI = "https://api.revenuecat.com/v1/subscribers/{userId}";

    private final RestClient restClient;
    private final AccountDeletionProperties properties;

    /** Throws when RevenueCat does not confirm. An unknown customer counts as deleted. */
    public void deleteCustomer(UUID userId) {
        if (!properties.revenueCat().isConfigured()) {
            throw new ServiceUnavailableException("Account deletion needs liftcode.account-deletion.revenue-cat");
        }
        try {
            restClient.delete().uri(SUBSCRIBER_URI, userId)
                    .headers(headers -> headers.setBearerAuth(properties.revenueCat().secretKey()))
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException.NotFound e) {
            // Already deleted, or the app never registered the user.
        }
    }
}
