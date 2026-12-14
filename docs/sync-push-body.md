# Sync push: body profile, body measurements and measurement setting

**Status.** Describes the sync of `USER_BODY_PROFILE`, `BODY_MEASUREMENT` and `MEASUREMENT_SETTING` that the tests in `push/body/` cover. Each has a create, an update and a delete.

## Request

These resources use the same endpoint and request shape as other resources: `POST /sync/{userId}`.

```json
{
  "resourceType": "BODY_MEASUREMENT",
  "resourceId": "9c0e3f5a-71d2-4b8e-a6f4-2d9b0c7e1a35",
  "changeKind": "CREATE",
  "baseVersion": null,
  "values": {
    "measuredAt": "2026-12-12T23:30:00Z",
    "measuredOn": "2026-12-13",
    "weightKg": 72.5,
    "bodyFatPercentage": null,
    "skeletalMuscleMassKg": 31.0
  }
}
```

| Change | `baseVersion` | `values` |
|---|---|---|
| `CREATE` | null | Every key |
| `UPDATE` | The resource's server version that the client last received. The first version is 0. | Every key, changed or not |
| `DELETE` | The resource's server version | None |

### `USER_BODY_PROFILE`

| Key | Type | Meaning |
|---|---|---|
| `sex` | `FEMALE`, `MALE` or null | |
| `birthYear` | integer or null | 1900 to the current year. |
| `heightCm` | number or null | 80 to 250. |
| `weightKg` | number or null | Greater than 0 and at most 300. |

The four keys are all set, or all null for a profile the user has not filled in. A user has at most one profile.

### `BODY_MEASUREMENT`

| Key | Type | Meaning |
|---|---|---|
| `measuredAt` | ISO-8601 instant | When the user measured. The server keeps it to the microsecond and cuts finer digits, so the recorded change and a pull show the stored time. |
| `measuredOn` | `YYYY-MM-DD` | The user's local date of the measurement. The server stores it as sent and does not derive it from `measuredAt`. |
| `weightKg` | number or null | Greater than 0 and at most 1000. |
| `bodyFatPercentage` | number or null | 0 to 100. |
| `skeletalMuscleMassKg` | number or null | Greater than 0 and at most 1000. |

At least one of the three values is set. A user has any number of measurements, several a day too. The server keeps its own audit timestamps, so the client's `createdAt` and `updatedAt` are not sent.

### `MEASUREMENT_SETTING`

| Key | Type | Meaning |
|---|---|---|
| `distanceUnit` | `KM` or `MI` | The unit the app shows distances in. |

A user has at most one measurement setting.

## One profile and one setting per user

A profile and a measurement setting have a random UUID, as other resources do, not the user's ID. A resource whose ID is fixed, such as the user's ID, starts again at version 0 when it is deleted and created again, so a stale change sent for the deleted one would pass the version check.

Two devices that each create a profile, or a setting, offline push two IDs. A create when the user has a stored one that the same operation does not delete gets `CONFLICT` with the stored one and its version, and the one that reached the server first stays. An operation that creates two by itself is rejected with 400. An operation may delete the stored one and create a new one, in any order.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is set on a create or missing on an update or delete, a delete has values, a key is missing or unknown, or a value is out of range or, for a profile, only some keys are set.
3. For a create, if the ID exists, reject the request with 400 when it belongs to another user, and otherwise respond with `CONFLICT` and its version.
4. For an update or delete, reject the request with 400 if the resource does not exist or belongs to another user. If `baseVersion` differs from its version, respond with `CONFLICT` and its version.
5. Respond with `CONFLICT` if the user has a stored profile or measurement setting for a created one, as described above.
6. Save the resource. A create starts at version 0 and records every key. An update increases the version by 1 only when a value changes, and records only the keys that changed. A delete records `DELETE` with version `baseVersion + 1`.

## Pull

```json
{ "resourceType": "USER_BODY_PROFILE", "resourceId": "5e2b7a90-3c41-4f6d-8b1e-0a9c2d4f6b18", "version": 0,
  "state": { "sex": "FEMALE", "birthYear": 1990, "heightCm": 165.0, "weightKg": 55.5 } }
```

`BODY_MEASUREMENT` returns the five keys of its request, and `MEASUREMENT_SETTING` returns `distanceUnit`.

## Differences from the current client

- The client sends the profile as `user_body_profiles` with the values `{ "bodyProfile": { ... } }`, and the measurement setting as `measurement_settings` with `{ "distanceUnit": "km" }`, both with the user's ID as the resource ID. It must send `USER_BODY_PROFILE` with the four keys above and `MEASUREMENT_SETTING` with `KM` or `MI`, each with a random UUID created with the first local row. The local settings tables keep a single row with `id = 1`, so they need a column for the server resource ID.
- Clearing a profile sends null for all four keys, or deletes it. The client sends `bodyProfile: null`.
- After a `CONFLICT` on a create, drop the create and the pending changes to its ID, and keep the pulled profile or setting.
- The client sends a measurement as `body_measurement` with `{ "measurement": { ... } }`, including `createdAt` and `updatedAt`. It must send `BODY_MEASUREMENT` with the five keys above.
