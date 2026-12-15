# Account deletion

**Status.** Describes the deletion that the tests in `account/` cover. It has not been run against the real Apple and RevenueCat services. It replaces the Supabase function `delete-account`.

## Overview

A user's data is in three places: this database, Apple (the connection made by Sign in with Apple), and RevenueCat (the customer record for purchases). One transaction cannot cover all three, because a request to another service cannot be rolled back. So the server deletes its own data first and keeps a record of the rest:

1. `POST /account/delete` deletes the user and stores an `account_deletion_jobs` row in one transaction. Foreign keys delete the user's data.
2. Every minute the server takes the stored jobs, revokes the Apple token, and deletes the RevenueCat customer. A finished step is recorded at once. A failed step is tried again the next minute, until it succeeds. The row is deleted when both are done.

| The server stops | Result |
| --- | --- |
| Before the transaction commits | Nothing was deleted. The user tries again. |
| After it commits | The user's data is gone and the job is stored. The server continues when it starts again. |
| After Apple or RevenueCat answered, before the result is stored | The step runs twice. Apple confirms an already revoked token with 200, and a 404 from RevenueCat counts as done. |

Deletion is immediate and cannot be undone. It does not cancel a store subscription; only the user can do that.

## `POST /account/delete`

Send `Authorization: Bearer <accessToken>`.

A user who signs in with Google:

```json
{}
```

A user who signs in with Apple signs in with Apple again just before the request, and the app sends the authorization code it gets:

```json
{ "appleAuthorizationCode": "c1a2b3..." }
```

The code works once and for five minutes, so the server exchanges it for a refresh token during the request. That token does not expire and is what the job revokes.

204 when the user is deleted. Also 204 when the user was already deleted, so the app can retry with the same access token after a lost response. For any other status, nothing was deleted.

| Status | Code | When |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | The Apple code is missing, used, expired, or from another Apple account. Sign in with Apple again and retry. |
| 401 | (empty body) | The access token is missing or expired |
| 503 | `SERVICE_UNAVAILABLE` | Apple did not answer, or the Apple or RevenueCat key is not configured. Retry later. |

After a deletion, the user's refresh tokens no longer exist. An access token that is still valid gets 401 from the sync endpoints, so other devices go to the sign-in screen. Signing in again creates a new user.

## Configuration

Set these in `.env`. Set all three Apple values or none of them.

| Missing | Result |
| --- | --- |
| One or two of the Apple values | The server does not start |
| All three Apple values | The server starts, and answers 503 when a user who signs in with Apple deletes their account |
| The RevenueCat key | The server starts, and answers 503 to every deletion |

```properties
liftcode.account-deletion.apple.team-id=<Apple Developer team ID>
liftcode.account-deletion.apple.key-id=<ID of the Sign in with Apple key>
liftcode.account-deletion.apple.private-key=<contents of the .p8 file on one line, with \n for line breaks>
liftcode.account-deletion.revenue-cat.secret-key=<RevenueCat secret API key for REST API v1>
```

This prints the `.p8` file on one line:

```bash
awk 'NF {printf "%s\\n", $0}' AuthKey_XXXXXXXXXX.p8
```

`liftcode.account-deletion.apple.client-id` in `application.properties` is the bundle ID of the production app. Apple accepts a code only with the bundle ID of the app that requested it, so set it to `com.taewoongheo.liftcode.app.dev` in `.env` to test with a development build.

## Storage

| `account_deletion_jobs` column | Meaning |
| --- | --- |
| `user_id` | The deleted user. Unique, and not a foreign key because the user no longer exists. RevenueCat knows the customer by this ID. |
| `apple_refresh_token` | The token to revoke. Null when the user did not sign in with Apple, and set to null once it is revoked. |
| `revenue_cat_deleted` | Whether RevenueCat has deleted the customer |
| `created_at` | When the user was deleted. An old row means a step keeps failing; the log names the step and the error. |

Every foreign key to `users` must be `ON DELETE CASCADE`; a test checks this. `ddl-auto=update` does not change existing foreign keys, so a database created before account deletion needs:

```sql
ALTER TABLE programs DROP CONSTRAINT fk9k50s05eujcmatxpbo7vfwby0;
ALTER TABLE programs ADD CONSTRAINT fk9k50s05eujcmatxpbo7vfwby0 FOREIGN KEY (user_id) REFERENCES users ON DELETE CASCADE;
ALTER TABLE workouts DROP CONSTRAINT fkpf8ql3wbw2drijbk1ugfvki3d;
ALTER TABLE workouts ADD CONSTRAINT fkpf8ql3wbw2drijbk1ugfvki3d FOREIGN KEY (user_id) REFERENCES users ON DELETE CASCADE;
```

`set_logs.parent_set_log_id` and `workout_sets.parent_workout_set_id` have indexes for the cascade. With 720,000 sets in the table, deleting a user with 7,200 sets took 130 seconds without the `set_logs` index and 0.025 seconds with it.
