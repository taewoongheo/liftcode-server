# Sync push: delete a workout set

**Status.** Describes the delete that the tests in `SyncPushWorkoutSetDeleteTest` cover.

## Request

```json
{
  "resourceType": "WORKOUT_SET",
  "resourceId": "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
  "changeKind": "DELETE",
  "baseVersion": 0,
  "values": null
}
```

A delete sends no values.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is missing, `values` is sent, the set does not exist, or it belongs to another user.
3. If `baseVersion` differs from the set's current version, apply nothing and respond with `CONFLICT` and the current version.
4. Otherwise, check each exercise the operation touches as for creates (`sync-push-workout-set-create.md`, step 5).
5. Delete the set. Deleting the first set of a drop or myo group deletes the sets that point to it through `ON DELETE CASCADE`, without a `DELETE` for each, as deleting a program deletes its items. Send only the first set's `DELETE`.
6. Record the change in `sync_change_log` with kind `DELETE` and the base version plus 1.

Deleting an exercise deletes its sets the same way (`sync-push-workout-exercise-delete.md`). A client that pulls the `DELETE` of an exercise or of the first set of a group deletes the sets below it locally and drops its pending changes to them (see "Conflicts" in `SCHEMA_CHANGES.md`).

## Differences from the current client

- The client deletes sets inside a workout update that leaves them out of `setLists`. The server takes one `WORKOUT_SET` delete per removed set, and only the first set's delete for a group.
