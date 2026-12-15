# Sync push: create a workout

**Status.** Describes the create that the tests in `SyncPushWorkoutCreateTest`, `SyncPushWorkoutCreateValidationTest`, `SyncPushProgramDeleteTest`, and `SyncPullTest` cover. Updates and deletes are described in `sync-push-workout-update.md` and `sync-push-workout-delete.md`. The workout's exercises and sets are separate resources (`sync-push-workout-exercise-create.md`, `sync-push-workout-set-create.md`). Standalone workouts, which have no program item, are not supported yet.

## Request

Workouts use the same endpoint and request shape as programs: `POST /sync`. Each workout is its own `WORKOUT` resource with its own version. A workout belongs to one program item, and the program, the item, and the workout can be created in one operation.

```json
{
  "deviceId": "6f1c2a7e-3b4d-4c5e-9f60-718293a4b5c6",
  "operations": [
    {
      "operationId": "a3b2c1d0-e9f8-4a7b-8c6d-5e4f3a2b1c0d",
      "occurredAt": "2026-12-09T09:00:00Z",
      "changes": [
        {
          "resourceType": "PROGRAM",
          "resourceId": "e926299e-6f67-431b-805a-e33fd4c4753c",
          "changeKind": "CREATE",
          "baseVersion": null,
          "values": { "name": "Upper / Lower", "progressStartedAt": "2026-12-09T09:00:00Z" }
        },
        {
          "resourceType": "PROGRAM_ITEM",
          "resourceId": "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d",
          "changeKind": "CREATE",
          "baseVersion": null,
          "values": { "programId": "e926299e-6f67-431b-805a-e33fd4c4753c", "sortKey": "V0" }
        },
        {
          "resourceType": "WORKOUT",
          "resourceId": "5c2e8a41-7d3f-4b96-a1e0-2f4d6b8c9e07",
          "changeKind": "CREATE",
          "baseVersion": null,
          "values": { "programItemId": "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d", "name": "Upper A" }
        }
      ]
    }
  ]
}
```

## Values

| Key | Type | Meaning |
|---|---|---|
| `programItemId` | UUID | The program item the workout belongs to. It exists on the server or is created in the same operation, and has no workout yet. |
| `name` | string | 1 to 40 characters after removing surrounding spaces. The server stores and records the name without its surrounding spaces, so any amount of them fits the column. |

Both keys are required and cannot be null. The workout's exercises and sets are separate resources, so `exerciseList` and `setLists` are rejected as unknown keys.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is not null, a key is missing, null, or unknown, or `name` is too short or too long.
3. If a workout with the same ID exists and belongs to the user, respond with `CONFLICT` and its current version, as program creates do. If it belongs to another user, reject the request with 400.
4. If the item already has a workout that the operation does not change, respond with `CONFLICT` and that workout's version: two devices turned the same rest day into a workout day. A workout that the operation deletes does not count, so an operation can replace an item's workout. If the operation gives the item two workouts by itself, such as two creates, or a rename of the item's workout and a create, it contradicts itself, and the request is rejected with 400.
5. Apply the operation's changes with each parent before its children, whatever order the client sent them in. `SyncResourceType` declares `WORKOUT` after `PROGRAM_ITEM`, so a program is applied first, then its items, then their workouts.
6. When applying the workout, reject the request with 400 if the item does not exist, including one that another device deleted, or belongs to another user.
7. Save the workout at version 0 and record the change in `sync_change_log` with the values as the server stored them. The log lists the changes in the order the server applied them. The item and the program keep their versions.

A conflict in step 3 or 4 applies nothing of the operation, and a missing item fails the whole push with 400, as for program items (`sync-push-program-item-create.md`).

## Storage

`workouts.program_item_id` references the item. It is unique, so an item has at most one workout, and not null, so every workout has an item. A standalone workout is a program with one workout. The item does not reference its workout; a rest day is an item without a workout.

The foreign key has `ON DELETE CASCADE`, as do `workout_exercises.workout_id` and `workout_sets.workout_exercise_id`. Deleting a program deletes its items, their workouts, and the workouts' exercises and sets in the database. The change log records only the program's `DELETE`, and pull returns no state for the deleted workouts.

## Response

```json
{
  "results": [
    {
      "operationId": "a3b2c1d0-e9f8-4a7b-8c6d-5e4f3a2b1c0d",
      "status": "APPLIED",
      "sequence": 52,
      "resources": [
        { "resourceType": "PROGRAM", "resourceId": "e926299e-6f67-431b-805a-e33fd4c4753c", "version": 0 },
        { "resourceType": "PROGRAM_ITEM", "resourceId": "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d", "version": 0 },
        { "resourceType": "WORKOUT", "resourceId": "5c2e8a41-7d3f-4b96-a1e0-2f4d6b8c9e07", "version": 0 }
      ]
    }
  ]
}
```

## Pull state

Pull returns a workout that still exists with this state:

```json
{
  "resourceType": "WORKOUT",
  "resourceId": "5c2e8a41-7d3f-4b96-a1e0-2f4d6b8c9e07",
  "version": 0,
  "deletedAt": null,
  "state": { "programItemId": "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d", "name": "Upper A" }
}
```

## Differences from the current client

- The client sends a workout's exercises and sets inside its values as `exerciseList` and `setLists`. The server takes the workout's own fields only; exercises and sets become separate resources.
- The client links an item to its workout with `workoutId` in the program's `itemList`. The server links the workout to its item with `programItemId`.
- When the client deletes a program, it sends a `WORKOUT` `DELETE` for each of the program's workouts in the same operation. The server deletes them with the program, and the client must send only the program's `DELETE` (see `SCHEMA_CHANGES.md`).

## Known gaps

See `sync-push-workout-delete.md` for the gaps when workouts are deleted with their program.
