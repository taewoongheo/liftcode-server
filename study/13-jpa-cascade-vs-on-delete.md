# JPA cascade and ON DELETE CASCADE

Deleting a user must delete their workout logs, and each log's exercise logs and set logs. Two mechanisms can delete children with their parent, and they look the same from far away: the parent and its children are gone. They differ in who deletes, when it fires, and how many statements it takes. This note compares them on the log tables, with the numbers measured in a throwaway test.

## The two mechanisms

```java
// JPA cascade: on the parent's collection mapping
@OneToMany(mappedBy = "workoutLog", cascade = REMOVE)   // or ALL, which includes REMOVE
private List<ExerciseLog> exerciseLogs;

// ON DELETE CASCADE: on the child's foreign key
@ManyToOne(fetch = LAZY)
@OnDelete(action = OnDeleteAction.CASCADE)
@JoinColumn(name = "training_log_id", nullable = false)
private WorkoutLog workoutLog;
```

| | JPA `cascade = REMOVE` | `ON DELETE CASCADE` (`@OnDelete`) |
|---|---|---|
| Defined in | the entity's collection mapping | the foreign key constraint in the database |
| Who deletes the children | Hibernate, one row at a time | the database, inside the parent's `DELETE` |
| Fires when | `em.remove(parent)` is called, and only along mapped collections | the parent row is deleted in any way: `em.remove`, JPQL or SQL bulk delete, another cascade |
| Statements | loads every collection, then one `DELETE` per row | one `DELETE` |
| Entity callbacks (`@PreRemove`) | run for each child | do not run |

## Where they differ: a parent without the mapping

`User` has no `@OneToMany List<WorkoutLog>`. With only JPA cascade on the log tables:

```
userRepository.delete(user)
  → Hibernate: User maps no logs, so it touches none
  → DELETE FROM users WHERE id = ?
  → training_logs.user_id still points at the user → foreign key violation → rollback
```

The user is not deleted at all. JPA cascade follows only the object graph, and the graph has no edge from users to logs. The foreign key does, so only `ON DELETE CASCADE` handles this.

## Measured on one log

A log with 5 exercise logs, each with 4 set logs (26 rows):

| Delete | Statements |
|---|---|
| `em.remove(log)` with JPA cascade only | 32: 6 collection loads (the log's exercises, then each exercise's sets) and 26 `DELETE`s |
| `DELETE FROM training_logs WHERE id = ?` with `ON DELETE CASCADE` | 1, and no set logs left |

## The trap: both on the same tree

Until this note, `WorkoutLog.exerciseLogs` and `ExerciseLog.setLogs` had `cascade = ALL`, and the foreign keys had `@OnDelete` too. With drop sets, `em.remove(log)` failed:

```
StaleObjectStateException: Unexpected row count (expected row count 1 but was 0)
[delete from set_logs where id=?]
```

Hibernate deleted a drop group's first set. The database's `ON DELETE CASCADE` on `set_logs.parent_set_log_id` deleted the group's later sets with it. Then Hibernate deleted a later set, found no row, and treated the missing row as a concurrent change. Each mechanism alone works; together, Hibernate expects rows the database has already removed.

Nothing deletes a log through JPA, so the trap had not fired. The collections now use `cascade = PERSIST`: `entityManager.persist(log)` still inserts the whole tree, and deletion is left to the database.

## Which to use

- **`ON DELETE CASCADE`** when the children's lifetime is bound to the parent and nothing needs to happen per child: the database removes them however the parent goes, in one statement. Sync records only the parent's `DELETE`, so this fits every synced tree here.
- **JPA `cascade = REMOVE`** when the application must act for each child as it is deleted: a `@PreRemove` callback, removing a stored file, recording each child's deletion. It pays for this with a load and a statement per row, and it works only when the delete goes through `em.remove` on a mapped parent.
- **Not both for removal on one tree.** Pick one owner of the deletion. If a mapping also needs JPA cascade for saving, limit it to `PERSIST`.
- With `ON DELETE CASCADE`, children already loaded in the persistence context stay there as objects after the database deletes their rows. Clear or reload before reading them in the same transaction.
