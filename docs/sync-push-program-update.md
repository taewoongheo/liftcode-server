# Sync push: update a program

**Status.** Describes the basic update that the tests in `SyncPushProgramUpdateTest` cover. Items under [Undecided](#undecided) are not implemented.

## Request

Updates use the same endpoint and request shape as creates: `POST /sync/{userId}`.

```json
{
  "deviceId": "6f1c2a7e-3b4d-4c5e-9f60-718293a4b5c6",
  "operations": [
    {
      "operationId": "a3b2c1d0-e9f8-4a7b-8c6d-5e4f3a2b1c0d",
      "occurredAt": "2026-12-01T09:00:00Z",
      "changes": [
        {
          "resourceType": "PROGRAM",
          "resourceId": "e926299e-6f67-431b-805a-e33fd4c4753c",
          "changeKind": "UPDATE",
          "baseVersion": 0,
          "values": { "name": "Upper / Lower" }
        }
      ]
    }
  ]
}
```

| Field | Value for an update |
|---|---|
| `resourceType` | `PROGRAM` |
| `resourceId` | The ID of a program that exists on the server |
| `changeKind` | `UPDATE` |
| `baseVersion` | The program's server version that the client last received. The first version is 0. |
| `values` | Only the fields that changed |

## Values

| Key | Type | Sent when |
|---|---|---|
| `name` | string | The user renames the program |
| `progressStartedAt` | ISO-8601 instant | The user restarts the program |

A key that is absent leaves the field unchanged.

```json
{ "name": "Upper / Lower" }
```

```json
{ "progressStartedAt": "2026-12-01T09:00:00Z" }
```

## Server processing

1. If the operation ID was already applied, return the stored result. This works as it does for creates.
2. Load the program and apply each field in `values`.
3. The program's version increases by 1.
4. Record the change in `sync_change_log` with kind `UPDATE`, the new version, and `values` as the client sent them.

## Response

```json
{
  "results": [
    {
      "operationId": "a3b2c1d0-e9f8-4a7b-8c6d-5e4f3a2b1c0d",
      "status": "APPLIED",
      "sequence": 43,
      "resources": [
        {
          "resourceType": "PROGRAM",
          "resourceId": "e926299e-6f67-431b-805a-e33fd4c4753c",
          "version": 1
        }
      ]
    }
  ]
}
```

## Change log entry

```json
[
  {
    "resourceType": "PROGRAM",
    "resourceId": "e926299e-6f67-431b-805a-e33fd4c4753c",
    "changeKind": "UPDATE",
    "version": 1,
    "values": { "name": "Upper / Lower" }
  }
]
```

PostgreSQL stores `changes` as `jsonb`, so the key order in the database can differ.

## Differences from the current client

- The client sends lowercase values such as `program` and `update`.
- When program items change, the client adds `itemList` and `removedItemIds` to the program's values. The server syncs each program item as its own `PROGRAM_ITEM` resource instead.
- The client syncs a restart as a new `program_run` and a `program_state` update. The server represents it as a program update of `progressStartedAt`.

## Undecided

- **Version mismatch.** Return `CONFLICT` with the current version when `baseVersion` differs from it? The Supabase implementation did.
- **Missing base version.** Reject an update whose `baseVersion` is null?
- **Missing resource.** How to answer an update of a program that does not exist? The Supabase implementation used version 0 for "not on the server", but 0 is now the first real version.
- **Another user's resource.** Reject it as creates do?
- **Null values.** `name` cannot be null. Can `progressStartedAt` be cleared to mark the program as not started?
- **Unknown keys and wrong types.** Reject them as creates do?
- **Create and update of the same program in one operation.** See item 2 in `todo.md`.
