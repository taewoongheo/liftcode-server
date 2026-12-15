# Sync push: create a rest log

**Status.** Describes the rest log sync that `SyncPushRestLogTest` and `SyncPullTest` cover. A rest log records a completed rest day of a program. Like a workout log (`docs/sync-push-workout-log.md`), it is created once, when the user completes the day, and is never changed or deleted. It is deleted only with its user.

## Request

Logs use the same endpoint and request shape as other resources: `POST /sync`. A completed rest day sends one change.

```json
{
  "resourceType": "REST_LOG",
  "resourceId": "c41f7e90-6b2d-4a38-9d15-8e0a3f5c7b62",
  "changeKind": "CREATE",
  "baseVersion": null,
  "values": {
    "completedAt": "2026-12-13T09:00:00Z",
    "programId": "3c2e8f17-9a4d-4e6b-b0f5-7d1a2c8e9b36",
    "programItemId": "a7d03c5e-1f94-4b68-8c27-5e9b0d4f6a13",
    "programNameSnapshot": "PPL",
    "itemPositionSnapshot": 3
  }
}
```

Every key is required, and none may be null.

| Key | Type | Meaning |
|---|---|---|
| `completedAt` | timestamp | When the user completed the rest day. |
| `programId`, `programItemId` | UUID | The program and its rest day. Plain values, not references, so the log outlives the program. |
| `programNameSnapshot` | string | The program's name when the day was completed, 1 to 50 characters without surrounding spaces. The server stores it trimmed. |
| `itemPositionSnapshot` | integer | The rest day's position in the program at that time, 0 or more. |

There is no `startedAt`: a rest day has no start, and the server rejects the key. Only a workout log has one.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if the change kind is not `CREATE`, `baseVersion` is set, a key is missing or unknown, or a value breaks a rule above.
3. If a log with the ID exists, reject the request with 400 when it belongs to another user or is a workout log, and otherwise respond with `CONFLICT` and version 0.
4. Save the log in `training_logs` with type `REST`, and record the create with every value, the name trimmed.

The server does not check that the program or the item exists, or that the item is a rest day, as for a workout log. It also accepts several logs of one rest day, because a program repeats and the user completes the day again in each round.

## Pull

Pull returns the log as it was created, at version 0:

```json
{ "resourceType": "REST_LOG", "resourceId": "c41f7e90-6b2d-4a38-9d15-8e0a3f5c7b62", "version": 0,
  "state": { "completedAt": "2026-12-13T09:00:00Z", "programId": "3c2e8f17-9a4d-4e6b-b0f5-7d1a2c8e9b36",
    "programItemId": "a7d03c5e-1f94-4b68-8c27-5e9b0d4f6a13", "programNameSnapshot": "PPL",
    "itemPositionSnapshot": 3 } }
```

## Differences from the current client

- The client sends a completed rest day as `restCompletions` in a `PROGRAM_RUN` update, along with the end of the run, the next run, and a `PROGRAM_STATE` update (`setRestDayCompleted`, `advanceRepeatingRun`). The server has none of these resources and rejects the operation with 400. Send the `REST_LOG` create alone.
- The client keeps one completion for each run and item, without an ID. Give each completion a random UUID.
