# Sync push: delete a workout

**Status.** Describes the delete that the tests in `SyncPushWorkoutDeleteTest`, `SyncPushWorkoutDeleteValidationTest`, `SyncPushProgramDeleteTest`, `SyncPushProgramItemDeleteTest`, and `SyncPullTest` cover.

A workout is deleted in one of three ways:

- The user removes the workout from an item and keeps the item, which becomes a rest day. The client sends a `WORKOUT` delete for it.
- The user removes the item. The client sends only the `PROGRAM_ITEM` delete, and the database deletes the item's workout with it.
- The user deletes the program. The client sends only the `PROGRAM` delete, and the database deletes the program's items and their workouts with it.

In every case the database also deletes the workout's exercises and sets.

## Deleting one workout

Deletes use the same endpoint and request shape as creates: `POST /sync/{userId}`.

```json
{
  "deviceId": "6f1c2a7e-3b4d-4c5e-9f60-718293a4b5c6",
  "operations": [
    {
      "operationId": "f8a7b6c5-d4e3-4f2a-9b0c-1d2e3f4a5b6c",
      "occurredAt": "2026-12-09T11:00:00Z",
      "changes": [
        {
          "resourceType": "WORKOUT",
          "resourceId": "5c2e8a41-7d3f-4b96-a1e0-2f4d6b8c9e07",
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
| `resourceType` | `WORKOUT` |
| `resourceId` | The ID of a workout that exists on the server |
| `changeKind` | `DELETE` |
| `baseVersion` | The workout's server version that the client last received |
| `values` | Absent or `null` |

### Server processing

This follows program item deletes (`sync-push-program-item-delete.md`).

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is missing, `values` is present, the operation changes the same workout more than once, the workout does not exist, or it belongs to another user.
3. If `baseVersion` differs from the workout's current version, apply nothing and respond with `CONFLICT` and the current version.
4. Otherwise, delete the workout with its exercises and sets. The item and the program keep their versions.
5. Record the change in `sync_change_log` with kind `DELETE`, version `baseVersion + 1`, and no values.

Pull returns the deleted workout from its `DELETE`, as it does a deleted program: the `DELETE`'s version, `deletedAt` from the operation's `occurredAt`, and no `state`.

## Deleting the item or the program

`workouts.program_item_id` has `ON DELETE CASCADE`, so deleting an item, or a program and with it its items, deletes their workouts. The change log gets only the item's or the program's `DELETE`, and pull returns no state for the deleted workouts, as for items deleted with their program (`sync-push-program-item-delete.md`).

A client deletes the workouts locally when it applies the item's or the program's `DELETE`. Its SQLite schema does not do this, because `program_items.workout_id` points from the item to the workout (see `SCHEMA_CHANGES.md`).

## Differences from the current client

- When the client deletes a program, it sends a `WORKOUT` delete for each of the program's workouts in the same operation. It must send only the program's `DELETE`.

## Known gaps

- An operation that deletes a program or an item and also its workout fails with 500 (todo item 10). The current client sends this when it deletes a program.
- A user's selected workout (`users.workoutId`) has a foreign key without `ON DELETE`, so deleting a selected workout, or the item or program that holds it, fails with 500 (todo item 7).
