# Natural key conflicts and deterministic IDs

The client allows each exercise only once in a workout (`workout-exercise-editor-model.ts`: "An Exercise can only be added once to a Workout"). Each workout exercise is its own sync resource with its own ID. Two offline devices can break the rule between them:

```
phone  (offline): add bench to w1 → CREATE e1 { workoutId: w1, exerciseKey: bench }
tablet (offline): add bench to w1 → CREATE e2 { workoutId: w1, exerciseKey: bench }
```

Each device generates a random UUID, so `e1` and `e2` differ, although both rows mean "bench in w1".

## The problem: a natural key conflict

A row has two kinds of identity:

- A **surrogate key** is an ID with no meaning, such as a random UUID. Sync uses it as the `resourceId`.
- A **natural key** is the set of fields that makes a row unique in the domain. For a workout exercise it is `(workout_id, exercise_key)`.

A natural key conflict happens when two rows have different surrogate keys and the same natural key. Nothing compares the two IDs, so no ID check notices the duplicate.

## Why responding with CONFLICT is not enough

The first idea was to add a unique constraint on `(workout_id, exercise_key)` and respond with `CONFLICT` to the tablet. The client would then pull, notice the duplicate, and drop its change.

The client does not resolve conflicts that way. `CONFLICT` means a version conflict on one resource ID. After a conflict, the client pulls and pairs each pulled resource with its own pending changes **by ID** (`resolve-pull-conflicts.ts`):

```
push CREATE e2 → CONFLICT
pull           → receives e1; no pending change has ID e1, so e1 is stored locally
                 e2 has no server state, so its pending CREATE stays
local state    → w1 has bench twice (e1, e2)
push CREATE e2 → the same CONFLICT → SyncConflictStalledError (worker.ts)
```

To resolve it, the client would have to recognize `e1` and `e2` as the same exercise by their fields, and drop `e2` together with every pending change that depends on it, such as its sets.

A unique constraint alone also does not produce `CONFLICT`. The server decides conflicts before it applies an operation (`SyncService.push`), and a constraint fails while applying, which gives 500.

## Why the natural key cannot be the primary key

- `exercise_key` alone is not unique. The same exercise appears in many workouts.
- `(workout_id, exercise_key)` as a composite primary key does not fit the protocol. Every synced row has one UUID `resourceId`.

## The solution: a deterministic ID

Derive the surrogate key from the natural key, instead of generating it at random:

```
id = md5(workout_id || ':workout_exercises:' || exercise_key)::uuid
```

The same exercise in the same workout gets the same ID on every device:

```
phone : add bench to w1 → id = f(w1, bench) = e7
tablet: add bench to w1 → id = f(w1, bench) = e7

tablet push CREATE e7 → an existing ID, so CONFLICT on e7
pull                  → receives e7 and pairs it with the pending CREATE e7 by ID
```

The natural key conflict becomes an ordinary conflict on one ID, which the server and the client already handle. Because the ID is a function of the natural key, the primary key also guarantees that the natural key is unique.

This project already uses the pattern for rows that are unique per key:

- `exercise_notes`: `id = md5(user_id || ':exercise_notes:' || exercise_key)::uuid`, enforced by a check constraint.
- Client keyed settings: `keyedSettingsId(userId, resourceType, key)` in `settings-identity.ts`.

Name-based UUIDs (versions 3 and 5) are the standard form of the same idea.

## Deterministic ID versus idempotency key

Both remove duplicates, but different ones:

| | Removes | In this project |
|---|---|---|
| Idempotency key | The same request sent again, such as a retry after a lost response | `operationId`: the server returns the stored result |
| Deterministic ID | Different requests that create the same thing | The workout exercise ID derived from `(workout_id, exercise_key)` |

The tablet's `CREATE e7` is not a retry of the phone's request. It is a separate request that creates the same exercise, so `operationId` cannot detect it.

## Cost: the natural key cannot change

If the ID depends on `exercise_key`, changing the key would change the ID. An update cannot change `exercise_key`, and swapping an exercise becomes a delete and a create:

```
swap bench → squat in w1
before: UPDATE e7 { exerciseKey: squat }                    sets stay
after : DELETE e7 (its sets are deleted with it)
        CREATE e9 { exerciseKey: squat } + CREATE its sets again
```

## Decision (2026-12-09)

Workout exercise IDs are derived from `(workout_id, exercise_key)`. An update cannot change `exercise_key`. The client will swap an exercise by deleting it and creating the new one with its sets.
