# Sync push: create a program item

**Status.** Describes the create that the tests in `SyncPushProgramItemCreateTest`, `SyncPushProgramItemCreateValidationTest`, and `SyncPullTest` cover. Updates and deletes are described in `sync-push-program-item-update.md` and `sync-push-program-item-delete.md`.

## Request

Program items use the same endpoint and request shape as programs: `POST /sync/{userId}`. Each item is its own `PROGRAM_ITEM` resource with its own version. A program and its items can be created in one operation.

```json
{
  "deviceId": "6f1c2a7e-3b4d-4c5e-9f60-718293a4b5c6",
  "operations": [
    {
      "operationId": "a3b2c1d0-e9f8-4a7b-8c6d-5e4f3a2b1c0d",
      "occurredAt": "2026-12-08T09:00:00Z",
      "changes": [
        {
          "resourceType": "PROGRAM",
          "resourceId": "e926299e-6f67-431b-805a-e33fd4c4753c",
          "changeKind": "CREATE",
          "baseVersion": null,
          "values": { "name": "Upper / Lower", "progressStartedAt": "2026-12-08T09:00:00Z" }
        },
        {
          "resourceType": "PROGRAM_ITEM",
          "resourceId": "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d",
          "changeKind": "CREATE",
          "baseVersion": null,
          "values": { "programId": "e926299e-6f67-431b-805a-e33fd4c4753c", "sortKey": "V0" }
        }
      ]
    }
  ]
}
```

## Values

| Key | Type | Meaning |
|---|---|---|
| `programId` | UUID | The item's program. It exists on the server or is created in the same operation. |
| `sortKey` | string | The item's position in the program, as a fractional index. Items sort in ascending key order. |

Both keys are required and cannot be null. A program has at most 14 items, as the client's editor allows. An item does not reference its workout; a workout references its item with `programItemId` (see `sync-push-workout-create.md`).

The client generates the key at a random point between the keys of the item's neighbors, not at their midpoint (see "Fractional indexing for ordered items" in `SCHEMA_CHANGES.md`). The server only checks that the key is canonical: at least two base-62 digits, not `00`, and no trailing `0` beyond the first two digits.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is not null, a key is missing, null, or unknown, `sortKey` is not canonical, or the change kind is not `CREATE`.
3. If an item with the same ID exists and belongs to the user, respond with `CONFLICT` and its current version, as program creates do. If it belongs to another user, reject the request with 400.
4. If a stored item in the program already has the `sortKey`, respond with `CONFLICT` and that item's version: another device put an item at the same key while this device was offline. An item that the operation changes does not count, because a client generates a new key between the keys it knows and never reuses one of them.
5. Count the items of each program the operation touches, as the operation would leave them. If a program would have more than 14, respond with `CONFLICT` and the versions of its stored items that the operation does not change: two devices each added items offline. This holds even when the operation's new items alone pass the limit, as long as the program has a stored item that the operation does not change. Only when the operation changes every item of the program does it pass the limit on its own, and the request is rejected with 400.
6. Apply the operation's changes with each parent before its children, whatever order the client sent them in. The order follows the declaration order of `SyncResourceType`, so a program is applied before its items. The server writes each change before it applies the next, so an item can take the key of an item deleted earlier in the operation.
7. When applying the item, reject the request with 400 if the program does not exist, including one that another device deleted, or belongs to another user.
8. Save the item at version 0 and record the change in `sync_change_log` with the values as the server stored them. A `sortKey` sent as the number `123` is recorded as the string `"123"`, as it is stored. The log lists the changes in the order the server applied them.

The server finds a conflict in steps 3 to 5 before it writes anything of the operation, so it applies nothing of the operation, and the operations before it stay applied, as for every `CONFLICT`. Two items of the operation with the same key are a client bug, and the database's unique key fails the push with 500.

A missing parent fails the whole push with 400. A device pulls a parent's `DELETE` before it pushes and drops its pending changes below that parent, so this happens only when the delete lands between the device's pull and push, and the next sync pulls the `DELETE` (see "Conflicts" in `SCHEMA_CHANGES.md`).

## Response

```json
{
  "results": [
    {
      "operationId": "a3b2c1d0-e9f8-4a7b-8c6d-5e4f3a2b1c0d",
      "status": "APPLIED",
      "sequence": 51,
      "resources": [
        { "resourceType": "PROGRAM", "resourceId": "e926299e-6f67-431b-805a-e33fd4c4753c", "version": 0 },
        { "resourceType": "PROGRAM_ITEM", "resourceId": "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d", "version": 0 }
      ]
    }
  ]
}
```

## Pull state

Pull returns an item that still exists with this state:

```json
{
  "resourceType": "PROGRAM_ITEM",
  "resourceId": "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d",
  "version": 0,
  "deletedAt": null,
  "state": { "programId": "e926299e-6f67-431b-805a-e33fd4c4753c", "sortKey": "V0" }
}
```

## Differences from the current client

- The client sends items inside the program's values as `itemList` with integer `position`, and `removedItemIds` on update. The server takes one `PROGRAM_ITEM` change per item with a string `sortKey`.
- The client links a workout to an item with `workoutId`, and a rest day has a null `workoutId`. The server rejects `workoutId`: a workout names its item instead, and a rest day is an item without a workout.

## Known gaps

- The current client sends a change again after a `CONFLICT` without generating a new key, so a duplicate `sortKey` stops its queue with `SyncConflictStalledError`. Random keys make this rare.
