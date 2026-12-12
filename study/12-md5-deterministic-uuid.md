# Deriving a UUID with MD5: exercise note IDs

A user has at most one note on each exercise, and each device can write that note offline. `study/09-natural-key-conflict.md` explains why such a row gets a deterministic ID: two devices that create the same note push the same ID, so the duplicate becomes an ordinary version conflict on one resource. This note covers how exercise notes compute that ID, and how the client, the database, and the server keep it the same.

## The computation

```
input : "8c1f3a52-6d0e-4b7a-9f21-3e5d7c9a0b14:exercise_notes:plank"
         user ID (lowercase, with hyphens) : the string exercise_notes : exercise key
MD5   : 16 bytes = 32 hex digits   f9ebc53cea170760eb587b4793d04d76
UUID  : the same digits as 8-4-4-4-12   f9ebc53c-ea17-0760-eb58-7b4793d04d76
```

Three places compute it, and they must agree on every byte:

| Where | Code |
|---|---|
| Client | `keyedSettingsId` in `settings-identity.ts`: `digestStringAsync(MD5, "${userId}:${resourceType}:${key}")`, then the hex digits split 8-4-4-4-12 |
| Database | the check on `exercise_notes`: `id = md5(user_id::text \|\| ':exercise_notes:' \|\| exercise_key)::uuid` |
| Server | `ExerciseNote.syncId`: `MessageDigest` MD5 of the UTF-8 string, read as two `long` values |

Each input byte counts: the UUID text in lowercase, the colons, the encoding (UTF-8), and the literal `exercise_notes`. The client's resource type is moving from `exercise_notes` to `EXERCISE_NOTE`. If the client derived the ID from the new name, every note would get a new ID, so it keeps the old string.

## Why MD5

The ID needs the same 128 bits from the same input, and an MD5 digest is exactly 128 bits, the size of a UUID. Security plays no part. MD5's weakness is that an attacker can craft two inputs with the same digest. Here a collision would have to happen between two exercise keys of one user, and every key must be in the catalog, so no one can choose the input freely. An accidental collision among a few hundred notes has a probability around 2⁻¹¹⁰.

## The pitfall: `UUID.nameUUIDFromBytes`

Java has a built-in MD5 UUID, but it is not the same value:

```
raw MD5 (client, database)   f9ebc53c-ea17-0760-eb58-7b4793d04d76
UUID.nameUUIDFromBytes       f9ebc53c-ea17-3760-ab58-7b4793d04d76
                                           ^    ^
                                           version 3   variant bits 10
```

`nameUUIDFromBytes` makes a version 3 UUID (RFC 9562): it overwrites 4 bits with the version and 2 bits with the variant. The client and PostgreSQL keep the digest as it is. A PostgreSQL `uuid` accepts any 128 bits, so the raw digest is a valid value, although it is not a valid version 3 UUID. `syncId` reads the 16 bytes directly so that it matches the other two. The create tests pass the database's check, which shows that the values match.

## Version 5, the standard form

A version 5 UUID hashes a namespace UUID and the name with SHA-1, and sets the version and variant bits. Libraries in every language give the same result, so no one has to copy the byte layout by hand. The client already stores MD5 IDs on its devices. Moving to version 5 would change the ID of every existing note and need a migration on each device, so the server follows the client's MD5.

## Why the server checks the ID

The derived ID only helps if every device uses it. If a client bug sent a random UUID:

```
phone  : CREATE id=random R  plank → stored
tablet : CREATE id=f(user, plank)  → unique (user_id, exercise_key) fails → 500
```

The server rejects a create whose ID is not `syncId(user, exerciseKey)` with 400. It checks in `findConflicts`, because `parse` does not receive the user.

## Why notes avoid the ABA problem

`study/10-deterministic-id-reuse.md` shows that a deterministic ID reused after a delete starts again at version 0, so a stale change from another device applies to the new row. Notes have no delete. Clearing a note stores null and keeps the row, so its version only increases. A note row is deleted only with its user, and that user no longer pushes.

## Decision (2026-12-11)

- An exercise note's ID is the raw MD5 digest of `{userId}:exercise_notes:{exerciseKey}`, as the client already computes it and the database already checks.
- The server computes it in `ExerciseNote.syncId` without `UUID.nameUUIDFromBytes`, and rejects a create with another ID with 400.
- A note has a create and an update, and no delete. Clearing sends `note` null.
