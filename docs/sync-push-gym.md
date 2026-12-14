# Sync push: create, update and delete a gym

**Status.** Describes the gym sync that the tests in `push/gym/` and `SyncPullTest` cover. A gym holds its name, the equipment it has and the exercises it offers. Its equipment weight settings are a separate resource (`docs/sync-push-gym-equipment-weight-setting.md`).

## Request

Gyms use the same endpoint and request shape as other resources: `POST /sync/{userId}`.

```json
{
  "resourceType": "GYM",
  "resourceId": "0f8c2a51-4a5e-4c0e-9d0a-7b7c3e1f2a10",
  "changeKind": "CREATE",
  "baseVersion": null,
  "values": {
    "name": "Home",
    "equipmentIds": ["barbell", "dumbbells"],
    "exerciseIds": ["barbell_bench_press", "deadlift_barbell"]
  }
}
```

| Change | `baseVersion` | `values` |
|---|---|---|
| `CREATE` | null | Every key |
| `UPDATE` | The gym's server version that the client last received. The first version is 0. | Every key, changed or not |
| `DELETE` | The gym's server version | None |

| Key | Type | Meaning |
|---|---|---|
| `name` | string | 1 to 20 characters without surrounding spaces. The server stores it trimmed. |
| `equipmentIds` | array of strings | The equipment the gym has. Each must be in the server's equipment catalog (`equipment-catalog.json`), at most once. May be empty. |
| `exerciseIds` | array of strings | The exercises the gym offers. Each must be in the server's exercise catalog (`exercise-catalog.json`), at most once. May be empty. |

Both arrays are sets: their order means nothing. The server records and returns them sorted.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is set on a create or missing on an update or delete, a delete has values, a key is missing, the name is invalid, or an ID is unknown or repeated.
3. For a create, if the gym exists, reject the request with 400 when it belongs to another user, and otherwise respond with `CONFLICT` and its version.
4. For an update or delete, reject the request with 400 if the gym does not exist or belongs to another user. If `baseVersion` differs from the gym's version, respond with `CONFLICT` and its version.
5. Save the gym. A create starts at version 0 and records every key. An update increases the version by 1 only when a value changes, and records only the keys that changed; a change to the equipment or exercises alone also increases it. A delete records `DELETE` with version `baseVersion + 1`.

Removing equipment from a gym keeps the equipment's weight setting, as the app does, so the server checks no rule between a gym's equipment and its weight settings. Deleting a gym deletes its weight settings through `ON DELETE CASCADE`, and the client sends and the server records only the gym's `DELETE`.

The server does not keep a user from deleting their last gym. The app blocks it (`FinalGymDeletionError`), and the server leaves that to the app.

## Pull

```json
{ "resourceType": "GYM", "resourceId": "0f8c2a51-4a5e-4c0e-9d0a-7b7c3e1f2a10", "version": 1,
  "state": { "name": "Home", "equipmentIds": ["barbell", "dumbbells"], "exerciseIds": ["barbell_bench_press"] } }
```

## Differences from the current client

- The client sends one `gym` change with `name`, the `availableEquipment` and `exerciseAvailability` maps and the `equipmentConfigs` map, and on update only the changed entries. It must send `GYM` with every key above, the arrays holding the IDs whose flag is on, and send each weight setting as its own `GYM_EQUIPMENT_WEIGHT_SETTING` change.
- The default gym is not part of the gym. It is stored on the user (`SCHEMA_CHANGES.md`, "Default gym").
