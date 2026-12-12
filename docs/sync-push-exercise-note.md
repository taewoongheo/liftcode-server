# Sync push: create and update an exercise note

**Status.** Describes the exercise note sync that the tests in `push/exercisenote/` and `SyncPullTest` cover. A user has at most one note on each catalog exercise. A note has a create and an update, and no delete.

## Request

Notes use the same endpoint and request shape as other resources: `POST /sync/{userId}`.

```json
{
  "resourceType": "EXERCISE_NOTE",
  "resourceId": "3b9f6c2e-8d14-4a7b-b0e5-91c4f2a7d630",
  "changeKind": "CREATE",
  "baseVersion": null,
  "values": { "exerciseKey": "barbell_bench_press", "note": "Keep elbows tucked" }
}
```

| Change | `baseVersion` | `values` |
|---|---|---|
| `CREATE` | null | `exerciseKey` and `note` |
| `UPDATE` | The note's server version that the client last received. The first version is 0. | `note` only |

| Key | Type | Meaning |
|---|---|---|
| `exerciseKey` | string | The exercise. It must be in the server's catalog (`exercise-catalog.json`). It cannot change, so an update does not send it. |
| `note` | string or null | The note, 1 to 500 characters without surrounding spaces. Null means the user cleared the note. An empty string is rejected. |

## The note's ID and the exercise key

A note has a random UUID, as other resources do. Two devices that each write a note for one exercise offline push two IDs for one key. A create for an exercise that already has a stored note gets `CONFLICT` with that note and its version, and the note that reached the server first stays. An operation that creates two notes for one exercise by itself is rejected with 400. A create whose ID is taken also gets `CONFLICT`, or 400 when the note with that ID belongs to another user.

Notes used to have an ID derived from the user and the exercise key, which the database checked. With a derived ID, any resource that is deleted and created again gets the same ID with its version back at 0, so a stale change sent for the deleted one passes the version check. Notes are never deleted, but every resource now uses a random ID and checks its key, so one scheme covers them all.

## Clearing a note

The client has no way to delete a note: the user clears its text and saves. Clearing sends an update with `note` null, and the server keeps the row with a null note. A note is deleted only when its user is deleted, through `ON DELETE CASCADE` on `user_id`. A `DELETE` is rejected with 400.

A device that clears a note before it reaches the server sends a create with `note` null, which the server accepts.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if the change kind is not `CREATE` or `UPDATE`, `baseVersion` is set on a create or missing on an update, a key is missing or unknown, `exerciseKey` is not in the catalog, or `note` is not null and not 1 to 500 characters.
3. For a create, if the note exists, reject the request with 400 when it belongs to another user, and otherwise respond with `CONFLICT` and its version.
4. For an update, reject the request with 400 if the note does not exist or belongs to another user. If `baseVersion` differs from the note's version, respond with `CONFLICT` and its version.
5. Respond with `CONFLICT` if the user has a stored note on a created note's exercise, as described above.
6. Save the note. A create starts at version 0 and records both values. An update increases the version by 1 only when the note changes, and records `note` only when it changes; a cleared note is recorded as null.


## Pull

Pull returns a note's state with both values, null for a cleared note:

```json
{ "resourceType": "EXERCISE_NOTE", "resourceId": "3b9f6c2e-8d14-4a7b-b0e5-91c4f2a7d630", "version": 1,
  "state": { "exerciseKey": "plank", "note": null } }
```

## Differences from the current client

- The client sends every changed note as one `exercise_notes` change with the values `{ "exerciseNotes": { "<exerciseKey>": "<note>" } }`. It must send `EXERCISE_NOTE` with `exerciseKey` and `note` for a create, and `note` alone for an update.
- Create a new note with a random UUID instead of the derived one. Existing notes keep their derived IDs, which the server accepts as any other UUID.
- After a `CONFLICT` on a create, drop the create and the pending changes to its ID, and keep the pulled note.
