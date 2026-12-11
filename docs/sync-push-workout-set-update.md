# Sync push: update a workout set

**Status.** Describes the update that the tests in `SyncPushWorkoutSetUpdateTest` cover. An update moves a set within its exercise, changes its type or targets, or puts it into or takes it out of a group.

## Request

Updates use the same endpoint and request shape as creates: `POST /sync/{userId}`.

```json
{
  "deviceId": "6f1c2a7e-3b4d-4c5e-9f60-718293a4b5c6",
  "operations": [
    {
      "operationId": "4d5e6f7a-8b9c-4d0e-1f2a-3b4c5d6e7f80",
      "occurredAt": "2026-12-10T12:00:00Z",
      "changes": [
        {
          "resourceType": "WORKOUT_SET",
          "resourceId": "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
          "changeKind": "UPDATE",
          "baseVersion": 0,
          "values": {
            "parentWorkoutSetId": null,
            "sortKey": "V0",
            "setType": "WORKING",
            "targetRepsMin": 5,
            "targetRepsMax": 5,
            "targetDurationSeconds": null,
            "targetDistance": null
          }
        }
      ]
    }
  ]
}
```

## Values

An update sends every key of a create except `workoutExerciseId`, changed or not, as every update does (see "Row-level sync" in `SCHEMA_CHANGES.md`). Since nothing is left out, null means empty: sending `parentWorkoutSetId` as null takes the set out of its group, and sending a target as null clears it. The keys that may be null in a create may be null here.

The server rejects the request with 400 when a key is missing, a key that cannot be null is null, a value is out of range as for creates, or `workoutExerciseId` is sent: a set cannot move to another exercise.

Taking a set out of a group makes it a set without a parent. A `DROP` or `MYO` set without a parent is the first set of a new group, which may have no other set.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is missing, the values are invalid, the set does not exist, or it belongs to another user.
3. If `baseVersion` differs from the set's current version, apply nothing and respond with `CONFLICT` and the current version.
4. Otherwise, check the `sortKey`, the limit, and the groups as for creates (`sync-push-workout-set-create.md`, steps 4 and 5).
5. Replace the set's values. When applying, reject the request with 400 if the set does not fit its exercise, or if its new parent does not exist yet. The version increases by 1 only when a value changes.
6. Record the change in `sync_change_log` with kind `UPDATE`, the new version, and the fields whose value changed. A cleared field is recorded as null:

   ```json
   { "parentWorkoutSetId": null }
   ```

## Response

```json
{
  "results": [
    {
      "operationId": "4d5e6f7a-8b9c-4d0e-1f2a-3b4c5d6e7f80",
      "status": "APPLIED",
      "sequence": 64,
      "resources": [
        { "resourceType": "WORKOUT_SET", "resourceId": "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d", "version": 1 }
      ]
    }
  ]
}
```

## Differences from the current client

- The client sends a set edit as a workout update with the whole `setLists`. The server takes one `WORKOUT_SET` update for each changed set, with all of its fields.
