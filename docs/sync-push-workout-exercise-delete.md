# Sync push: delete a workout exercise

**Status.** Describes the delete that the tests in `SyncPushWorkoutExerciseDeleteTest` and `SyncPushWorkoutExerciseDeleteValidationTest` cover.

An exercise is deleted in one of two ways:

- The user removes the exercise from its workout. The client sends a `WORKOUT_EXERCISE` delete for it.
- The workout is deleted, by itself or with its item or program. The client sends only that parent's `DELETE`, and the database deletes the workout's exercises with it (`sync-push-workout-delete.md`).

In both cases the database also deletes the exercise's sets.

## Deleting one exercise

Deletes use the same endpoint and request shape as creates: `POST /sync/{userId}`.

```json
{
  "deviceId": "6f1c2a7e-3b4d-4c5e-9f60-718293a4b5c6",
  "operations": [
    {
      "operationId": "3c4d5e6f-7a8b-4c9d-8e0f-2a3b4c5d6e7f",
      "occurredAt": "2026-12-10T11:00:00Z",
      "changes": [
        {
          "resourceType": "WORKOUT_EXERCISE",
          "resourceId": "9d4f1b27-3c8e-4a65-b0d2-7e1f3a5c6b84",
          "changeKind": "DELETE",
          "baseVersion": 1
        }
      ]
    }
  ]
}
```

| Field | Value for a delete |
|---|---|
| `resourceType` | `WORKOUT_EXERCISE` |
| `resourceId` | The ID of an exercise that exists on the server |
| `changeKind` | `DELETE` |
| `baseVersion` | The exercise's server version that the client last received |
| `values` | Absent or `null` |

### Server processing

This follows program item deletes (`sync-push-program-item-delete.md`).

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is missing, `values` is present, the operation changes the same exercise more than once, the exercise does not exist, or it belongs to another user.
3. If `baseVersion` differs from the exercise's current version, apply nothing and respond with `CONFLICT` and the current version.
4. Otherwise, delete the exercise with its sets. The workout and the other exercises keep their versions.
5. Record the change in `sync_change_log` with kind `DELETE`, version `baseVersion + 1`, and no values.

The exercise's sort key is free once the exercise is deleted. A create later in the same operation can use it.

When the deleted exercise is in a superset, the client sends `supersetWith` `NONE` for its partner in the same operation. The server does not clear the partner's side itself, and an operation that leaves it linked fails the superset check (`sync-push-workout-exercise-update.md`).

Pull returns the deleted exercise from its `DELETE`: the `DELETE`'s version, `deletedAt` from the operation's `occurredAt`, and no `state`.

## Differences from the current client

- The client removes an exercise by sending the workout's whole `exerciseList` without it. The server takes a `WORKOUT_EXERCISE` delete for the removed exercise only.
