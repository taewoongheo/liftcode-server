# Authentication: Google sign-in, refresh, and sign-out

**Status.** Describes the sign-in that the tests in `auth/` and `SyncControllerTest` cover. Apple sign-in and account deletion are not implemented yet.

## Overview

- The app signs in with Google Sign-In and sends the Google ID token to `POST /auth/google`. The server verifies the token and returns an access token and a refresh token.
- Every request except `POST /auth/google`, `POST /auth/refresh`, and `POST /auth/logout` sends `Authorization: Bearer <accessToken>`. The server reads the user from the token. A request without a valid token gets 401.
- Those three requests must not send an `Authorization` header. The server checks any access token it receives, even where none is needed, so an expired one gets 401 before the refresh or the sign-out runs.
- An access token expires after 15 minutes. When a request gets 401, the app calls `POST /auth/refresh` and retries the request with the new access token.
- A refresh token does not expire and is not rotated. It stops working when its device signs out or when the user signs out of every device. A user stays signed in until they sign out.
- Signing out does not revoke the access tokens already issued. They keep working until they expire. The server also allows 60 seconds of clock skew when it checks `exp`, so a sign-out takes up to 16 minutes to reach every request.

## Configuration

The server does not start without these two values. The client IDs are public and are in `application.properties`:

```properties
liftcode.auth.google.client-ids=1234-ios.apps.googleusercontent.com,1234-web.apps.googleusercontent.com
```

The secret must stay out of the repository. Set it in `.env`:

```properties
liftcode.auth.access-token.secret=<at least 32 bytes, for example the output of: openssl rand -base64 48>
```

- `client-ids` lists every client ID the app can request an ID token with. The token's `aud` must be one of them. List the iOS client ID, and the web client ID too if the app passes it to Google Sign-In as the server client ID.
- `access-token.secret` signs the access tokens (HS256). Changing it invalidates every issued access token; each app then refreshes and continues.
- `liftcode.auth.access-token.ttl` (default `15m`) in `application.properties` sets how long an access token is valid.

## Google ID token checks

The server verifies a Google ID token with Google's public keys, which it fetches from `https://www.googleapis.com/oauth2/v3/certs` and caches. It does not call Google for each sign-in. A token passes when all of these hold:

| Check | Rejects |
| --- | --- |
| Signature by one of Google's keys | A forged or modified token |
| `iss` is `https://accounts.google.com` or `accounts.google.com` | A token from another issuer |
| `aud` contains one of `client-ids` | A real Google token that Google issued to another app. Without this check, that app's operator could sign in to LiftCode as any user of their app. |
| `exp` is present and in the future | An expired token |

A user is identified by the token's `sub`, stored with the provider in `user_identities`. The email address is not used as an identifier because a user can change it.

## Endpoints

### `POST /auth/google`

```json
{ "idToken": "eyJhbGciOiJSUzI1NiIsImtpZCI6..." }
```

200:

```json
{
  "userId": "8a1f3c2e-6b4d-4e8a-9f1b-2c3d4e5f6a7b",
  "accessToken": "eyJ0eXAiOiJKV1QiLCJhbGciOiJIUzI1NiJ9...",
  "refreshToken": "q3Vx9kT0bZ1mN4pR7sW2yA5cE8gJ6hL0oI3uK1dF9vB"
}
```

The first sign-in of a Google account creates its user, named from the token's `name`, then its `email`, then `LiftCode account`. Each sign-in creates a new refresh token for that device. Signing in on a second device returns the same `userId`.

| Status | Code | When |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | `idToken` is missing |
| 401 | `UNAUTHENTICATED` | The token fails a check above |

### `POST /auth/refresh`

```json
{ "refreshToken": "q3Vx9kT0bZ1mN4pR7sW2yA5cE8gJ6hL0oI3uK1dF9vB" }
```

200 has the same shape as sign-in, with a new `accessToken` and the same `refreshToken`. The response keeps the `refreshToken` field so that rotation can be added later without changing the client.

401 `UNAUTHENTICATED` means the refresh token is unknown: the device signed out, or the user signed out of every device from another device. The app must sign in again.

### `POST /auth/logout`

```json
{ "refreshToken": "q3Vx9kT0bZ1mN4pR7sW2yA5cE8gJ6hL0oI3uK1dF9vB" }
```

204. Signs this device out by deleting its refresh token. Needs no access token, because it may have expired. Also returns 204 when the token is already gone, so the app can retry.

### `POST /auth/logout-all`

Send `Authorization: Bearer <accessToken>` and no body. 204. Signs every device of the user out by deleting all their refresh tokens. Each device gets 401 on its next refresh.

### Sync

`POST /sync` and `POST /sync/pull` take the same bodies as before and require `Authorization: Bearer <accessToken>`. The path no longer contains the user ID: the server syncs the user the token was issued to, so a client cannot read or write another user's data. `POST /join` has been removed.

A request without a valid access token gets 401 from Spring Security, with an empty body and a `WWW-Authenticate` header, before it reaches a controller.

## Storage

| Table | Row | Notes |
| --- | --- | --- |
| `user_identities` | A provider account linked to a user | Unique `(provider, provider_subject)`. A user can have one identity per provider, so an Apple account can be linked to the same user later. |
| `refresh_tokens` | A signed-in device | Stores only the token's SHA-256 hash, so a copy of the table cannot be used to refresh. Deleted with its user. |

Two concurrent first sign-ins of one Google account both find no identity. The second insert violates the unique constraint and rolls back, and the server then reads the identity the first one created, so both get the same user.

## Trying it by hand

A Google ID token is needed to sign in. Without the app, get one from the [OAuth 2.0 Playground](https://developers.google.com/oauthplayground):

1. In the Google Cloud console, add `https://developers.google.com/oauthplayground` to the web client's authorized redirect URIs.
2. In the Playground settings, select **Use your own OAuth credentials** and enter the web client's ID and secret. Otherwise `aud` is the Playground's client ID and the server answers 401.
3. Authorize the scopes `openid email profile`, exchange the code for tokens, and copy `id_token`. It is valid for about an hour.

Then:

```
POST /auth/google
{ "idToken": "PASTE_GOOGLE_ID_TOKEN" }
```

Use the returned `accessToken` as the `Authorization: Bearer` header of sync requests, for example:

```
POST /sync/pull
Authorization: Bearer PASTE_ACCESS_TOKEN
{ "deviceId": "0b9a3f6e-2d41-4c7b-8e5a-1f2c3d4e5f60", "afterSequence": 0 }
```
