# Sync push: update a program

**Status.** Describes the update that the tests in `SyncPushProgramUpdateTest` and `SyncPushProgramUpdateValidationTest` cover.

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
          "values": { "name": "Upper / Lower", "progressStartedAt": "2026-11-26T09:00:00Z" }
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
| `values` | Every field in the table below, changed or not |

## Values

| Key | Type | Meaning |
|---|---|---|
| `name` | string | The program's name. The user renames the program by changing it. |
| `progressStartedAt` | ISO-8601 instant | When the program's progress started. The user restarts the program by changing it. The server keeps it to the microsecond and cuts finer digits, so the recorded change and a pull show the stored time. |

An update sends every field, as a create does, with the current value of each field it does not change (see "Row-level sync" in `SCHEMA_CHANGES.md`). A missing field is an error, not "unchanged". The server rejects the request with 400 when:

- `values` is missing or leaves out a key, including `{}`.
- a key is sent as `null`, or as a value that reads as `null`, such as `""` for `progressStartedAt`. Neither field can be cleared.
- `name` is empty or longer than 50 characters after removing surrounding spaces. Creates are checked the same way, and both store and record the name without its surrounding spaces.
- a key is not in the table above, or its value has the wrong type. Creates are rejected the same way.

A restart sends the current name:

```json
{ "name": "Upper / Lower", "progressStartedAt": "2026-12-01T09:00:00Z" }
```

## Server processing

1. If the operation ID was already applied, return the stored result. This works as it does for creates.
2. Reject the request with 400 if `baseVersion` is missing, the operation changes the same program more than once, the program does not exist, or it belongs to another user. A program that another device deleted does not exist either (see [Missing program](#missing-program)).
3. If `baseVersion` differs from the program's current version, apply nothing and respond with `CONFLICT` (see [Conflict](#conflict)).
4. Otherwise, replace both fields with the sent values. The program's version increases by 1 only when a stored field changes. An update whose values equal the stored values is still `APPLIED` and recorded in the change log, with the version unchanged and no values (see item 6 in `todo.md`).
5. Record the change in `sync_change_log` with kind `UPDATE`, the new version, and the fields whose value changed, as the server stored them. A pull reads these keys as the fields the server changed. A value that Jackson converts, such as the number `123` sent as `name`, is recorded as the stored string `"123"`, so the logged change matches the program's state in pull.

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

## Conflict

A `baseVersion` that differs from the current version means the client edited a state it no longer has. Another device changed the program after the client last received it. Applying the update would silently overwrite that change, so the server rejects the whole operation and returns the current version.

```json
{
  "results": [
    {
      "operationId": "a3b2c1d0-e9f8-4a7b-8c6d-5e4f3a2b1c0d",
      "status": "CONFLICT",
      "sequence": null,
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

The server stops at the first conflicting operation, as it does for creates. The program and the change log stay unchanged.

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

## Missing program

The server rejects an update of a missing program with 400 `Program not found`, whether the program never existed or another device deleted it. The server keeps no record of deleted rows apart from the change log, so it does not tell the two apart. A device learns about a delete from pull, which returns the `DELETE` entry in the change log (see `sync-push-program-delete.html`).

The Supabase implementation returned `CONFLICT` with version 0 for "not on the server", but 0 is now the first real version.
