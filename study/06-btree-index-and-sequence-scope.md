# Global or per-user change log sequence

## The question

While designing Program pull, we noticed that `sync_change_log.sequence` is one identity shared by all users. One user's entries are therefore numbered 51, 53, 57, with other users' entries in between.

Two concerns came up:

1. Does pulling one user's changes read every user's log and filter out the rest?
2. Should the key be `(user_id, sequence)`, with a separate counter for each user?

The entity at the time (commit `7f8b415`):

```java
@Table(name = "sync_change_log", uniqueConstraints = @UniqueConstraint(
        columnNames = {"user_id", "operation_id"}),
        indexes = @Index(name = "sync_change_log_user_sequence_idx", columnList = "user_id, sequence"))
public class SyncChangeLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long sequence;
    // ...
}
```

The Supabase backend used the same layout, a global identity as the primary key. It declared `unique (user_id, sequence)` instead of a plain index. Because `sequence` alone is already unique, that constraint adds no rule. It serves only as the index for pull, the same role as `sync_change_log_user_sequence_idx` here.

## How a B-tree index answers pull

Pull runs this query:

```sql
select * from sync_change_log
where user_id = :userId and sequence > :afterSequence
order by sequence
```

A B-tree index keeps its keys sorted. The leaves of the `(user_id, sequence)` index look like this:

```
(A, 51) (A, 53) (A, 57) | (B, 52) (B, 54) | (C, 55) (C, 56) ...
```

For user A with `afterSequence = 51`, PostgreSQL:

1. Descends the tree to the first key at or after `(A, 52)`. That takes a few page reads, growing with the logarithm of the table size.
2. Reads leaf entries in order: `(A, 53)`, `(A, 57)`.
3. Stops at `(B, 52)`, because the user changed.

It never visits B's or C's entries. The cost depends on the number of rows returned, not on the total number of rows. Gaps in A's numbers do not matter, because 57 simply follows 53 in the index.

Reading every user's log and filtering it is what happens **without** this index.

### Column order matters

The index helps only when the query fixes its leading column. With `(user_id, sequence)`, the query fixes `user_id` and ranges over `sequence`, so all of A's matching entries are next to each other.

An index on `(sequence, user_id)` would sort by sequence first. Entries for `sequence > 51` would include every user, and PostgreSQL would have to scan them all to find A's.

### On a small table

The planner chooses a sequential scan when it estimates that reading the whole table is cheaper, which is usual for a table with few rows. `EXPLAIN` on a development database may show `Seq Scan` for that reason. It switches to the index as the table grows.

## Does a composite primary key read faster?

Not in PostgreSQL.

- **PostgreSQL** stores rows in a heap, in roughly the order they were inserted. Every index, including the primary key, points to row locations in the heap. A composite primary key on `(user_id, sequence)` is the same B-tree as the existing index, and rows from different users stay interleaved by time either way.
- **MySQL InnoDB** stores rows in primary key order (a clustered index). There, a `(user_id, sequence)` primary key would keep one user's rows physically together, and the composite key would read faster.

The only measurable difference here is on writes. Option A maintains three indexes per insert: the primary key, `(user_id, operation_id)`, and `(user_id, sequence)`. Option B maintains two, because its primary key is `(user_id, sequence)`.

## Options

| | A. Global identity (kept) | B. Per-user sequence, `(user_id, sequence)` primary key |
|---|---|---|
| Who assigns numbers | The database | Server code, for example a counter on `users` incremented inside the push lock |
| Numbers for one user | Gaps between entries | 1, 2, 3 without gaps |
| Pull read cost in PostgreSQL | Index range scan | The same index range scan |
| Indexes per insert | Three | Two |
| Visible to the client | How fast the whole service writes, from how fast the numbers grow | Only the user's own count |
| Moving one user's data to another database | Numbers may collide with rows already there | Numbers belong to the user |
| JPA | `@Id Long` | `@EmbeddedId` or `@IdClass`, and code that uses `findById(sequence)` changes |
| What can go wrong | Nothing new | If the lock is removed, two pushes can take the same number. The primary key rejects the second. |

## Decision

Keep option A. Option B was proposed for read performance, which it does not improve in PostgreSQL. Its remaining benefits do not yet justify assigning numbers in application code.

## Sequence design notes

- **Per-user order comes from the push lock, not from the numbering.** Identity values are assigned at insert, and commits can finish in a different order. Push holds `PESSIMISTIC_WRITE` on the user row until commit, so one user's entries commit in sequence order. Gaps from other users or rollbacks are harmless. Only a gap that is filled later loses a change (see `02-sync-sequence-ordering.md`).
- **The cursor is tied to the numbering.** Each device stores `last_pulled_sequence`. Switching from A to B after release would invalidate every stored cursor and force every device to sync from the start. Change the numbering only before release.
- **The client accepts gaps.** It checks only that sequences increase and are greater than `afterSequence`.
