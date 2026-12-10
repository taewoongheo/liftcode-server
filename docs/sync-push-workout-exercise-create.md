# Sync push: create a workout exercise

**Status.** Describes the create that the tests in `SyncPushWorkoutExerciseCreateTest`, `SyncPushWorkoutExerciseCreateValidationTest`, and `SyncPullTest` cover. Updates and deletes are described in `sync-push-workout-exercise-update.md` and `sync-push-workout-exercise-delete.md`. Sets are not synced yet.

## Request

Workout exercises use the same endpoint and request shape as program items: `POST /sync/{userId}`. Each exercise is its own `WORKOUT_EXERCISE` resource with its own random UUID and version. A workout and its exercises can be created in one operation.

```json
{
  "deviceId": "6f1c2a7e-3b4d-4c5e-9f60-718293a4b5c6",
  "operations": [
    {
      "operationId": "1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d",
      "occurredAt": "2026-12-10T09:00:00Z",
      "changes": [
        {
          "resourceType": "WORKOUT_EXERCISE",
          "resourceId": "9d4f1b27-3c8e-4a65-b0d2-7e1f3a5c6b84",
          "changeKind": "CREATE",
          "baseVersion": null,
          "values": {
            "workoutId": "5c2e8a41-7d3f-4b96-a1e0-2f4d6b8c9e07",
            "exerciseKey": "bench-press",
            "sortKey": "V0",
            "supersetWith": "NONE"
          }
        }
      ]
    }
  ]
}
```

## Values

| Key | Type | Meaning |
|---|---|---|
| `workoutId` | UUID | The exercise's workout. It exists on the server or is created in the same operation. |
| `exerciseKey` | string | The exercise from the client's exercise catalog, such as `bench-press`. Not blank. |
| `sortKey` | string | The exercise's position in the workout, as a fractional index. Exercises sort in ascending key order. |
| `supersetWith` | string | `NEXT` or `PREVIOUS` when the exercise forms a superset with that neighbor, otherwise `NONE`. See "Supersets" in `sync-push-workout-exercise-update.md`. |

Every key is required and cannot be null. Sets are separate resources, so `sets` is rejected as an unknown key.

The server does not check that a workout has each exercise once. The client allows an exercise once in its editor, but two devices that add the same exercise to a workout offline both keep theirs, and the workout shows it twice until the user removes one (`study/10-deterministic-id-reuse.md`).

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is not null, a key is missing, null, or unknown, `exerciseKey` is blank, `sortKey` is not canonical, or the change kind is not `CREATE`, `UPDATE`, or `DELETE`.
3. If an exercise with the same ID exists and belongs to the user, respond with `CONFLICT` and its current version, as program item creates do. If it belongs to another user, reject the request with 400.
4. Apply the operation's changes with each parent before its children, whatever order the client sent them in. Workouts are applied before their exercises.
5. When applying the exercise, reject the request with 400 if the workout does not exist, including one that another device deleted, or belongs to another user, or if another exercise in the workout already has the same `sortKey`. An earlier exercise in the same operation counts.
6. Save the exercise at version 0 and record the change in `sync_change_log` with the values as the server stored them. The workout keeps its version.

A rejection in step 5 fails the whole push with 400, as for program items.

## Response

```json
{
  "results": [
    {
      "operationId": "1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d",
      "status": "APPLIED",
      "sequence": 61,
      "resources": [
        { "resourceType": "WORKOUT_EXERCISE", "resourceId": "9d4f1b27-3c8e-4a65-b0d2-7e1f3a5c6b84", "version": 0 }
      ]
    }
  ]
}
```

## Pull state

Pull returns an exercise that still exists with this state:

```json
{
  "resourceType": "WORKOUT_EXERCISE",
  "resourceId": "9d4f1b27-3c8e-4a65-b0d2-7e1f3a5c6b84",
  "version": 0,
  "deletedAt": null,
  "state": {
    "workoutId": "5c2e8a41-7d3f-4b96-a1e0-2f4d6b8c9e07",
    "exerciseKey": "bench-press",
    "sortKey": "V0",
    "supersetWith": "NONE"
  }
}
```

## Differences from the current client

- The client sends exercises inside the workout's values as `exerciseList`, with integer `position` and nested sets. The server takes one `WORKOUT_EXERCISE` change per exercise with a string `sortKey`, and sets as their own resources.
- The client stores `supersetWithNext` on the front exercise of a superset only. The server stores `supersetWith` on both exercises.
- The client must accept a pulled workout that has the same exercise twice.

## Known gaps

- A duplicate `sortKey` fails the whole push with 400, so the client's queue stops at that operation. Random keys make this rare.
