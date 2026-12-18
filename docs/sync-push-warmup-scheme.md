# Sync push: create, update and reset warmup schemes

**Status.** Describes the warmup scheme sync that the tests in `push/warmup/` cover. Warmup steps come in two resource types:

- `WARMUP_SCHEME`: a user's steps for one exercise.
- `WARMUP_DEFAULT_SCHEME`: the user's default steps, used for every exercise without its own scheme.

## Request

Both types use the same endpoint and request shape as other resources: `POST /sync`.

```json
{
  "resourceType": "WARMUP_SCHEME",
  "resourceId": "e8b2d4f1-9a37-4c05-b1e6-3f7a0c2d8b54",
  "changeKind": "CREATE",
  "baseVersion": null,
  "values": {
    "exerciseKey": "barbell_bench_press",
    "steps": [
      { "weightPercentage": 50, "reps": 8 },
      { "weightPercentage": 70, "reps": 3 },
      { "weightPercentage": 85, "reps": null }
    ]
  }
}
```

```json
{
  "resourceType": "WARMUP_DEFAULT_SCHEME",
  "resourceId": "3c9f6a12-7d4e-4b8a-a0f5-2e1d9c7b6a48",
  "changeKind": "CREATE",
  "baseVersion": null,
  "values": {
    "steps": [
      { "weightPercentage": 50, "reps": 5 },
      { "weightPercentage": 75, "reps": 3 }
    ]
  }
}
```

| Change | `baseVersion` | `values` of `WARMUP_SCHEME` | `values` of `WARMUP_DEFAULT_SCHEME` |
|---|---|---|---|
| `CREATE` | null | `exerciseKey` and `steps` | `steps` |
| `UPDATE` | The scheme's server version that the client last received. The first version is 0. | `steps` only | `steps` |
| `DELETE` | The scheme's server version | None | None |

| Key | Type | Meaning |
|---|---|---|
| `exerciseKey` | string | The exercise, which must be in the server's catalog. It cannot change, so an update does not send it. |
| `steps` | array | The steps in order, 1 to 10, so that one scheme adds no more warm-ups than a workout log may hold. An update replaces the whole list. |
| `steps[].weightPercentage` | number | 0 to 100. |
| `steps[].reps` | integer or null | 1 to 9,999, or null for no rep count. |

## Resetting a scheme

Resetting a scheme deletes it. When an exercise's scheme is reset, the app uses the user's default for that exercise. When the default is reset, the app uses its built-in steps (40% × 8, 60% × 5, 80% × 3). Customizing either again creates a new scheme with a new ID.

## One scheme per exercise, one default

Every scheme, the default too, has a random UUID. A resource whose ID is fixed, such as the user's ID, starts again at version 0 when it is deleted and created again. A stale change sent for the deleted scheme would then apply to the new one.

A user has at most one scheme for each exercise and one default. The database enforces both: `warmup_schemes` has a unique key on `(user_id, exercise_key)`, and `warmup_default_schemes` has a unique `user_id`. Two devices that each customize the same exercise, or the default, offline push two IDs. Sync gets there before the database does. A create gets `CONFLICT` with the stored scheme and its version when the user already has a scheme for the same `exerciseKey`, or already has a default, and the same operation neither deletes nor updates that stored scheme. The scheme that reached the server first stays. An operation that creates two schemes for one exercise, or two defaults, by itself is rejected with 400. So is an operation that updates the stored scheme and creates another for the same exercise: the update's base version matched, so the client saw the stored scheme and its key, and a pull would show it nothing new. An operation may reset a scheme and create a new one, in any order.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 in any of these cases:
   - `baseVersion` is set on a create, or missing on an update or delete.
   - A delete has values.
   - A key is missing or unknown.
   - `exerciseKey` is not in the catalog.
   - A step is missing or out of range.
3. For a create, if the scheme exists, reject the request with 400 when it belongs to another user, and otherwise respond with `CONFLICT` and its version.
4. For an update or delete, reject the request with 400 if the scheme does not exist or belongs to another user. If `baseVersion` differs from the scheme's version, respond with `CONFLICT` and its version.
5. Respond with `CONFLICT` if the user already has a scheme with a created scheme's key, as described above.
6. Save the scheme:
   - A create starts at version 0 and records its values.
   - An update increases the version by 1 and records `steps` only when the steps change.
   - A delete records `DELETE` with version `baseVersion + 1`.

## Pull

```json
{ "resourceType": "WARMUP_SCHEME", "resourceId": "e8b2d4f1-9a37-4c05-b1e6-3f7a0c2d8b54", "version": 0,
  "state": { "exerciseKey": "barbell_bench_press", "steps": [ { "weightPercentage": 50.0, "reps": 8 } ] } }
{ "resourceType": "WARMUP_DEFAULT_SCHEME", "resourceId": "3c9f6a12-7d4e-4b8a-a0f5-2e1d9c7b6a48", "version": 0,
  "state": { "steps": [ { "weightPercentage": 50.0, "reps": 5 } ] } }
```

## Differences from the current client

- The client sends the default as `warmup_default_steps`, with the user's ID and `{ "defaultWarmupSteps": [...] }`. It must send `WARMUP_DEFAULT_SCHEME` with `{ "steps": [...] }` instead.
- The client sends each exercise's steps as `exercise_warmup_steps`, with an ID derived from the user and the exercise and `{ "warmups": { "<exerciseKey>": { "stepList": [...] } } }`. It must send `WARMUP_SCHEME` with `exerciseKey` and `steps` instead.
- Both types must be created with a random UUID. The client's tables stay split the same way as the server's, but they need a column for the server resource ID.
- The client resets a scheme by sending null steps. It must send a `DELETE`.
- After a `CONFLICT` on a create, the client must drop the create and the pending changes to its ID, and keep the pulled scheme.
