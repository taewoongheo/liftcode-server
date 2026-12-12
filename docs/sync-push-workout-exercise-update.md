# Sync push: update a workout exercise

**Status.** Describes the update that the tests in `SyncPushWorkoutExerciseUpdateTest` and `SyncPushWorkoutExerciseUpdateValidationTest` cover. An update moves an exercise within its workout, links it to a neighbor as a superset, or swaps it for another exercise (see "Swaps").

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
          "values": { "exerciseKey": "barbell_bench_press", "sortKey": "k0", "supersetWith": "NONE" }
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
| `values` | Every field in the table below, changed or not |

## Values

| Key | Type | Meaning |
|---|---|---|
| `exerciseKey` | string | The exercise. The user swaps the exercise for another one by changing it (see "Swaps"). It must be in the server's catalog. |
| `sortKey` | string | The exercise's position in its workout. The user moves the exercise by changing it. |
| `supersetWith` | string | `NEXT`, `PREVIOUS`, or `NONE`. The user links or unlinks a superset by changing it (see "Supersets"). |

An update sends every field, as a create does, with the current value of each field it does not change (see "Row-level sync" in `SCHEMA_CHANGES.md`). A missing field is an error, not "unchanged". The server rejects the request with 400 when:

- `values` is missing or leaves out a key, including `{}`.
- a key is `null`, `exerciseKey` is blank or not in the catalog, or `sortKey` is not a canonical fractional index.
- a key is not in the table above. This includes `workoutId`, since an exercise cannot move to another workout.

## Swaps

A swap changes the exercise's `exerciseKey`, and keeps its ID, its position, and its sets. A set must fit what its exercise measures (see "What a set may hold" in `sync-push-workout-set-create.md`), so a swap to an exercise with another tracking type changes, in the same operation, the sets that would not fit:

```
WORKOUT_EXERCISE  UPDATE e1 (base 0)  exerciseKey "plank"       → was barbell_bench_press (WEIGHT_REPS)
WORKOUT_SET       UPDATE s1 (base 0)  DROP → WORKING            → TIME allows WORKING and WARMUP
```

The server checks a workout's exercises and their sets together, as the operation would leave them, so it sees the swap and the set changes at once. Another device may have added a set to e1 that this device has not pulled. If that set does not fit the new exercise, the swap gets `CONFLICT` on that set, and nothing is applied. A device that adds a set to an exercise that another device swapped gets `CONFLICT` on the exercise in the same way.

## Supersets

A superset is a pair of adjacent exercises, and an exercise is in at most one pair (`canConnectSuperset` in the client). Both exercises of a pair store their side: the front one has `supersetWith` `NEXT` and the back one `PREVIOUS`. Linking a pair sends both updates in one operation, and unlinking sends `NONE` for both.

Before it applies an operation, the server checks every workout the operation touches, as the operation would leave it: each `NEXT` is followed by a `PREVIOUS`, and each `PREVIOUS` is preceded by a `NEXT`. Two devices can break this together while each follows it, by changing different exercises, so a version check alone does not catch it (`study/11-write-skew.md`). A broken link gets `CONFLICT` on the other device's exercises involved.

```
server: e2 NEXT "V0", e3 PREVIOUS "k0" (linked by the phone, both at version 1), e5 NONE "s0"

tablet, which has not pulled the link: move e5 between them (e5 sortKey "d0", base 0)
  → e5's version matches, but after the move e2 NEXT would be followed by e5
  → CONFLICT on e2 and e3 (version 1); nothing is applied
```

Two links that share an exercise conflict on that exercise's version before the check. A device that knows the link and moves e5 between the pair sends `NONE` for both in the same operation, which passes the check. After a `CONFLICT`, the client checks the rules on the merged state and drops its own change that breaks them (see "Conflicts" in `SCHEMA_CHANGES.md`), so the link that reached the server first stays.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is missing, the values are invalid, the operation changes the same exercise more than once, the exercise does not exist, or it belongs to another user.
3. If `baseVersion` differs from the exercise's current version, apply nothing and respond with `CONFLICT` and the current version.
4. Otherwise, if a stored exercise in the workout that the operation does not change has the new `sortKey`, respond with `CONFLICT` and that exercise's version, as for program items. A move generates a new key between the neighbors' keys and never takes another exercise's key, so an operation that exchanges the keys of two exercises is a client error: the server writes each change before the next, and the first write fails on the database's unique key with 500.
5. Check each workout the operation touches, as for creates (`sync-push-workout-exercise-create.md`, step 5), and check that every set of a changed exercise fits it (see "Swaps").
6. Replace the three fields with the sent values. The exercise's version increases by 1 only when a value changes. An update to the current values is still `APPLIED` and recorded, with the version unchanged and no values. The workout and the other exercises keep their versions.
7. Record the change in `sync_change_log` with kind `UPDATE`, the new version, and the fields whose value changed, as the server stored them. Linking a pair records `supersetWith` alone for each exercise.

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
- The client swaps an exercise by changing its `exerciseKey`, as the server expects. `resetSetForExerciseSwap` also resets each set's type and group, which the client must send as set updates in the same operation.

