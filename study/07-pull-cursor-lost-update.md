# Overlapping pulls and the device cursor

A CodeRabbit review on PR #8 (2026-12-08) pointed out that two pulls from the same device can overlap and lower the stored cursor. This note records the problem, the options, and why it is not fixed yet.

## Pull is a write

Pull returns the change log, but it also records how far the device has pulled. It reads the device row, checks the new cursor against it, and writes it back. That is a read-modify-write on `sync_device_states`.

The code at the time (commit `9a60151`):

```java
// SyncService
private void recordPulledSequence(User user, UUID deviceId, long afterSequence) {
    Instant now = Instant.now();
    DeviceStateId deviceStateId = new DeviceStateId(user.getId(), deviceId);
    SyncDeviceState deviceState = syncDeviceStateRepository.findById(deviceStateId)
            .orElseGet(() -> syncDeviceStateRepository.save(new SyncDeviceState(deviceStateId, user, null, now)));

    try {
        deviceState.markPulled(afterSequence, now);
    } catch (IllegalArgumentException e) {
        throw new InvalidRequestException(
                "After sequence is behind the device's last pull: " + afterSequence);
    }
}

// SyncDeviceState
public void markPulled(long sequence, @NonNull Instant now) {
    if (sequence < 0) throw new IllegalArgumentException("0 보다 작은 시퀀스 불가");
    if (this.lastPulledSequence != null && sequence < this.lastPulledSequence) throw new IllegalArgumentException("새 시퀀스는 기존 시퀀스보다 커야됨");
    this.lastPulledSequence = sequence;
    this.lastSeenAt = now;
}
```

`findById` reads the row without a lock, and `SyncDeviceState` has no `@Version`.

## Terms

- **Race condition.** The general name for a bug whose result depends on the timing of concurrent work.
- **Lost update.** The specific case here. Two transactions read the same row and each writes its own value, so the first write is overwritten. It is one of the classic concurrency anomalies.
- **Check-then-act.** The code pattern that allows it: read, decide, then write, with room for another request between the read and the write. Also called TOCTOU (time of check to time of use).
- **Integrity** is what breaks, not the name of the bug: "a lost update breaks the cursor's integrity".

## The problem

Two pulls from one device with different cursors, starting from a stored cursor of 0:

```
A (afterSequence 10): reads the row (0) → 10 ≥ 0, passes
B (afterSequence 20): reads the row (0) → 20 ≥ 0, passes   ← A has not written yet
B: writes 20, commits
A: writes 10, commits                                      ← overwrites 20
Stored cursor: 10, although the device pulled through 20
```

A later pull with `afterSequence` 15 then passes the "behind the device's last pull" check.

### Why the existing locks do not stop it

- **The user row lock.** Pull takes `FOR SHARE` on `users`. Shared locks are compatible with each other, so both pulls pass. This is intended: pulls from different devices of one user should not wait for each other. The lock only orders push against pull.
- **The row lock taken by `UPDATE`.** When A writes, PostgreSQL does lock the device row, and A waits for B to commit. But the check (`10 ≥ 0`) already ran on the value A read earlier. The lock arrives after the decision.

### When the cursors are equal

If both pulls send the same `afterSequence`, nothing goes wrong. Both write the same value, so the order of the commits does not matter.

### How likely it is

A normal client does not send two different cursors at once.

- The client's `SyncWorker` runs one sync at a time. A second request while one is running joins the running one (`../LiftCode/src/infrastructure/sync/runtime/worker.ts`, `requestSync`).
- The server commits before it sends the response. By the time the client learns about sequence 20, the pull that returned it has committed.

The overlap needs a stale request, for example one the client gave up on that reaches the server late, next to the newer pull.

### Impact

- The response is built from the request's `afterSequence`, so the returned changes are correct.
- Only the stored cursor ends up too low, which weakens the backward-cursor check.
- A low cursor is the safe direction for change log pruning (todo item 9): pruning would keep more entries, not fewer.

## First guess: lock the user row exclusively

The first idea was to make pull take `FOR UPDATE` on `users`, like push, since pull also writes.

- **The cost was misjudged.** Pull already waits for push today, because a shared lock conflicts with an exclusive one. The new waiting would be pull against pull: every device of the user would queue behind each other.
- **The scope is wrong.** The contested data is one `(user, device)` row. Locking `users` also blocks devices that have nothing to contend over.
- **Why push uses `users` and pull need not.** Push inserts new change log rows, and a new row cannot be locked before it exists, so push locks `users` as a stand-in. In this problem the device row already exists, so it can be locked or checked directly.

## Options

| | How | Gains | Costs |
|---|---|---|---|
| A. Pessimistic lock on the device row | `@Lock(PESSIMISTIC_WRITE)` lookup in `SyncDeviceStateRepository` (`SELECT ... FOR UPDATE`) | Only pulls from the same device wait. Other devices and push are unaffected. Sequential rules hold: B commits 20, A then reads 20 and gets 400 for 10. | One more lock to reason about. Lock order must stay `users` (shared) then device row (exclusive). |
| B. Optimistic lock | `@Version` on `SyncDeviceState`. Hibernate writes `UPDATE ... WHERE version = ?` and throws `OptimisticLockException` when no row matches. | No waiting. | The loser gets an error, which needs a mapping to an HTTP response such as 409. `lastSeenAt` changes on every pull, so both requests always write, and even two pulls with equal cursors, harmless today, would fail one of them. |
| C. Conditional `UPDATE` | One statement checks and writes (below). | No gap between check and write. No lock code. | The rule moves from `markPulled` into a `@Modifying` query. Zero updated rows can mean "no row" or "cursor behind", which needs separate handling. The managed entity does not see the change. |
| D. Leave it | Reply to the review with the reasoning. | No code change. Normal clients do not trigger it, and the impact is limited to a low stored cursor. | In the rare case, the backward-cursor check can be bypassed. |
| E. Exclusive lock on `users` (first guess) | `findForUpdateById` in pull | Simple, reuses the push lock. | Serializes pulls across all of the user's devices, for a conflict that involves one device. |

Option C's statement:

```sql
update sync_device_states
set last_pulled_sequence = :afterSequence, last_seen_at = :now
where user_id = :userId and device_id = :deviceId
  and (last_pulled_sequence is null or last_pulled_sequence <= :afterSequence)
```

It works because of how PostgreSQL runs `UPDATE` under `READ COMMITTED`. When a second `UPDATE` finds a row that another transaction is changing, it waits for that transaction. If the other one commits, the second `UPDATE` evaluates its `WHERE` clause again against the new row. In the example, A waits for B, sees 20, matches no row, and returns 400.

## Related, but not covered here

The same review also reported a first-pull race: two pulls from a new device both find no row and both insert it, and the second fails on the primary key with a 500. It is also a race condition, often called a get-or-create race. Equal cursors do not prevent it, because the conflict is over whether the row exists, not over its value.

Options A to C do not fix it:

- **A.** `FOR UPDATE` locks nothing when the row does not exist, so both pulls go on to insert.
- **B.** `@Version` checks updates. Both pulls insert, and the primary key still rejects the second.
- **C.** A conditional `UPDATE` matches no row when the row does not exist.

Option E does fix it, because it runs every pull of the user one after another. The second pull starts after the first commits, and its `findById` sees the new row. That is the same trade-off as before: all of the user's devices wait for each other to cover one device's conflict.

Without E, the fix is an insert that tolerates the duplicate, such as `INSERT ... ON CONFLICT DO NOTHING`, followed by reading the row.

## Decision (2026-12-08)

Not fixed for now. Shipping the remaining domains comes first, normal clients do not trigger the overlap, and the impact is limited to the stored cursor. Revisit when change log pruning starts relying on the cursor, or when a client can run more than one sync at a time.
