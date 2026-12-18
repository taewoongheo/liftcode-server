# Authentication: Google and Apple sign-in, refresh, and sign-out

**Status.** Describes the sign-in that the tests in `auth/` and `SyncControllerTest` cover. Account deletion is described in `docs/account-deletion.md`.

## Overview

- The app signs in with Google Sign-In or Sign in with Apple and sends the provider's ID token to `POST /auth/google` or `POST /auth/apple`. The server verifies the token and returns an access token and a refresh token. Everything after that is the same for both providers.
- A Google account and an Apple account are always separate users, even with the same email address.
- Every request except `POST /auth/google`, `POST /auth/apple`, `POST /auth/refresh`, `POST /auth/logout`, and `GET /.well-known/jwks.json` sends `Authorization: Bearer <accessToken>`. The server reads the user from the token. A request without a valid token gets 401.
- Those four requests must not send an `Authorization` header. The server checks any access token it receives, even where none is needed, so an expired one gets 401 before the refresh or the sign-out runs.
- An access token expires after 15 minutes. When a request gets 401, the app calls `POST /auth/refresh` and retries the request with the new access token.
- A refresh token does not expire and is not rotated. It stops working when its device signs out or when the user signs out of every device. A user stays signed in until they sign out.
- Signing out does not revoke the access tokens already issued. They keep working until they expire. The server also allows 60 seconds of clock skew when it checks `exp`, so a sign-out takes up to 16 minutes to reach every request.

## Configuration

The server does not start without these values. The client IDs are public and are in `application.properties`:

```properties
liftcode.auth.google.client-ids=1234-ios.apps.googleusercontent.com,1234-web.apps.googleusercontent.com
liftcode.auth.apple.client-ids=com.taewoongheo.liftcode.app,com.taewoongheo.liftcode.app.dev
```

The private key must stay out of the repository. Make a P-256 key pair and set both halves in `.env`, each on one line as the Base64 body of its PEM. These commands append them without writing the key to a file:

```bash
KEY=$(openssl ecparam -name prime256v1 -genkey -noout)
PRIVATE=$(printf '%s\n' "$KEY" | openssl pkcs8 -topk8 -nocrypt | grep -v -- ----- | tr -d '\n')
PUBLIC=$(printf '%s\n' "$KEY" | openssl ec -pubout 2>/dev/null | grep -v -- ----- | tr -d '\n')
printf 'liftcode.auth.access-token.private-key=%s\nliftcode.auth.access-token.public-key=%s\n' "$PRIVATE" "$PUBLIC" >> .env
unset KEY PRIVATE
```

Full PEM, with real line breaks or with `\n` in their place, also works.

- `google.client-ids` lists every client ID the app can request an ID token with. The token's `aud` must be one of them. List the iOS client ID, and the web client ID too if the app passes it to Google Sign-In as the server client ID.
- `apple.client-ids` lists the bundle IDs of the app. Apple uses the bundle ID as the `aud` of a token issued to a native app, so there is nothing to register for sign-in.
- `access-token.private-key` signs the access tokens (ES256), and `access-token.public-key` checks them. The server does not start unless they are a matching P-256 pair. Changing the pair invalidates every issued access token; each app then refreshes and continues.
- `GET /.well-known/jwks.json` publishes the public key as a JWK set, with the key's thumbprint as `kid`. Another service, such as the exercise asset worker, checks an access token with it and cannot sign one. To change keys without logging anyone out, the set would have to list the old key until its last token expires; it lists one key today.
- `liftcode.auth.access-token.ttl` (default `15m`) in `application.properties` sets how long an access token is valid.

## ID token checks

The server verifies an ID token with the provider's public keys, which it fetches and caches: `https://www.googleapis.com/oauth2/v3/certs` for Google and `https://appleid.apple.com/auth/keys` for Apple. It does not call the provider for each sign-in. A token passes when all of these hold:

| Check | Rejects |
| --- | --- |
| Signature by one of the provider's keys | A forged or modified token |
| `iss` is `https://accounts.google.com` or `accounts.google.com` for Google, `https://appleid.apple.com` for Apple | A token from another issuer |
| `aud` contains one of the provider's `client-ids` | A real token that the provider issued to another app. Without this check, that app's operator could sign in to LiftCode as any user of their app. |
| `exp` is present and in the future | An expired token |

A user is identified by the token's `sub`, stored with the provider in `user_identities`. The email address is not used as an identifier because a user can change it, and Apple gives a relay address when the user hides theirs.

The server does not check a `nonce`, so an ID token that leaks can be used to sign in until it expires.

## Endpoints

### `POST /auth/google`

```json
{ "idToken": "eyJhbGciOiJSUzI1NiIsImtpZCI6..." }
```

200:

```json
{
  "userId": "8a1f3c2e-6b4d-4e8a-9f1b-2c3d4e5f6a7b",
  "name": "Kim Lift",
  "accessToken": "eyJ0eXAiOiJKV1QiLCJhbGciOiJIUzI1NiJ9...",
  "refreshToken": "q3Vx9kT0bZ1mN4pR7sW2yA5cE8gJ6hL0oI3uK1dF9vB"
}
```

The first sign-in of a Google account creates its user, named from the token's `name`, then its `email`, then `LiftCode account`. `name` is always the stored name. Each sign-in creates a new refresh token for that device. Signing in on a second device returns the same `userId`.

| Status | Code | When |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | `idToken` is missing |
| 401 | `UNAUTHENTICATED` | The token fails a check above |

### `POST /auth/apple`

```json
{ "identityToken": "eyJraWQiOiJlWGF1bm1MIiwiYWxnIjoi...", "name": "Kim Lift" }
```

200 has the same shape as `POST /auth/google`.

Apple gives the user's name to the app only on the first sign-in, and the token never carries it. The app sends it as `name`; the server stores it when the sign-in creates the user and ignores it afterwards. Without a name the user is called `LiftCode account`. On later sign-ins and on other devices the app gets the stored name from the response.

| Status | Code | When |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | `identityToken` is missing |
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
| `user_identities` | A provider account linked to a user | Unique `(provider, provider_subject)`. |
| `refresh_tokens` | A signed-in device | Stores only the token's SHA-256 hash, so a copy of the table cannot be used to refresh. Deleted with its user. |

Two concurrent first sign-ins of one account both find no identity. The second insert violates the unique constraint and rolls back, and the server then reads the identity the first one created, so both get the same user.

`provider` has a check constraint that lists the providers. A new provider needs a migration that recreates it, as for Apple:

```sql
ALTER TABLE user_identities DROP CONSTRAINT user_identities_provider_check;
ALTER TABLE user_identities ADD CONSTRAINT user_identities_provider_check CHECK (provider IN ('GOOGLE', 'APPLE'));
```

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

Apple has no such playground. Log the `identityToken` that Sign in with Apple returns in a development build of the app, and send it to `POST /auth/apple`.

Use the returned `accessToken` as the `Authorization: Bearer` header of sync requests, for example:

```
POST /sync/pull
Authorization: Bearer PASTE_ACCESS_TOKEN
{ "deviceId": "0b9a3f6e-2d41-4c7b-8e5a-1f2c3d4e5f60", "afterSequence": 0 }
```
