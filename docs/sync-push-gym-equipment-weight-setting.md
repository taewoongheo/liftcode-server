# Sync push: create, update and reset an equipment weight setting

**Status.** Describes the weight setting sync that the tests in `push/gymequipmentweightsetting/` and `SyncPullTest` cover. A weight setting holds the weights a user can pick for one equipment at one gym: ranges, or a bar weight and plates. A gym has at most one setting for each equipment.

## Request

Settings use the same endpoint and request shape as other resources: `POST /sync/{userId}`.

```json
{
  "resourceType": "GYM_EQUIPMENT_WEIGHT_SETTING",
  "resourceId": "6a1d0c7e-2b8f-4e53-9a3c-5f0e8d2b7c41",
  "changeKind": "CREATE",
  "baseVersion": null,
  "values": {
    "gymId": "0f8c2a51-4a5e-4c0e-9d0a-7b7c3e1f2a10",
    "equipmentId": "barbell",
    "activeWeightMethod": "BAR_AND_PLATES",
    "rangeUnit": "KG",
    "barUnit": "KG",
    "barWeight": 20,
    "ranges": [],
    "plateDenominations": [1.25, 2.5, 5, 10, 20]
  }
}
```

| Change | `baseVersion` | `values` |
|---|---|---|
| `CREATE` | null | Every key |
| `UPDATE` | The setting's server version that the client last received. The first version is 0. | Every key except `gymId` and `equipmentId`, changed or not |
| `DELETE` | The setting's server version | None |

| Key | Type | Meaning |
|---|---|---|
| `gymId` | UUID | The user's gym. It cannot change. |
| `equipmentId` | string | The equipment. It must be in the server's equipment catalog and support weight settings. It cannot change. |
| `activeWeightMethod` | `RANGE` or `BAR_AND_PLATES` | The method the app uses. |
| `rangeUnit`, `barUnit` | `KG` or `LB` | The units of the ranges, and of the bar weight and plates. |
| `barWeight` | number or null | The bar weight. Sent together with at least one plate, or null with no plates. |
| `ranges` | array | `{ "position", "minWeight", "maxWeight", "increment" }` for each range. Positions are distinct integers from 0 and may have gaps. |
| `plateDenominations` | array of numbers | The plate weights, each once. Their order means nothing. |

A setting keeps the values of the method that is not active, so switching back restores them.

## The setting's ID and the equipment key

A setting has a random UUID, as other resources do. Two devices that each set up the same equipment at one gym offline push two IDs for one key. A create whose gym and equipment already have a stored setting, which the same operation does not delete, gets `CONFLICT` with that setting and its version, and the setting that reached the server first stays. An operation that creates two settings for one gym and equipment by itself is rejected with 400.

Resetting a setting to the app's defaults deletes it. Setting the equipment up again creates a new setting with a new ID, in the same operation or a later one. Because the new setting has a new ID, an update that another device made to the old one cannot reach it: it is rejected with 400 because the old setting is gone.

## Checks

The server checks a setting as the app's weight editor does (`gym/weight-settings/validation.ts`), comparing weights in kilograms whatever the unit:

- The equipment supports weight settings, and the active method and every method that has values. In the current catalog, equipment that supports weight settings supports both methods.
- The active method has values: at least one range, or a bar weight.
- Each weight is 0 to 500 kg. A range's `maxWeight` is at least its `minWeight`, its increment is at least 0.5 lb, and all ranges together offer at most 5,000 weights.
- A plate weighs at least 0.1 kg.

The server does not check that the gym has the equipment, since removing equipment from a gym keeps its setting.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is set on a create or missing on an update or delete, a delete has values, a key is missing or invalid, or the values fail a check above. A create is checked against its equipment here; an update is checked against the stored setting's equipment in the next steps.
3. For a create, if the setting exists, reject the request with 400 when it belongs to another user, and otherwise respond with `CONFLICT` and its version.
4. For an update or delete, reject the request with 400 if the setting does not exist or belongs to another user. If `baseVersion` differs from the setting's version, respond with `CONFLICT` and its version.
5. Check the equipment key as described above.
6. Save the setting. A create rejects with 400 a gym that does not exist or belongs to another user, starts at version 0 and records every key. An update increases the version by 1 only when a value changes, and records only the keys that changed. A delete records `DELETE` with version `baseVersion + 1`.

Within an operation, the server applies gym changes before setting changes, so a gym and its settings can be created in one operation.

## Pull

Pull returns ranges in position order and plates in ascending order:

```json
{ "resourceType": "GYM_EQUIPMENT_WEIGHT_SETTING", "resourceId": "6a1d0c7e-2b8f-4e53-9a3c-5f0e8d2b7c41", "version": 0,
  "state": { "gymId": "0f8c2a51-4a5e-4c0e-9d0a-7b7c3e1f2a10", "equipmentId": "dumbbells",
    "activeWeightMethod": "RANGE", "rangeUnit": "KG", "barUnit": "KG", "barWeight": null,
    "ranges": [ { "position": 0, "minWeight": 2.0, "maxWeight": 10.0, "increment": 1.0 },
                { "position": 3, "minWeight": 12.5, "maxWeight": 30.0, "increment": 2.5 } ],
    "plateDenominations": [] } }
```

A setting deleted along with its gym has no `DELETE` of its own, so pull returns no state for it, as for other children of a deleted parent.

## Differences from the current client

- The client sends the settings inside the gym's `equipmentConfigs` map. It must send each setting as its own `GYM_EQUIPMENT_WEIGHT_SETTING` change with a random UUID, and reset a setting with a `DELETE`.
- After a `CONFLICT` on a create, drop the create and the pending changes to its ID, and keep the pulled setting.
