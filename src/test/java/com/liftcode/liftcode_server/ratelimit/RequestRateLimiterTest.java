package com.liftcode.liftcode_server.ratelimit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RequestRateLimiterTest {

    private static final long SECOND = TimeUnit.SECONDS.toNanos(1);

    private final AtomicLong now = new AtomicLong(0);
    private final RequestRateLimiter limiter = new RequestRateLimiter(30, now::get);

    @Test
    @DisplayName("30번까지는 한 번에 보내도 통과하고, 31번째는 토큰이 돌아오는 2초를 기다려야 한다")
    void refuseTheRequestPastTheLimit() {
        UUID userId = UUID.randomUUID();
        for (int i = 0; i < 30; i++) {
            assertThat(limiter.tryAcquire(userId)).isEmpty();
        }

        assertThat(limiter.tryAcquire(userId)).contains(Duration.ofSeconds(2));
    }

    @Test
    @DisplayName("다 쓴 뒤에는 2초마다 토큰이 하나씩 돌아오고, 거부된 요청은 토큰을 쓰지 않는다")
    void returnOneTokenEveryTwoSeconds() {
        UUID userId = UUID.randomUUID();
        takeAll(userId);

        now.addAndGet(SECOND);
        assertThat(limiter.tryAcquire(userId)).contains(Duration.ofSeconds(1));
        now.addAndGet(SECOND);
        assertThat(limiter.tryAcquire(userId)).isEmpty();
        assertThat(limiter.tryAcquire(userId)).contains(Duration.ofSeconds(2));
    }

    @Test
    @DisplayName("오래 쉬어도 토큰은 30개까지만 모인다")
    void holdNoMoreThanTheLimit() {
        UUID userId = UUID.randomUUID();
        takeAll(userId);

        now.addAndGet(TimeUnit.HOURS.toNanos(1));
        takeAll(userId);
        assertThat(limiter.tryAcquire(userId)).isPresent();
    }

    @Test
    @DisplayName("사용자마다 따로 센다")
    void countEachUserSeparately() {
        UUID sender = UUID.randomUUID();
        takeAll(sender);

        assertThat(limiter.tryAcquire(sender)).isPresent();
        assertThat(limiter.tryAcquire(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("같은 사용자의 요청 100개가 동시에 와도 30개만 통과한다")
    void grantNoMoreThanTheLimitToConcurrentRequests() throws Exception {
        UUID userId = UUID.randomUUID();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(16)) {
            for (int i = 0; i < 100; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return limiter.tryAcquire(userId).isEmpty();
                }));
            }
            start.countDown();
            int granted = 0;
            for (Future<Boolean> result : results) {
                if (result.get()) {
                    granted++;
                }
            }
            assertThat(granted).isEqualTo(30);
        }
    }

    @Test
    @DisplayName("가득 찬 버킷만 지운다")
    void removeOnlyFullBuckets() {
        UUID heavy = UUID.randomUUID();
        UUID light = UUID.randomUUID();
        takeAll(heavy);
        assertThat(limiter.tryAcquire(light)).isEmpty();

        limiter.removeFullBuckets();
        assertThat(limiter.bucketCount()).isEqualTo(2);

        now.addAndGet(2 * SECOND);
        limiter.removeFullBuckets();
        assertThat(limiter.bucketCount()).isEqualTo(1);

        now.addAndGet(TimeUnit.MINUTES.toNanos(1));
        limiter.removeFullBuckets();
        assertThat(limiter.bucketCount()).isZero();
    }

    private void takeAll(UUID userId) {
        while (limiter.tryAcquire(userId).isEmpty()) {
            // Takes the tokens until the bucket is empty.
        }
    }
}
