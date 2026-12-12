# Sync push: update a workout

**Status.** Describes the update that the tests in `SyncPushWorkoutUpdateTest` and `SyncPushWorkoutUpdateValidationTest` cover. An update renames a workout. Creates and deletes are described in `sync-push-workout-create.md` and `sync-push-workout-delete.md`.

## Request

Updates use the same endpoint and request shape as creates: `POST /sync/{userId}`.

```json
{
  "deviceId": "6f1c2a7e-3b4d-4c5e-9f60-718293a4b5c6",
  "operations": [
    {
      "operationId": "e7f6a5b4-c3d2-4e1f-8a9b-0c1d2e3f4a5b",
      "occurredAt": "2026-12-09T10:00:00Z",
      "changes": [
        {
          "resourceType": "WORKOUT",
          "resourceId": "5c2e8a41-7d3f-4b96-a1e0-2f4d6b8c9e07",
          "changeKind": "UPDATE",
          "baseVersion": 0,
          "values": { "name": "Upper B" }
        }
      ]
    }
  ]
}
```

| Field | Value for an update |
|---|---|
| `resourceType` | `WORKOUT` |
| `resourceId` | The ID of a workout that exists on the server |
| `changeKind` | `UPDATE` |
| `baseVersion` | The workout's server version that the client last received. The first version is 0. |
| `values` | Every field in the table below, changed or not |

## Values

| Key | Type | Meaning |
|---|---|---|
| `name` | string | The workout's name, 1 to 40 characters after removing surrounding spaces. The user renames the workout by changing it. |

An update sends every field, as a create does, with the current value of each field it does not change (see "Row-level sync" in `SCHEMA_CHANGES.md`). A missing field is an error, not "unchanged".

The server rejects the request with 400 when:

- `values` is missing or leaves out `name`, including `{}`.
- `name` is `null`, blank, or too long.
- a key is not in the table above. This includes `programItemId`: a workout cannot move to another program item.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is missing, the values are invalid, the operation changes the same workout more than once, the workout does not exist, or it belongs to another user.
3. If `baseVersion` differs from the workout's current version, apply nothing and respond with `CONFLICT` and the current version.
4. Otherwise, change the name. The workout's version increases by 1 only when the name changes. An update to the current name is still `APPLIED` and recorded, with the version unchanged and no values. The item and the program keep their versions.
5. Record the change in `sync_change_log` with kind `UPDATE`, the new version, and the fields whose value changed, as the server stored them.

## Response

```json
{
  "results": [
    {
      "operationId": "e7f6a5b4-c3d2-4e1f-8a9b-0c1d2e3f4a5b",
      "status": "APPLIED",
      "sequence": 53,
      "resources": [
        { "resourceType": "WORKOUT", "resourceId": "5c2e8a41-7d3f-4b96-a1e0-2f4d6b8c9e07", "version": 1 }
      ]
    }
  ]
}
```

Pull returns the workout's state with the new name, in the shape described in `sync-push-workout-create.md`.

## Differences from the current client

- The client sends the workout's whole `exerciseList` and `setLists` with every workout change. The server takes only the workout's own fields; exercises and sets are separate resources.
