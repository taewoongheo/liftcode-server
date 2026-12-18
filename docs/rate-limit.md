# Request limits

**Status.** Describes the limits that `RequestRateLimiterTest`, `RateLimitTest`, and `SyncControllerTest` cover.

A signed-in user can write only their own data, but all users share the disk, the backups, and the database. These limits keep one user, by mistake or on purpose, from slowing or filling them for everyone.

## Requests per minute

Each signed-in user may send 30 requests a minute (`liftcode.rate-limit.requests-per-minute`), counted by the user ID in the access token. Every request with an access token counts: push, pull, first sync, and account deletion. Signing in, refreshing, and signing out carry no access token and are not counted.

The 30 may come at once. After that, one request is allowed every 2 seconds, and a minute without requests restores all 30.

A request over the limit changes nothing and gets 429:

```
HTTP/1.1 429
Retry-After: 2

{ "code": "TOO_MANY_REQUESTS", "message": "Too many requests. Try again later.", "timestamp": "2026-12-18T05:00:00Z" }
```

`Retry-After` is in whole seconds. The app retries a 429 after that time, up to 5 times, and its queued changes stay until a push succeeds. The server does not log refused requests, because a client that keeps sending would fill the log.

The counts live in the server's memory. They hold while one server instance runs, and a restart starts them over. With several instances each would count on its own, and the counts would have to move to a shared store such as Redis.

## Size of one request

- A push carries at most 100 operations, the most the app sends at once (`PUSH_BATCH_SIZE`), and must have a `deviceId`. Otherwise it gets 400.
- Caddy rejects a request body over 10 MB with 413 before it reaches the server:

  ```
  api.<domain> {
      request_body {
          max_size 10MB
      }
      reverse_proxy server:8080
  }
  ```

These bound the memory one request takes. What one request stores is bounded by each resource's own limits. A workout log holds at most 20 exercises, each with at most 20 sets and 10 warm-ups (`docs/sync-push-workout-log.md`), so at most 600 sets. These limits do not keep one user from filling the disk: one user may still send 10 MB in each push, 30 pushes a minute.
