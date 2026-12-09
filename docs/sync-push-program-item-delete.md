# Sync push: delete a program item

**Status.** Describes the delete that the tests in `SyncPushProgramItemDeleteTest`, `SyncPushProgramItemDeleteValidationTest`, `SyncPushProgramDeleteTest`, and `SyncPullTest` cover.

An item is deleted in one of two ways:

- The user removes one item from a program. The client sends a `PROGRAM_ITEM` delete for it.
- The user deletes the program. The client sends only the `PROGRAM` delete, and the database deletes the program's items with it.

## Deleting one item

Deletes use the same endpoint and request shape as creates: `POST /sync/{userId}`.

```json
{
  "deviceId": "6f1c2a7e-3b4d-4c5e-9f60-718293a4b5c6",
  "operations": [
    {
      "operationId": "d6e5f4a3-b2c1-4d0e-9f8a-7b6c5d4e3f2a",
      "occurredAt": "2026-12-08T11:00:00Z",
      "changes": [
        {
          "resourceType": "PROGRAM_ITEM",
          "resourceId": "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d",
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
| `resourceType` | `PROGRAM_ITEM` |
| `resourceId` | The ID of an item that exists on the server |
| `changeKind` | `DELETE` |
| `baseVersion` | The item's server version that the client last received |
| `values` | Absent or `null` |

### Server processing

This follows program deletes (`sync-push-program-delete.html`).

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is missing, `values` is present, the operation changes the same item more than once, the item does not exist, or it belongs to another user.
3. If `baseVersion` differs from the item's current version, apply nothing and respond with `CONFLICT` and the current version.
4. Otherwise, delete the item. The program and the other items keep their versions.
5. Record the change in `sync_change_log` with kind `DELETE`, version `baseVersion + 1`, and no values.

The item's sort key is free once the item is deleted. A create later in the same operation can use it.

### Response and change log entry

```json
{
  "results": [
    {
      "operationId": "d6e5f4a3-b2c1-4d0e-9f8a-7b6c5d4e3f2a",
      "status": "APPLIED",
      "sequence": 53,
      "resources": [
        { "resourceType": "PROGRAM_ITEM", "resourceId": "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d", "version": 2 }
      ]
    }
  ]
}
```

```json
[
  {
    "resourceType": "PROGRAM_ITEM",
    "resourceId": "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d",
    "changeKind": "DELETE",
    "version": 2,
    "values": null
  }
]
```

Pull returns the deleted item from this entry, as it does a deleted program: the `DELETE`'s version, `deletedAt` from the operation's `occurredAt`, and no `state`.

## Deleting the program

`program_items.program_id` has `ON DELETE CASCADE`, so deleting a program deletes all of its items, including items that the deleting device never received. The change log gets only the program's `DELETE`. A client deletes the items locally when it applies the program's `DELETE`, as its SQLite schema already does.

Pull returns no state for an item that has neither a row nor a `DELETE`. Its earlier changes stay in the operations.

```
seq 10  PROGRAM_ITEM CREATE i3
seq 11  PROGRAM DELETE P          the database also deletes i3

pull after sequence 9
  operations: seq 10, seq 11
  resources:  P deleted            no state for i3
```

The program's `DELETE` always comes after the item's changes, and pull has no page limit, so it is in the same result.

## Differences from the current client

- The client removes an item by sending the program's `removedItemIds` in a program update. The server takes a `PROGRAM_ITEM` delete instead.
- The client checks that `resources` has a state for every resource the operations changed (`pull/parse-response.ts`). It must accept a missing state for an item that was deleted along with its program.

## Known gaps

- A database created before the cascade keeps the old foreign key, because `ddl-auto=update` does not change it. Recreate the foreign key or rebuild the schema (see `SCHEMA_CHANGES.md`).
- An operation that deletes a program and one of its items fails with 500. See item 10 in `todo.md`.
- Deleting a program does not delete its items' workouts. The database deletes the items, but `program_items.workout_id` points from the item to the workout, so the cascade does not reach the workout. Items have no workout until workouts are synced (item 12 in `todo.md`).
