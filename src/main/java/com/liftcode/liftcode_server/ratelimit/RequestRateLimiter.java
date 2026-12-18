package com.liftcode.liftcode_server.ratelimit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Counts each user's requests with a token bucket. A user holds up to {@code requestsPerMinute} tokens, a request
 * takes one, and the tokens come back at an even rate. A burst up to the limit passes, as when the app sends its
 * pushes back to back, and after it the user gets one request each time a token comes back.
 * A bucket holds time instead of tokens: one token is the nanoseconds it takes to come back. The bucket gains the
 * time that passes, so whole numbers count it exactly, where fractions of a token would round.
 * The buckets live in memory, which holds while one server instance runs. A restart fills every bucket again.
 */
@Component
public class RequestRateLimiter {

    private final long nanosPerToken;
    private final long capacityNanos;
    private final LongSupplier nanoTime;
    private final ConcurrentHashMap<UUID, Bucket> buckets = new ConcurrentHashMap<>();

    @Autowired
    public RequestRateLimiter(RateLimitProperties properties) {
        this(properties.requestsPerMinute(), System::nanoTime);
    }

    RequestRateLimiter(int requestsPerMinute, LongSupplier nanoTime) {
        this.nanosPerToken = TimeUnit.MINUTES.toNanos(1) / requestsPerMinute;
        this.capacityNanos = nanosPerToken * requestsPerMinute;
        this.nanoTime = nanoTime;
    }

    /**
     * Takes a token for one of the user's requests. Returns empty when the request may go ahead, or else how long
     * the user must wait for the next token. A refused request takes nothing.
     */
    public Optional<Duration> tryAcquire(UUID userId) {
        long now = nanoTime.getAsLong();
        // compute runs atomically for one key, so two requests of the same user never take the same token.
        Bucket bucket = buckets.compute(userId, (id, stored) -> {
            Bucket current = stored == null ? new Bucket(capacityNanos, now, false) : stored;
            return current.take(now, nanosPerToken, capacityNanos);
        });
        if (bucket.granted()) {
            return Optional.empty();
        }
        return Optional.of(Duration.ofNanos(nanosPerToken - bucket.nanos()));
    }

    /**
     * Forgets the users whose buckets have filled up again. A full bucket acts the same as no bucket, so this only
     * keeps the map from holding every user who has ever sent a request.
     */
    @Scheduled(fixedRate = 1, timeUnit = TimeUnit.MINUTES)
    public void removeFullBuckets() {
        long now = nanoTime.getAsLong();
        // ConcurrentHashMap removes an entry here only if no request changed it in the meantime.
        buckets.values().removeIf(bucket -> bucket.nanosAt(now, capacityNanos) == capacityNanos);
    }

    int bucketCount() {
        return buckets.size();
    }

    /**
     * @param nanos      the time held after the last request, a token's worth for each token
     * @param refilledAt when {@code nanos} was counted, from {@link System#nanoTime()}
     * @param granted    whether the last request got a token
     */
    private record Bucket(long nanos, long refilledAt, boolean granted) {

        Bucket take(long now, long nanosPerToken, long capacityNanos) {
            long available = nanosAt(now, capacityNanos);
            return available >= nanosPerToken
                    ? new Bucket(available - nanosPerToken, now, true)
                    : new Bucket(available, now, false);
        }

        long nanosAt(long now, long capacityNanos) {
            return Math.min(capacityNanos, nanos + (now - refilledAt));
        }
    }
}
