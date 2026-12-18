# Sync push: create a workout log

**Status.** Describes the workout log sync that the tests in `push/workoutlog/` and `SyncPullTest` cover. A workout log records a completed workout with the exercises and sets the user did. It is created once, when the user completes the workout, and is never changed or deleted. It is deleted only with its user.

## Request

Logs use the same endpoint and request shape as other resources: `POST /sync`. A completed workout sends one change, with its exercises and sets inside it.

```json
{
  "resourceType": "WORKOUT_LOG",
  "resourceId": "5e7a1c94-2f6b-4b0d-8e3a-c19d2f7b6a01",
  "changeKind": "CREATE",
  "baseVersion": null,
  "values": {
    "sourceWorkoutId": "0b9d4e21-7c3f-4a85-b612-3e8f1a9c7d40",
    "workoutNameSnapshot": "Push Day",
    "startedAt": "2026-12-12T09:00:00Z",
    "completedAt": "2026-12-12T10:05:00Z",
    "durationSeconds": 3600,
    "notes": "",
    "programId": "3c2e8f17-9a4d-4e6b-b0f5-7d1a2c8e9b36",
    "programItemId": "e6a14b03-5d8c-4f72-91e0-2b7c6d3f8a59",
    "programNameSnapshot": "PPL",
    "itemPositionSnapshot": 0,
    "exerciseList": [
      {
        "id": "9f3b6d21-4e8a-4c17-a05b-1d7e2f9c3b84",
        "exerciseKey": "barbell_bench_press",
        "trackingType": "WEIGHT_REPS",
        "supersetWithNext": false,
        "setList": [
          { "id": "7d4e2a18-3c9f-4b65-8a07-e1f6b2d9c3a4", "parentSetLogId": null, "setType": "DROP",
            "actualWeight": 50.0, "actualWeightUnit": "KG", "actualReps": 10, "actualRir": 1,
            "actualDurationSeconds": null, "actualDistance": null },
          { "id": "b2c8f461-0e7a-4d39-95b3-6a1d4c7e2f08", "parentSetLogId": "7d4e2a18-3c9f-4b65-8a07-e1f6b2d9c3a4",
            "setType": "DROP", "actualWeight": 40.0, "actualWeightUnit": "KG", "actualReps": 8, "actualRir": 0,
            "actualDurationSeconds": null, "actualDistance": null }
        ]
      }
    ]
  }
}
```

Every key is required; a nullable one is sent as null.

| Key | Type | Meaning |
|---|---|---|
| `sourceWorkoutId` | UUID | The workout the user did. A plain value, not a reference, so the log outlives the workout. |
| `workoutNameSnapshot` | string | The workout's name when it was completed, 1 to 40 characters without surrounding spaces. The server stores it trimmed. |
| `startedAt`, `completedAt` | timestamp | When the workout started and ended. `completedAt` is not before `startedAt`. |
| `durationSeconds` | integer | The time the user spent, 0 or more. |
| `notes` | string | The workout's notes, at most 500 characters. May be empty. |
| `programId`, `programItemId`, `programNameSnapshot`, `itemPositionSnapshot` | UUID, UUID, string, integer | The program item the workout was completed from, with the program's name (1 to 50 characters) and the item's position (0 or more) at that time. All four are sent together, or all null for a workout outside a program. Plain values, so the log outlives the program. |
| `exerciseList` | array | The exercises in the order the user did them, at most 20, as in a workout. May be empty. |

| Exercise key | Type | Meaning |
|---|---|---|
| `id` | UUID | Random, used once in all of the user's logs. |
| `exerciseKey` | string | The exercise. It must be in the server's catalog. |
| `trackingType` | string | What the exercise measured when it was done, as in the catalog: `REPS`, `WEIGHT_REPS`, `TIME`, or `TIME_DISTANCE`. |
| `supersetWithNext` | boolean | Whether the exercise was done as a superset with the next one. |
| `setList` | array | The sets in the order the user did them. At most 20 sets that are not warm-ups, as in a workout's exercise, and at most 10 warm-ups, as in a warm-up scheme. May be empty. |

| Set key | Type | Meaning |
|---|---|---|
| `id` | UUID | Random, used once in all of the user's logs. |
| `parentSetLogId` | UUID or null | For a set after the first of a drop or myo group, the group's first set. It must be an earlier set of the same exercise. |
| `setType` | string | `WORKING`, `WARMUP`, `DROP`, `MYO`, or `FAILURE`. |
| `actualWeight` | number or null | 0 or more. |
| `actualWeightUnit` | `KG` or `LB` | The unit of `actualWeight`. |
| `actualReps` | integer or null | 1 to 9,999. |
| `actualRir` | integer or null | 0 to 5. |
| `actualDurationSeconds` | integer or null | 0 or more. |
| `actualDistance` | number or null | 0 or more. |

The order of `exerciseList` and `setList` is the order the server stores and returns. There is no position or sort key in the request: a log is never reordered.

## One resource for the whole log

Other resources, such as a workout's exercises and sets, are each their own resource, because each can be added, changed, or deleted on its own and needs its own version. Nothing changes part of a log: the user completes the workout and the log, its exercises, and its sets are created together. So the log is one resource with its exercises and sets inside it.

This also keeps a log from changing later. A later change can name only the log's ID, which gets `CONFLICT` as a create and 400 as an update or delete. If exercises were their own resources, a later create of an exercise naming the log as its parent would add to a log completed days before.

A log has no version, since nothing changes it. Sync reports version 0 for every log.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if the change kind is not `CREATE`, `baseVersion` is set, a key is missing or unknown, or a value breaks a rule above.
3. If a log with the ID exists, reject the request with 400 when it belongs to another user or is a rest log, and otherwise respond with `CONFLICT` and version 0.
4. Reject the request with 400 if another log already uses one of the exercise or set IDs.
5. Save the log, its exercises, and its sets, and record the create with every value, the names trimmed.

Deleting a user deletes their logs, and the logs' exercises and sets, through `ON DELETE CASCADE`.

## Pull

Pull returns the log as it was created, at version 0, with the exercises and sets in order:

```json
{ "resourceType": "WORKOUT_LOG", "resourceId": "5e7a1c94-2f6b-4b0d-8e3a-c19d2f7b6a01", "version": 0,
  "state": { "sourceWorkoutId": "0b9d4e21-7c3f-4a85-b612-3e8f1a9c7d40", "workoutNameSnapshot": "Push Day",
    "startedAt": "2026-12-12T09:00:00Z", "completedAt": "2026-12-12T10:05:00Z", "durationSeconds": 3600,
    "notes": "", "programId": "3c2e8f17-9a4d-4e6b-b0f5-7d1a2c8e9b36",
    "programItemId": "e6a14b03-5d8c-4f72-91e0-2b7c6d3f8a59", "programNameSnapshot": "PPL",
    "itemPositionSnapshot": 0, "exerciseList": [ ... ] } }
```

## Differences from the current client

- The client sends the program item through a separate `PROGRAM_RUN` update (`workoutCompletions`), since it keeps completions in `program_run_workout_completions`. The server has no program runs and keeps the program fields on the log, so send them in the log's create and stop sending the `PROGRAM_RUN` update.
- `supersetWithNext` is optional in the client's values. Always send it.
- `actualRir` is an integer from 0 to 5. The client stores a number.
- The client can send a `DELETE` for a log (`deleteCompletedSession`), though no screen calls it. Remove it: a log cannot be deleted.
- `sourceWorkoutId` may be null in the client's values. The server requires it, since it does not take workouts outside a program yet.
