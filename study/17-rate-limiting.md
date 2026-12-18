# Rate limiting: count requests, not rows

A signed-in user can write only their own data, so a user who sends the same body measurement over and over cannot break anyone else's data. They can still hurt everyone else, because all users share the disk, the backups, and the database. This note follows how the limit was chosen, and how the server counts requests now. It describes the code as of 2026-12-18.

## Two ideas that did not hold

**A daily cap per resource, such as three body measurements a day.** Counted by the day the server receives them, it refuses a normal user:

```
the user weighs in once a day for 5 days in airplane mode   → 5 measurements on the device
on day 6 the phone gets Wi-Fi                               → one push carries all 5
"3 a day by the server's date"                              → 2 of them are refused
```

An offline-first app sends changes when it can, not when they happen, so the server's clock says little about how often the user acted.

**One row per day, updated instead of added.** The `body_measurements` row stays at one, but other things still grow:

```
the same day's weight sent as an UPDATE 10 times a second, all day (70.0 → 70.1 → 70.0 → …)

body_measurements   1 row
sync_change_log     1 row per push, about 860,000 a day
```

Every push is written to the change log, so that other devices can pull it. The 30-day clearing empties the values of an entry but keeps the row, so that a device that retries an operation still gets its first result (`docs/sync-change-log-retention.md`). Every push also runs a transaction that locks the user.

Whatever shape the data has, each request leaves something behind. So the limit counts requests.

## Counting requests: a token bucket

Each user has a bucket that holds up to 30 tokens. A request takes one, and tokens come back at an even rate of 30 a minute, one every 2 seconds.

```
t = 0s     30 requests at once     → all pass, the bucket is empty
t = 0s     request 31              → 429, Retry-After: 2
t = 2s     one token is back       → one request passes
t = 60s    no requests since t=2s  → the bucket is full again, 30 at once pass
```

The burst matters for this app. It syncs 250 ms after each local change, and a first sync sends its pushes back to back, so normal use arrives in short bursts with quiet time between them.

A fixed window ("at most 30 between 12:00:00 and 12:00:59") is simpler but lets 60 through in two seconds: 30 at 12:00:59 and 30 more at 12:01:00. The bucket has no edge to cross.

The limit is 30 a minute because a sync is two requests, pull and push. At 10 a minute the app could sync only once every 12 seconds, and ticking off sets faster than that would hit it.

## Counting time instead of tokens

Tokens come back continuously, so after 1 second a user has half a token. Counted as a `double`, 30 tokens a minute is `5e-10` tokens a nanosecond, which a `double` cannot hold exactly. After two half-token refills the bucket could hold `0.9999999999999999`, and a request that should pass would be refused.

The bucket holds time instead. One token is the 2,000,000,000 nanoseconds it takes to come back, and the bucket gains every nanosecond that passes, so whole numbers count it exactly:

```java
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
```

A refused request keeps its time, and the wait it returns is `nanosPerToken - available`. The clock is `System.nanoTime()`, which only moves forward, unlike the wall clock that can be set back.

## Two requests of the same user at once

Reading the bucket, deciding, and writing it back are three steps. Two threads that both read 1 token both decide yes, and two requests pass on one token: a check-then-act race.

`ConcurrentHashMap.compute` runs the whole read-decide-write for one key atomically, while other keys proceed in parallel:

```java
Bucket bucket = buckets.compute(userId, (id, stored) -> {
    Bucket current = stored == null ? new Bucket(capacityNanos, now, false) : stored;
    return current.take(now, nanosPerToken, capacityNanos);
});
```

The bucket is an immutable record and `compute` returns the one it stored, so `granted` belongs to this call. `RequestRateLimiterTest` sends 100 requests of one user from 16 threads and expects exactly 30 to pass.

## Whom to count

The interceptor counts by the user ID in the access token, not by IP. A mobile carrier often puts many customers behind one address, so a limit per IP would also stop the people who share it with the sender. Requests without a token, such as signing in, are not counted.

It runs as a Spring MVC `HandlerInterceptor`, after Spring Security has read the token, and throws `TooManyRequestsException`. `ApiExceptionController` turns it into 429 with `Retry-After` in whole seconds. It does not log the refusal: a client that keeps sending would fill the log with a line per request.

## Where the counts live

In a `ConcurrentHashMap` in the server's memory. That is correct while one server instance runs, which is the case on the Oracle VM. A restart fills every bucket again, which costs at most one extra burst. With several instances each would count on its own, and the counts would move to a shared store such as Redis.

A full bucket acts the same as no bucket, so a scheduled task removes full buckets every minute. `removeIf` on a `ConcurrentHashMap` view removes an entry only if no request changed it in the meantime.

## The app's side

The app already treats 429 as retryable: it waits for `Retry-After`, retries up to 5 times, and keeps its queued changes until a push succeeds. The server only had to send the header in seconds, which the app reads.

## Size of one request

The rate limit counts requests, not what they carry. Two more checks bound one request:

- A push carries at most 100 operations, the most the app sends at once (`PUSH_BATCH_SIZE`).
- Caddy rejects a body over 10 MB with 413 before it reaches Spring. Spring Boot has no setting for the size of a JSON body.

These protect the server's memory, not its disk. A workout log has no limit on its exercises and sets, so one push of 100 logs can still add tens of thousands of rows, 30 times a minute. Bounding that needs a limit on what one request may store, which is still open.
