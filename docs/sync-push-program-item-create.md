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

Both keys are required and cannot be null. An item does not reference its workout; a workout references its item with `programItemId` (see `sync-push-workout-create.md`).

The client generates the key at a random point between the keys of the item's neighbors, not at their midpoint (see "Fractional indexing for ordered items" in `SCHEMA_CHANGES.md`). The server only checks that the key is canonical: at least two base-62 digits, not `00`, and no trailing `0` beyond the first two digits.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is not null, a key is missing, null, or unknown, `sortKey` is not canonical, or the change kind is not `CREATE`.
3. If an item with the same ID exists and belongs to the user, respond with `CONFLICT` and its current version, as program creates do. If it belongs to another user, reject the request with 400.
4. Apply the operation's changes with each parent before its children, whatever order the client sent them in. The order follows the declaration order of `SyncResourceType`, so a program is applied before its items.
5. When applying the item, reject the request with 400 if the program does not exist, including one that another device deleted, or belongs to another user, or if another item in the program already has the same `sortKey`. An earlier item in the same operation counts.
6. Save the item at version 0 and record the change in `sync_change_log` with the values as the server stored them. A `sortKey` sent as the number `123` is recorded as the string `"123"`, as it is stored. The log lists the changes in the order the server applied them.

A rejection in step 5 happens after earlier changes in the push were written. It throws, so the whole push is rolled back, as for every 400. A rejection cannot be returned as `CONFLICT`, because `CONFLICT` keeps the operations applied before it.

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

- A duplicate `sortKey` fails the whole push with 400, so the client's queue stops at that operation. Random keys make this rare.
