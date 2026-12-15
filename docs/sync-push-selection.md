# Sync push: selected program and default gym

**Status.** Describes the sync of `PROGRAM_SELECTION` and `GYM_SELECTION` that the tests in `SyncPushProgramSelectionTest` and `SyncPushGymSelectionTest` cover. Each has a create and an update, and no delete.

## Request

These resources use the same endpoint and request shape as other resources: `POST /sync`.

```json
{
  "resourceType": "PROGRAM_SELECTION",
  "resourceId": "0b7d4c52-93ae-4f18-8d26-5e1c7a90f3b4",
  "changeKind": "UPDATE",
  "baseVersion": 0,
  "values": { "programId": "e926299e-6f67-431b-805a-e33fd4c4753c" }
}
```

| Resource | Key | Meaning |
|---|---|---|
| `PROGRAM_SELECTION` | `programId` | The program the user is following. Null when none is selected. |
| `GYM_SELECTION` | `gymId` | The user's default gym. Null when none is selected. |

| User action | Change |
|---|---|
| First selection | `CREATE` |
| Select another program or gym, or none | `UPDATE` of the same row |
| Delete the selected program or gym | Only the `DELETE` of the program or gym |

There is no active flag. The program that the row references is the active one.

## Storage

```
users <- programs <- program_selections
  ^---------------------- user_id (unique)
```

`program_selections` and `gym_selections` each have a random `id`, a unique `user_id`, and a nullable `program_id` or `gym_id`. The unique `user_id` gives a user at most one selection.

The selection was first kept in `users.program_id` and `users.default_gym_id`. `programs.user_id` already references `users`, so the two tables referenced each other, and no fixed apply order worked: selecting a new program needs the program applied first, and clearing the selection of a deleted one needs the user applied first. With a table of its own, a selection references only tables above it and follows the same order as every other child.

A flag on `programs` was rejected. Changing the selection would change two rows, and renaming a program on one device would conflict with selecting it on another.

## Deleting the selected program or gym

The foreign key has `ON DELETE SET NULL`. The row stays, its version does not change, and the change log records only the `DELETE` of the program or gym. Each device empties its own selection when it receives that `DELETE`.

Other children use `ON DELETE CASCADE`. A selection cannot, because unlike them it can move to another parent:

```
Phone:  deletes program A, which is selected
Tablet: offline, selects program B            -> UPDATE of the same selection row
```

If the delete had removed the row, the tablet's update would name a missing row and fail with 400 on every sync, since nothing in the change log tells the tablet that the row is gone. With the row kept and its version unchanged, the update applies.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is set on a create or missing on an update, the key is missing or not a UUID, or the change is a `DELETE`.
3. For a create, if the ID exists, reject the request with 400 when it belongs to another user, and otherwise respond with `CONFLICT` and its version.
4. For an update, reject the request with 400 if the selection does not exist or belongs to another user. If `baseVersion` differs from its version, respond with `CONFLICT` and its version.
5. For a create, respond with `CONFLICT` and the stored selection if the user already has one. Two devices that each make the first selection offline push two IDs, and the one that reached the server first stays. An operation that creates two by itself is rejected with 400.
6. When applying the selection, reject the request with 400 if the program or gym does not exist, including one that another device deleted, or belongs to another user. Programs and gyms are applied first, so one operation can create a program and select it, in any order.
7. Skip the selection and record nothing for it if the same operation deletes the program or gym it selects. A skipped create stores no row, so a later update of that selection gets 400. Send the two in separate operations.
8. Save the selection. A create starts at version 0. An update increases the version by 1 only when the selection changes.

## Pull

```json
{ "resourceType": "PROGRAM_SELECTION", "resourceId": "0b7d4c52-93ae-4f18-8d26-5e1c7a90f3b4", "version": 1,
  "state": { "programId": "e926299e-6f67-431b-805a-e33fd4c4753c" } }
```

## Differences from the current client

See "Selected program and default gym" in `SCHEMA_CHANGES.md`.
