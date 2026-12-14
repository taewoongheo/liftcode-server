# Sync push: workout, statistics and rest timer settings

**Status.** Describes the sync of `WORKOUT_SETTING`, `STATISTICS_SETTING`, `REST_TIMER_CATEGORY_OVERRIDE` and `REST_TIMER_EXERCISE_OVERRIDE` that the tests in `push/setting/` cover. Each has a create, an update and a delete.

## Request

These resources use the same endpoint and request shape as other resources: `POST /sync/{userId}`.

```json
{
  "resourceType": "REST_TIMER_EXERCISE_OVERRIDE",
  "resourceId": "c41a8e07-6d2f-4b93-8e5a-1f0b7d3c9a26",
  "changeKind": "CREATE",
  "baseVersion": null,
  "values": { "exerciseId": "barbell_bench_press", "duration": 180 }
}
```

| Change | `baseVersion` | `values` |
|---|---|---|
| `CREATE` | null | Every key |
| `UPDATE` | The resource's server version that the client last received. The first version is 0. | Every key, changed or not, except a rest timer override's `category` or `exerciseId` |
| `DELETE` | The resource's server version | None |

### `WORKOUT_SETTING`

| Key | Type | Meaning |
|---|---|---|
| `rirTrackingEnabled` | boolean | Not null. |
| `restTimerEnabled` | boolean | Not null. |

### `STATISTICS_SETTING`

| Key | Type | Meaning |
|---|---|---|
| `favorites` | array of strings or null | The favorites in the order the user chose them, each `exercise:<key>` or `muscle:<key>` with a key of `a-z`, `0-9` and `_`, at most once. An exercise must be in the server's catalog; the server has no muscle catalog. Null means the user has not chosen any, and an empty array that the user removed every favorite. |

### `REST_TIMER_CATEGORY_OVERRIDE` and `REST_TIMER_EXERCISE_OVERRIDE`

| Key | Type | Meaning |
|---|---|---|
| `category` | `COMPOUND_UPPER`, `COMPOUND_LOWER`, `ISOLATION_UPPER`, `ISOLATION_LOWER`, `CORE` or `BODYWEIGHT` | The category of a category override. It cannot change, so an update does not send it. |
| `exerciseId` | string | The exercise of an exercise override. It must be in the server's catalog. It cannot change, so an update does not send it. |
| `duration` | integer or null | The rest time in whole seconds, 0 or more. A number with a fraction, such as `-0.5` or `90.7`, is rejected rather than cut. Zero turns the wait off. Null clears the override and keeps it; a delete removes it. |

## One setting per user, one override per key

Every resource here has a random UUID, as other resources do, not the user's ID or an ID derived from its key. A resource whose ID is fixed starts again at version 0 when it is deleted and created again, so a stale change sent for the deleted one would pass the version check.

A user has at most one workout setting, one statistics setting, one override for each category and one for each exercise. Two devices that each create one offline push two IDs. A create when the user has a stored one with the same key that the same operation does not delete gets `CONFLICT` with the stored one and its version, and the one that reached the server first stays. An operation that creates two with one key by itself is rejected with 400. An operation may delete the stored one and create a new one, in any order.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is set on a create or missing on an update or delete, a delete has values, a key is missing or unknown, a value is null where it may not be, a favorite or exercise is invalid, or a duration is negative or has a fraction.
3. For a create, if the ID exists, reject the request with 400 when it belongs to another user, and otherwise respond with `CONFLICT` and its version.
4. For an update or delete, reject the request with 400 if the resource does not exist or belongs to another user. If `baseVersion` differs from its version, respond with `CONFLICT` and its version.
5. Respond with `CONFLICT` if the user has a stored resource with a created one's key, as described above.
6. Save the resource. A create starts at version 0 and records every key. An update increases the version by 1 only when a value changes, and records only the keys that changed; a cleared duration is recorded as null. A delete records `DELETE` with version `baseVersion + 1`.

## Pull

```json
{ "resourceType": "STATISTICS_SETTING", "resourceId": "7d3e1b58-0a4c-4f29-b6e8-5c2a9f1d0e73", "version": 1,
  "state": { "favorites": ["muscle:chest", "exercise:plank"] } }
```

Each resource returns the keys of its create.

## Differences from the current client

- The client sends these settings in lowercase types with nested maps: `workout_settings`, `statistics_settings` with `{ "statisticsFavorites": [...] }`, `rest_timer_category_overrides` with `{ "categoryRestSeconds": { "<category>": <seconds> } }` and `rest_timer_exercise_overrides` with `{ "exerciseRestSeconds": { "<exerciseKey>": <seconds> } }`. It must send the types and keys above, with categories in uppercase.
- The client uses the user's ID for the two settings and an ID derived from the user and the key for each override (`keyedSettingsId`). It must create each with a random UUID. The local settings tables keep a single row with `id = 1`, so they need a column for the server resource ID.
- After a `CONFLICT` on a create, drop the create and the pending changes to its ID, and keep the pulled resource.
