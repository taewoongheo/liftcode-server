# Sync push: create and update an exercise note

**Status.** Describes the exercise note sync that the tests in `push/exercisenote/` and `SyncPullTest` cover. A user has at most one note on each catalog exercise. A note has a create and an update, and no delete.

## Request

Notes use the same endpoint and request shape as other resources: `POST /sync/{userId}`.

```json
{
  "resourceType": "EXERCISE_NOTE",
  "resourceId": "5d41402a-bc4b-2a76-b971-9d911017c592",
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
| `exerciseKey` | string | The exercise. It must be in the server's catalog (`exercise-catalog.json`). It is part of the note's ID, so an update cannot send it. |
| `note` | string or null | The note, 1 to 500 characters without surrounding spaces. Null means the user cleared the note. An empty string is rejected. |

## The note's ID

Every device derives the same ID for a user's note on an exercise: the MD5 digest of `{userId}:exercise_notes:{exerciseKey}`, read as a UUID. The database checks this, and the server rejects a create whose ID is not the derived one with 400. Because the ID is shared, two devices that each write a note for one exercise offline push the same ID, and the later create gets `CONFLICT` with the note's version, as any create of an existing resource does.

## Clearing a note

The client has no way to delete a note: the user clears its text and saves. Clearing sends an update with `note` null, and the server keeps the row with a null note. A note is deleted only when its user is deleted, through `ON DELETE CASCADE` on `user_id`. A `DELETE` is rejected with 400.

A device that clears a note before it reaches the server sends a create with `note` null, which the server accepts.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if the change kind is not `CREATE` or `UPDATE`, `baseVersion` is set on a create or missing on an update, a key is missing or unknown, `exerciseKey` is not in the catalog, or `note` is not null and not 1 to 500 characters.
3. For a create, reject the request with 400 if the ID is not the one derived from the user and the exercise key. If the note exists, respond with `CONFLICT` and its version.
4. For an update, reject the request with 400 if the note does not exist or belongs to another user. If `baseVersion` differs from the note's version, respond with `CONFLICT` and its version.
5. Save the note. A create starts at version 0 and records both values. An update increases the version by 1 only when the note changes, and records `note` only when it changes; a cleared note is recorded as null.

Notes have no rules that span several rows, such as an order or a limit, so they need no rule checker.

## Pull

Pull returns a note's state with both values, null for a cleared note:

```json
{ "resourceType": "EXERCISE_NOTE", "resourceId": "5d41402a-bc4b-2a76-b971-9d911017c592", "version": 1,
  "state": { "exerciseKey": "plank", "note": null } }
```

## Differences from the current client

- The client sends every changed note as one `exercise_notes` change with the values `{ "exerciseNotes": { "<exerciseKey>": "<note>" } }`. It must send `EXERCISE_NOTE` with `exerciseKey` and `note` for a create, and `note` alone for an update.
- Keep deriving the ID from the string `exercise_notes`, although the resource type becomes `EXERCISE_NOTE`. Existing notes on devices already have IDs derived from it.
