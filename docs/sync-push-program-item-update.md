# Sync push: update a program item

**Status.** Describes the update that the tests in `SyncPushProgramItemUpdateTest` and `SyncPushProgramItemUpdateValidationTest` cover. An update moves an item within its program. Deletes are described in `sync-push-program-item-delete.md`.

## Request

Updates use the same endpoint and request shape as creates: `POST /sync/{userId}`.

```json
{
  "deviceId": "6f1c2a7e-3b4d-4c5e-9f60-718293a4b5c6",
  "operations": [
    {
      "operationId": "c5d4e3f2-a1b0-4c9d-8e7f-6a5b4c3d2e1f",
      "occurredAt": "2026-12-08T10:00:00Z",
      "changes": [
        {
          "resourceType": "PROGRAM_ITEM",
          "resourceId": "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d",
          "changeKind": "UPDATE",
          "baseVersion": 0,
          "values": { "sortKey": "k0" }
        }
      ]
    }
  ]
}
```

| Field | Value for an update |
|---|---|
| `resourceType` | `PROGRAM_ITEM` |
| `resourceId` | The ID of an item that exists on the server |
| `changeKind` | `UPDATE` |
| `baseVersion` | The item's server version that the client last received. The first version is 0. |
| `values` | Every field in the table below, changed or not |

## Values

| Key | Type | Meaning |
|---|---|---|
| `sortKey` | string | The item's position in its program. The user moves the item by changing it. |

An update sends every field, as a create does, with the current value of each field it does not change (see "Row-level sync" in `SCHEMA_CHANGES.md`). A missing field is an error, not "unchanged".

The client generates the new key at a random point between the keys of the item's new neighbors, as for a create (see "Fractional indexing for ordered items" in `SCHEMA_CHANGES.md`). Moving an item changes only that item. The program and the other items keep their keys and versions.

The server rejects the request with 400 when:

- `values` is missing or leaves out `sortKey`, including `{}`.
- `sortKey` is `null` or not a canonical fractional index.
- a key is not in the table above. This includes `programId`: an item cannot move to another program.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is missing, the values are invalid, the operation changes the same item more than once, the item does not exist, or it belongs to another user.
3. If `baseVersion` differs from the item's current version, apply nothing and respond with `CONFLICT` and the current version, as program updates do.
4. Otherwise, if a stored item in the program that the operation does not change has the new `sortKey`, respond with `CONFLICT` and that item's version, as for creates.
5. Change the key. The item's version increases by 1 only when the key changes. An update to the current key is still `APPLIED` and recorded, with the version unchanged and no values.
6. Record the change in `sync_change_log` with kind `UPDATE`, the new version, and the fields whose value changed, as the server stored them. A `sortKey` sent as the number `123` is recorded as the string `"123"`, as it is stored.

The server checks step 4 before it writes anything of the operation, so a conflict applies nothing of it, as for creates (`sync-push-program-item-create.md`).

## Response

```json
{
  "results": [
    {
      "operationId": "c5d4e3f2-a1b0-4c9d-8e7f-6a5b4c3d2e1f",
      "status": "APPLIED",
      "sequence": 52,
      "resources": [
        { "resourceType": "PROGRAM_ITEM", "resourceId": "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d", "version": 1 }
      ]
    }
  ]
}
```

Pull returns the item's state with the new key, in the shape described in `sync-push-program-item-create.md`.

## Differences from the current client

- The client sends a reorder as a program update with the whole `itemList`, and renumbers every item's integer `position`. The server takes one `PROGRAM_ITEM` update for the moved item only.
- The client sets an item's `workoutId` in the same `itemList` when it turns a rest day into a workout day or back. The server rejects `workoutId`; a workout names its item, so the client creates or deletes the `WORKOUT` instead (`sync-push-workout-create.md`, `sync-push-workout-delete.md`).
