# Sync push: create, update and delete a goal

**Status.** Describes the goal sync that the tests in `push/goal/` cover. A user has any number of goals.

## Request

Goals use the same endpoint and request shape as other resources: `POST /sync/{userId}`.

```json
{
  "resourceType": "GOAL",
  "resourceId": "2f7c9b14-58a3-4d0e-91b6-c3e8a5d07f42",
  "changeKind": "CREATE",
  "baseVersion": null,
  "values": {
    "goal": {
      "startedAt": "2026-12-01T00:00:00.000Z",
      "updatedAt": "2026-12-01T00:00:00.000Z",
      "endedAt": null,
      "direction": "Bench my body weight",
      "conditions": [
        { "id": "c1", "item": { "kind": "exercise", "exerciseKey": "barbell_bench_press", "metric": "e1rm" },
          "comparison": "atLeast", "value": 100 }
      ]
    }
  }
}
```

| Change | `baseVersion` | `values` |
|---|---|---|
| `CREATE` | null | `goal` |
| `UPDATE` | The goal's server version that the client last received. The first version is 0. | `goal` |
| `DELETE` | The goal's server version | None |

| Key | Type | Meaning |
|---|---|---|
| `goal` | object | The whole goal as the app writes it (`GoalValues` in `goal/model.ts`). The server stores it as one JSON object and checks only that its `conditions` is a list of 1 to 20 entries, as the database does. |

The server does not read the rest of the goal. The app checks it before saving (`isGoalValues`), and the server returns it as it was sent. An update replaces the whole goal.

## Open goals

The app keeps at most one goal open, without an `endedAt`. Two devices that each start a goal offline push two open goals. The app closes the older ones itself when it reads them (`reconcileOpenPeriods` in `goal/repository.ts`) and sends their updates, so the server accepts both and checks no rule across goals.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is set on a create or missing on an update or delete, a delete has values, `goal` is missing or not an object, or its `conditions` is not a list of 1 to 20 entries.
3. For a create, if the goal exists, reject the request with 400 when it belongs to another user, and otherwise respond with `CONFLICT` and its version.
4. For an update or delete, reject the request with 400 if the goal does not exist or belongs to another user. If `baseVersion` differs from the goal's version, respond with `CONFLICT` and its version.
5. Save the goal. A create starts at version 0 and records `goal`. An update increases the version by 1 and records `goal` only when the goal differs from the stored one as JSON, whatever the order of its keys or the form of its numbers: `1.0E7`, `10000000`, and `10000000.0` are the same value. An unchanged goal keeps its version and records no values. A delete records `DELETE` with version `baseVersion + 1`.

## Pull

```json
{ "resourceType": "GOAL", "resourceId": "2f7c9b14-58a3-4d0e-91b6-c3e8a5d07f42", "version": 0,
  "state": { "goal": { "startedAt": "2026-12-01T00:00:00.000Z", "...": "..." } } }
```

## Differences from the current client

- The client sends `goal` in lowercase. It must send `GOAL`, with a null `baseVersion` on a create and every update carrying the whole goal, which it already does.
