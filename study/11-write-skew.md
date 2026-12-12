# Write skew: rules that span several rows

Versions catch two devices that change the same row. They miss two devices that change different rows when a rule connects those rows. This note follows how that showed up three times in workout sync, and how the server now checks such rules itself.

## The problem

Each synced row has its own version. A push names the rows it changes and the version it saw for each, and the server compares only those. A change to a row the push does not name is invisible to it.

```
server: e2 NEXT "V0", e3 PREVIOUS "k0" (phone linked them, both now at version 1), e5 NONE "s0" at version 0

tablet (offline, did not see the link): move e5 to "d0", between e2 and e3
push: { WORKOUT_EXERCISE e5, UPDATE, baseVersion 0, sortKey "d0" }

server compares e5: 0 = 0 → applied
result: e2 NEXT, e5, e3 PREVIOUS — the pair is no longer adjacent
```

Each device followed the superset rule on what it saw. Together they broke it, and no version check could notice, because they wrote different rows. This is called write skew: two writes read overlapping data, write disjoint rows, and the combination breaks a rule that each write kept.

The same shape appeared three times:

| Rule | Device A writes | Device B writes | Shared row |
|---|---|---|---|
| A workout has each exercise once | new e1 (bench) | new e2 (bench) | none |
| A superset is a pair | e1 NEXT | e2 NEXT (with `supersetWithNext`) | none |
| A superset is adjacent | e2, e3 (link) | e5 (move between them) | none |

## Fixes considered

**Make the writes share a row.** If every write that could break the rule also writes one common row, the version check catches it.

- A deterministic ID gives two creates of the same exercise the same row. Reusing the ID after a delete restarts the version at 0, so a stale change applies to the new row (`study/10-deterministic-id-reuse.md`).
- Storing the superset side on both exercises makes two links that share an exercise write that exercise. A move between the pair still writes only the moved exercise.
- One version for the whole workout makes every pair of edits in a workout conflict, including a rename and an unrelated set change.

**Let the client check on merge.** The client pulls before it pushes, so it can check the rules on the merged state and drop its own change that breaks one. This misses a push that lands between the other device's pull and push: both are applied, and neither device has a pending change left to drop.

**Reject with 400.** The client treats 400 as an error, keeps the operation at the head of its queue, and fails on it at every sync.

## Decision (2026-12-10)

The server checks the rules on the state an operation would leave, before it writes anything of the operation, and responds with `CONFLICT` when one breaks:

- In `findConflicts`, each handler checks the stored rows the changes touch: a sort key or a program item that a stored row the operation does not change already has, and the rules of `ExerciseLineup` (each exercise once, superset links) on each workout as the operation would leave it. The lineup rules span several rows, so they live in the domain, not in one entity.
- A client generates new sort keys between the keys it knows, so only another device's row can hold the same key. Two rows of one operation with the same key are a client bug, left to the database's unique key.
- A conflict applies nothing of the operation, and the operations before it stay applied.
- `SyncService` writes each change before it applies the next. In one flush Hibernate runs inserts before deletes, so an item created with the key of an item deleted earlier in the operation would break the unique key.
- The conflict lists the other device's rows. If only rows the operation itself changes are involved, the operation contradicts itself, and the push is rejected with 400.
- Pushes of one user are serialized by a lock on the user row, so the check cannot itself race with another push.

The client merges after a conflict and checks the same rules on the merged state. It drops its own change that breaks one, so the change that reached the server first stays. A taken sort key is the exception: the client generates a new key.

An earlier version checked the database after applying the operation and undid it back to a savepoint on a conflict. The database was then the only source of the end state, but the server had to roll back writes and clear the persistence context. Computing the end state repeats what apply does for the few fields the rules read: a field added later that a rule reads must be added to the computation too.

The cost: a dropped change is lost. A device that added an exercise the other device added first loses its exercise and the sets entered for it.
