# Sync push: update a workout exercise

**Status.** Describes the update that the tests in `SyncPushWorkoutExerciseUpdateTest` and `SyncPushWorkoutExerciseUpdateValidationTest` cover. An update moves an exercise within its workout, swaps it for another exercise, or links it to a neighbor as a superset.

## Request

Updates use the same endpoint and request shape as creates: `POST /sync/{userId}`.

```json
{
  "deviceId": "6f1c2a7e-3b4d-4c5e-9f60-718293a4b5c6",
  "operations": [
    {
      "operationId": "2b3c4d5e-6f7a-4b8c-9d0e-1f2a3b4c5d6e",
      "occurredAt": "2026-12-10T10:00:00Z",
      "changes": [
        {
          "resourceType": "WORKOUT_EXERCISE",
          "resourceId": "9d4f1b27-3c8e-4a65-b0d2-7e1f3a5c6b84",
          "changeKind": "UPDATE",
          "baseVersion": 0,
          "values": { "exerciseKey": "dumbbell-bench-press" }
        }
      ]
    }
  ]
}
```

| Field | Value for an update |
|---|---|
| `resourceType` | `WORKOUT_EXERCISE` |
| `resourceId` | The ID of an exercise that exists on the server |
| `changeKind` | `UPDATE` |
| `baseVersion` | The exercise's server version that the client last received. The first version is 0. |
| `values` | Only the fields that changed |

## Values

| Key | Type | Sent when |
|---|---|---|
| `sortKey` | string | The user moves the exercise within its workout |
| `exerciseKey` | string | The user swaps the exercise for another one |
| `supersetWith` | string | The user links or unlinks a superset (see "Supersets") |

A swap keeps the exercise's ID and its sets. The client clears the sets when the new exercise has a different tracking type (`swapWorkoutExercise`); it then sends a delete for each set.

The server rejects the request with 400 when:

- a key is `null`, `sortKey` is not a canonical fractional index, or `exerciseKey` is blank.
- `values` is empty (`{}`) or missing.
- a key is not in the table above. This includes `workoutId`: an exercise cannot move to another workout.

## Supersets

A superset is a pair of adjacent exercises, and an exercise is in at most one pair (`canConnectSuperset` in the client). Both exercises of a pair store their side: the front one has `supersetWith` `NEXT` and the back one `PREVIOUS`. Linking a pair sends both updates in one operation, and unlinking sends `NONE` for both.

The server does not check these rules, because two devices can break them together while each follows them. It relies on versions instead: two links that share an exercise both change that exercise, so the later one gets `CONFLICT`.

```
server: e1, e2, e3, all NONE at version 0

phone:  e1 NEXT, e2 PREVIOUS (base 0)  →  APPLIED, e1 and e2 at version 1
tablet: e2 NEXT, e3 PREVIOUS (base 0)  →  CONFLICT on e2 (version 1); e3 is not changed either
```

After the conflict, the client merges its pending changes with the pulled state, and the more recent value of a field wins. That alone would send the tablet's link again and leave e1 `NEXT`, e2 `NEXT`, e3 `PREVIOUS`. So the client checks the workout's supersets after merging and drops its own superset changes that break them (see `SCHEMA_CHANGES.md`). The link that reached the server first stays.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is missing, the values are invalid, the operation changes the same exercise more than once, the exercise does not exist, or it belongs to another user.
3. If `baseVersion` differs from the exercise's current version, apply nothing and respond with `CONFLICT` and the current version.
4. Otherwise, if `sortKey` differs from the exercise's key, reject the request with 400 when another exercise in the workout uses the new key. Changes applied earlier in the same operation count, as for program items.
5. Change the sent fields. The exercise's version increases by 1 only when a value changes. An update to the current values is still `APPLIED` and recorded, with the version unchanged. The workout and the other exercises keep their versions.
6. Record the change in `sync_change_log` with kind `UPDATE`, the new version, and the sent fields as the server stored them.

## Response

```json
{
  "results": [
    {
      "operationId": "2b3c4d5e-6f7a-4b8c-9d0e-1f2a3b4c5d6e",
      "status": "APPLIED",
      "sequence": 62,
      "resources": [
        { "resourceType": "WORKOUT_EXERCISE", "resourceId": "9d4f1b27-3c8e-4a65-b0d2-7e1f3a5c6b84", "version": 1 }
      ]
    }
  ]
}
```

Pull returns the exercise's state with the new values, in the shape described in `sync-push-workout-exercise-create.md`.

## Differences from the current client

- The client sends a reorder, a swap, or a superset change as a workout update with the whole `exerciseList`, and renumbers every exercise's integer `position`. The server takes one `WORKOUT_EXERCISE` update for each changed exercise.
- The client stores `supersetWithNext` on the front exercise only, so a link changes one row. It must send `supersetWith` for both exercises.

## Known gaps

- The server does not check that a swap keeps each exercise once in the workout, as for creates.
