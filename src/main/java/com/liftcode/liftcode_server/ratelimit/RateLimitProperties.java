package com.liftcode.liftcode_server.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How many requests a signed-in user may send. The server does not start without it.
 *
 * @param requestsPerMinute the requests a user may send in a minute, all at once or spread out
 */
@ConfigurationProperties("liftcode.rate-limit")
public record RateLimitProperties(int requestsPerMinute) {
    public RateLimitProperties {
        if (requestsPerMinute <= 0) {
            throw new IllegalStateException("Set liftcode.rate-limit.requests-per-minute to a positive number");
        }
    }
}
