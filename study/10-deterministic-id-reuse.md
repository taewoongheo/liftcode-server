# Reusing a deterministic ID: the ABA problem

`study/09-natural-key-conflict.md` derived each workout exercise ID from `(workout_id, exercise_key)`, so two devices that add the same exercise to a workout create the same ID. A deterministic ID is also reused when the exercise is deleted and added again, and that breaks the version check.

## The problem

```
       phone (online)                      tablet (offline)                 server row e7 (bench in w1)
t0     sees e7 at version 0                sees e7 at version 0             version 0
t1                                         delete bench: DELETE e7 base 0
t2     delete bench                                                         gone, DELETE logged as version 1
t3     add bench again, enter its sets                                      same ID e7, new row at version 0
t4                                         online: pushes DELETE e7 base 0  0 = 0, so applied: the new bench is deleted
```

The tablet's base version 0 refers to the old e7, which t2 deleted. The row created at t3 also starts at version 0, so the server cannot tell the two apart. The tablet deletes a bench it never saw, with the sets entered on the phone. A pending update instead of a delete would apply a change made for the old row to the new one.

This is the ABA problem: a check sees the same value twice (version 0, then version 0 again) and concludes that nothing changed in between. Version checks assume that a resource's version only increases. Random IDs are never reused, and exercise notes are cleared instead of deleted, so they avoid it. Workout exercises were the first deterministic IDs that get deleted.

## Fixes considered

**Continue the version.** When the server creates an ID that has a `DELETE` in the change log, it starts at that version + 1. The tablet's base 0 then differs from the current version 2, and the push gets `CONFLICT`. This alone does not keep the new bench. After a conflict the client keeps a pending delete and sends it again on the new version (`rebasePendingVersions` in `resolve-pull-conflicts.ts`). The client compares change times, so that the most recent change wins (`clockWins` in `field-clocks.ts`), only for updates. For the re-added bench to win, the client would also have to compare times for deletes. That is two changes, one on each side.

**Random IDs, and the server skips a duplicate exercise but responds `APPLIED`.** The server would acknowledge a write it did not make. The tablet would believe its exercise exists on the server, and the client and the server would diverge. Adding an exercise also creates a planned set for it (`appendWorkoutExercises` → `addPlannedSet`), and that set's parent would be missing, so the push would fail with 400 and stop the tablet's queue.

**Compare change times on the server.** The server would trust each device's clock for every write. A device whose clock runs ahead would always win. The server compares versions, which it assigns itself, and leaves time comparison to the client for actual conflicts.

## Decision (2026-12-10)

Workout exercises use random IDs, as program items do, and the server does not enforce one exercise per workout. Blocking duplicates across devices needed either 400, which stops the client's queue, or deterministic IDs, which need the two fixes above.

- Two devices that add the same exercise to a workout offline both keep theirs. The workout shows the exercise twice until the user removes one. No data is lost and no queue stops.
- The client keeps its own rule that an exercise is added only once in its editor.
- `exerciseKey` can be updated again, so swapping an exercise is one update and keeps its sets.
