# Clearing old change log entries

**Status.** Describes the clearing that `SyncPullPruneTest` and `SyncPullConcurrencyTest` cover.

The change log (`sync_change_log`) exists so that a device can pull what changed since its last pull. The server keeps the values of an entry for 30 days after it receives it, and then clears them. The resources themselves are in their own tables and are never cleared this way.

## What is cleared

A pull clears the values of the user's entries that are both

- older than 30 days by the server's clock (`created_at`), and
- not after the `afterSequence` that the device sent.

The second condition is for a lost response. A pull returns the entries after `afterSequence`, and the device asks for them again when the response does not arrive, so the same pull must not clear them. The next pull does.

Clearing replaces the `values` of each create and update with `{}`. The entry itself stays, with its operation ID and the versions it produced. A push finds an operation it already applied by that entry, and answers a retry with the first result. Without it, a device that lost a push response and came back after 30 days would apply the operation again: a create could restore a program that another device has deleted since.

`users.pruned_sequence` keeps the sequence of the last cleared entry. It is 0 when none was cleared.

## A device that missed a cleared entry

| The device's `afterSequence` | Response |
|---|---|
| `pruned_sequence` or later | The entries after it, as before. |
| Before `pruned_sequence` | 400, `After sequence is behind the cleared change log: 100` |

Without the second row, the device would get entries without values, and would never learn that it missed changes. After the 400, it does a first sync (`sync-initial.md`). The client already does this for a 400 whose message starts with `After sequence`.

A device that received a pull within the last 30 days is never rejected for this: whatever it lacks was made after that pull, so it is newer than 30 days. The server compares sequences and not the time of the device's last pull, because time rejects too many. A user with one phone who comes back after 40 days missed nothing, and a first sync would drop the workout they just logged offline.

## Lock

A pull locks the user's row in exclusive mode, as a push does. With a shared lock, two devices could pull at once, and both would then update `users.pruned_sequence`. Each update waits for the other pull to release its shared lock, so PostgreSQL finds a deadlock and fails one of the pulls. With the exclusive lock, the second pull waits at the start instead.

## Unsent changes

A first sync after a rejected cursor replaces the local data, and the client drops its queue of unsent changes with it. A push does not look at the device's cursor, so the client can push the queue before the first sync and keep them. It does not do so yet, and it must before this server is released.

## Rolling back

Once a server with this change has cleared entries, do not run an older server on the same database. An older server does not check `pruned_sequence`, so it returns cleared entries to a device whose cursor is behind them, and the device applies empty changes without knowing it missed anything.
