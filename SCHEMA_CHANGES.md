# Schema Changes

Server schema changes to account for when updating the LiftCode client.

Since 2026-12-17 the schema comes from the Flyway migrations in `src/main/resources/db/migration`. `V1__init.sql` holds every change below, so the upgrade SQL in these sections applies only to a database created before it. Such a database has no `flyway_schema_history` table, and the server does not start on it. Rebuild it: drop and recreate the `public` schema, and the server runs the migrations at its next start.

## Fractional indexing for ordered items

- Server mappings use a string `sort_key` in place of integer `position` for workout exercises, workout sets, exercise logs, and set logs. Keys sort in ascending order and are unique within the parent list. `ProgramItem` also uses the shared `OrderedItem` mapping.
- When migrating existing rows, assign keys in the original `position` order within each parent list. When updating the client, preserve list order across sync and use fractional keys wherever the client needs to generate or compare server sort keys.
- Generate a new key at a random point between its neighbors' keys, not at their midpoint. Two devices that insert at the same position while offline compute the same midpoint, and the second push would then conflict on the duplicate key. A random point makes that collision unlikely. Inserting a row never changes the keys of existing rows, so a device that pushes a long-queued insert adds its row between the neighbors it last saw and leaves the other rows unchanged.
- Moving a row is an update of that row's key alone, also to a random point between its new neighbors. The parent and the other rows keep their keys and versions, so two devices that move different rows do not conflict. Two devices that move the same row conflict on its version.
- The server checks only that a key is a canonical fractional index, and rejects a duplicate key within the parent list with 400. That rejection fails the whole push. Program items follow this rule now; the other ordered rows will follow it when they are synced.

## Standalone workouts

A standalone workout is a program with one workout. The server stores and syncs only the program, and has no `training_mode` field. A program with one workout repeats that workout, so it behaves as a standalone workout does.

- Create a program with one item and its workout when the user adds a standalone workout, as the client already does, and stop sending `trainingMode`. The server rejects it as an unknown field.
- Replace each check of `trainingMode === "workout"` with a check that the program has one item and that the item has a workout. A program whose only item is a rest day is not a standalone workout.
- Show the actions that add a workout or a rest day for a standalone workout too. The editor hides them now, so a program cut down to one workout could not grow again.
- `allowsEmptyRepTargets` allows a bodyweight squat without reps only in a standalone workout, so adding a second day would make that workout invalid. The server allows it in every program.

## Program progress and completions

- Store the current progress boundary in nullable `programs.progress_started_at` (`timestamptz`). Null means the program has not started. Set it on the first start and replace it on each restart; preserve previous training logs. Omit `program_runs` from the new server schema. When implementing scheduling, derive the next item from completions belonging to the current progress period and the current program order. Start at the first item when there is no completion and wrap after the last item. Scheduling and client migration remain to be implemented.
- Migrate workout completion details and rest completions into `training_logs` with type `WORKOUT` or `REST`. Repoint exercise logs to `training_log_id`. Preserve the program ID, item ID, program name, and item position at completion, also for a standalone workout, which is a program.
- Sync a completed workout as one `WORKOUT_LOG` create with its exercises and sets inside it, and with the program ID, item ID, program name, and item position in its values, instead of sending the program item through a `PROGRAM_RUN` update's `workoutCompletions` (`docs/sync-push-workout-log.md`).
- Sync a completed rest day as one `REST_LOG` create with `completedAt`, the program ID, item ID, program name, and item position, instead of sending `restCompletions` in a `PROGRAM_RUN` update, which the server rejects (`docs/sync-push-rest-log.md`). A rest log has no start time: the user only marks the day as completed, and existing client records hold only that time. `training_logs.started_at` is null for a `REST` log and required for a `WORKOUT` log.
- Update scheduling and sync to read completion history from the logs.

## Selected program and default gym

The server keeps the selected program in `program_selections` and the default gym in `gym_selections`, one row per user each, and syncs them as `PROGRAM_SELECTION` with `{ "programId" }` and `GYM_SELECTION` with `{ "gymId" }` (`docs/sync-push-selection.md`). They replace `program_state` and `gym_settings`.

- Send the program's ID instead of `active_program_run_id`, as the server has no program runs. Migrate an existing selection to the program of its active run.
- Create the row with a random UUID on the first selection and update it afterwards, with null for no selection. The local tables keep a single row with `id = 1`, so they need a column for the server resource ID.
- When the user deletes the selected program or gym, send only its `DELETE`. Stop sending the `program_state` or `gym_settings` change that clears the selection.
- Send a selection and the `DELETE` of the program or gym it selects in separate operations, as the client does now. In one operation, the server skips the selection, so a first selection is not stored and every later update of it gets 400.
- When the client pulls the `DELETE` of a program or gym, empty a local selection of it, as the local `ON DELETE SET NULL` already does. Keep a pending change that selects another program or gym: a selection is not below its program, so the rule that drops pending changes below a deleted parent does not apply to it. Drop a pending change that selects the deleted one.
- After a `CONFLICT` on a create, drop the create and keep the pulled selection.
- `ddl-auto=update` creates the two tables but keeps the old columns on `users`. No code ever wrote them. Remove them from a database created before this change:

  ```sql
  ALTER TABLE users DROP COLUMN program_id, DROP COLUMN workout_id, DROP COLUMN default_gym_id;
  ```

## Enum values

Server enum columns store the uppercase Java constant name. Update client storage and sync payloads to use these values.

| Field | Server values |
| --- | --- |
| Body profile sex | `FEMALE`, `MALE` |
| Distance unit | `KM`, `MI` |
| Equipment and set log weight units | `KG`, `LB` |
| Equipment weight method | `RANGE`, `BAR_AND_PLATES` |
| Workout and logged set type | `WORKING`, `WARMUP`, `DROP`, `MYO`, `FAILURE` |
| Exercise log tracking type | `REPS`, `WEIGHT_REPS`, `TIME`, `TIME_DISTANCE` |
| Rest timer category | `COMPOUND_UPPER`, `COMPOUND_LOWER`, `ISOLATION_UPPER`, `ISOLATION_LOWER`, `CORE`, `BODYWEIGHT` |

## Equipment weight setting versions

Sync each equipment configuration as its own `GYM_EQUIPMENT_WEIGHT_SETTING` resource with a random UUID, instead of the gym's `equipmentConfigs` map. The pair `(gym_id, equipment_id)` stays unique, and a create for a pair that already has a setting gets `CONFLICT` on it (see "Row-level sync"). Each configuration has its own version. When updating client sync, use the configuration's version for edits to its weight method, bar weight, ranges, and plates. Reset a configuration by deleting it; setting the equipment up again creates a new one with a new ID (`docs/sync-push-gym-equipment-weight-setting.md`).

Sync a gym as `GYM` with `name`, `equipmentIds`, and `exerciseIds`, the arrays holding the IDs whose flag is on, instead of the `availableEquipment` and `exerciseAvailability` maps. Deleting a gym deletes its configurations; send only the gym's `DELETE`. The server does not keep a user from deleting their last gym (`docs/sync-push-gym.md`).

## Equipment weight range positions

Keep each range's stored integer `position` when loading, editing, and syncing it. Display ranges in ascending position order. The client currently rewrites the full list using array indices. Update it to insert, edit, or delete only the affected rows. Preserve gaps after deletion and append new ranges at `max(position) + 1` for the same gym and equipment, starting at 0 for an empty list.

## Equipment bar weight

Each gym and equipment pair has at most one bar weight. Store it in the nullable `gym_equipment_weight_settings.bar_weight` column alongside `bar_unit`. When migrating, copy the existing value by `(gym_id, equipment_id)` before dropping `gym_equipment_bar_settings`. A missing row maps to null. Switching weight methods preserves the saved bar weight.

## Warmup schemes

- Keep the user's default apart from exercise schemes, as the client does. `warmup_default_settings` and `warmup_default_steps` map to `warmup_default_schemes` and `warmup_default_steps`. `exercise_warmup_settings` and `exercise_warmup_steps` map to `warmup_schemes` and `warmup_steps`. Preserve each step's position, weight percentage, and optional rep count under its `scheme_id`. Saving edits replaces the scheme's ordered list.
- Every scheme, the default too, has a random UUID (see "Row-level sync"). `warmup_schemes.exercise_key` is required and unique per user, and `warmup_default_schemes.user_id` is unique.
- Sync an exercise scheme as `WARMUP_SCHEME`, with a `CREATE` of `{ "exerciseKey", "steps" }` and an `UPDATE` of `{ "steps" }`. Sync the default as `WARMUP_DEFAULT_SCHEME`, with `{ "steps" }` for both. These replace `exercise_warmup_steps` and `warmup_default_steps` (`docs/sync-push-warmup-scheme.md`).
- A database created before this change kept the default in `warmup_schemes`, with a null `exercise_key` and the user's ID. `ddl-auto=update` creates the new tables, but it does not drop a table check or make a column required. No server path wrote warmup schemes before this change, so there are no rows to move:

  ```sql
  ALTER TABLE warmup_schemes DROP CONSTRAINT warmup_default_uses_user_id;
  ALTER TABLE warmup_schemes ALTER COLUMN exercise_key SET NOT NULL;
  ```

Reset a customization by deleting its scheme, instead of sending null steps. Resolve an exercise's scheme first, then the user's default, then the built-in 40% × 8, 60% × 5, and 80% × 3.

## Body measurements and exercise notes

- Use a random UUID as the primary key of a new note. Existing notes keep their derived IDs. The pair `(user_id, exercise_key)` stays unique, and a create for an exercise that already has a note gets `CONFLICT` on it (see "Row-level sync"). Clearing a note keeps its ID and stores null.
- Sync a note as `EXERCISE_NOTE` with a `CREATE` of `{ "exerciseKey", "note" }` and an `UPDATE` of `{ "note" }`, instead of the `exerciseNotes` map that `settingsChanges` sends. Clear a note with null, never an empty string. A note has no `DELETE` (`docs/sync-push-exercise-note.md`).
- `ddl-auto=update` does not drop a table check, so drop the derived-ID check from a database created before this change:

  ```sql
  ALTER TABLE exercise_notes DROP CONSTRAINT exercise_note_sync_id;
  ```
- Keep the user's local `measured_on` date when syncing a body measurement. The server manages its audit timestamps separately from the time of measurement.
- Send the user's selected distance unit explicitly. The server defaults to `KM` and a fresh client database defaults to `mi`.
- Sync the body profile as `USER_BODY_PROFILE` with `sex`, `birthYear`, `heightCm`, and `weightKg` instead of a nested `bodyProfile`, a measurement as `BODY_MEASUREMENT` with its five fields instead of a nested `measurement`, and the distance unit as `MEASUREMENT_SETTING` (`docs/sync-push-body.md`).

## Workout and statistics settings

- Identify each rest timer override by a random UUID. The pairs `(user_id, category)` and `(user_id, exercise_id)` stay unique, and a create for a pair that already has an override gets `CONFLICT` on it (see "Row-level sync").
- Sync the settings as `WORKOUT_SETTING`, `STATISTICS_SETTING` with `{ "favorites" }`, `REST_TIMER_CATEGORY_OVERRIDE` with `{ "category", "duration" }`, and `REST_TIMER_EXERCISE_OVERRIDE` with `{ "exerciseId", "duration" }`; an override's update sends `{ "duration" }` alone (`docs/sync-push-settings.md`).
- Map client `exercise_key` to server `exercise_id` and `duration_seconds` to `duration`. Duration remains an integer number of seconds. Null clears an override and zero explicitly disables the wait.
- Preserve SQL null for unconfigured statistics favorites and a JSON empty array for an explicitly empty selection.

## Row-level sync

- Sync each server row as its own resource with its own ID and version. A workout, each of its exercises, and each of its sets are separate resources, as are program items. Replace the aggregate workout payload (`exerciseList`, `setLists`) and the program `removedItemIds` field with one change per row.
- A push change carries the resource type, resource ID, change kind, base version, and values. An update sends every field that the resource's update takes, changed or not, as a create does; the server rejects a missing field with 400. A field sent as null is cleared, such as a set's parent or targets. The client currently sends only the changed fields. Keep only the device's own changed fields in the pending change, and fill in the other fields from the local row when sending: after a pull, the local row holds the pulled values, so the update carries them. Sending a copy of the whole row taken when the change was made would put back the old values of fields that another device changed. A delete sends no values. Resource types, change kinds, and push result statuses use uppercase constant names, such as `WORKOUT_SET`, `UPDATE`, and `APPLIED`. The client currently sends and expects lowercase values, such as `program`, `create`, and `applied`.
- The server records each applied operation in `sync_change_log`. An update records only the fields whose value changed, with a cleared field as null, and an update that changes nothing records no values. Its server-assigned `sequence` is the pull cursor. Retrying an operation with the same `operationId` applies it once.
- Pull returns operations in sequence order and, as before, `resources`: one current state for each resource those operations changed, except a child deleted along with its parent (see below). Each change carries the resource type, resource ID, change kind, resulting version, and the values the server applied. Apply the states in `resources`. Use the operations to acknowledge queued operations and to find the fields the server changed.
- A device without the account's data gets all of it from one `POST /sync/initial` and then pulls from the returned `lastSequence` (`docs/sync-initial.md`).
- The server clears the values of change log entries after 30 days and keeps the last cleared sequence in `users.pruned_sequence`, which `ddl-auto=update` adds with 0 for existing users. The entries stay, so a retried push still gets its first result. A pull from before that sequence gets 400, and the device does a first sync (`docs/sync-change-log-retention.md`).
- When a resource has unsent local changes, treat the keys of each pulled change's values as the fields the server changed. Remove the `logicalFields` expansion of nested payloads.
- A workout log is the exception: it is one resource with its exercises and sets inside it, because nothing changes part of it. It is created once when the workout is completed, and never changed or deleted, so it has no version and sync reports 0. Remove the client's log `DELETE` (`deleteCompletedSession`). A resource of its own is for a part that some action changes alone; a log's exercises and sets have none, and as resources of their own a later create could add to a log completed days before (`docs/sync-push-workout-log.md`).
- Record a row deletion only as a `DELETE` change in `sync_change_log`. There is no tombstone table. Pull reports a deleted resource from its `DELETE` change, with no `state`.
- Every synced row has a random UUID resource ID, including rows that must be unique per key, such as exercise notes, rest timer overrides, warmup schemes, and equipment configurations, and rows that are one per user, such as the body profile and the workout, statistics, and measurement settings. Do not derive an ID from a key or use the user's ID: a row deleted and created again would get the same ID with its version back at 0, and a stale change sent for the deleted row would pass the version check. Instead, a create whose key another stored row already has gets `CONFLICT` on that row (see "Conflicts" below), and an operation that creates two rows with one key by itself is rejected with 400. For a row that is one per user, the key is the user. The client's settings tables keep a single local row with `id = 1`, so they need a column for the server resource ID.
- `user_body_profiles`, `measurement_settings`, `workout_settings`, and `statistics_settings` used `user_id` as their primary key. They now have an `id` primary key and a unique `user_id`. `ddl-auto=update` cannot move a primary key, so rebuild a database created before this change, or migrate each table, keeping the user's ID as the resource ID of an existing row:

  ```sql
  ALTER TABLE workout_settings ADD COLUMN id uuid;
  UPDATE workout_settings SET id = user_id;
  ALTER TABLE workout_settings DROP CONSTRAINT workout_settings_pkey;
  ALTER TABLE workout_settings ADD PRIMARY KEY (id);
  ALTER TABLE workout_settings ADD UNIQUE (user_id);
  ```
- A workout exercise has a random UUID, as a program item does. A workout has each exercise once. A create or a swap that gives the workout an exercise that a stored exercise, not changed by the operation, already has gets `CONFLICT` on that exercise (see "Conflicts" below). An operation that adds the same exercise twice by itself is rejected with 400. A swap is an update of the exercise's `exerciseKey`, which keeps its ID and its sets, as the client already sends it. Send the set updates that the swap makes (`resetSetForExerciseSwap`) in the same operation, since the server checks the sets against the new exercise (`docs/sync-push-workout-exercise-update.md`).
- Replace a workout exercise's `supersetWithNext` with `supersetWith`: `NEXT` on the front exercise of a superset, `PREVIOUS` on the back one, and `NONE` otherwise. Every change that links or unlinks a pair, including a move that splits a pair (`reindexWorkoutExercises`) and a delete of one exercise of a pair, sends `supersetWith` for both exercises in one operation. Before it applies an operation, the server checks the supersets of each workout as the operation would leave it: each `NEXT` is followed by a `PREVIOUS` and each `PREVIOUS` is preceded by a `NEXT`. An operation that breaks this gets `CONFLICT` on the other device's exercises (`docs/sync-push-workout-exercise-update.md`).
- The server keeps a copy of the app's exercise catalog, with what each exercise measures, in `src/main/resources/exercise-catalog.json`. It rejects an exercise that is not in the copy with 400, and checks each set against its exercise as the operation would leave them, as the plan editor does (`areValidPlannedSets`): the set types the tracking type allows, and a reps range from 1 for an exercise that counts reps. `squat_bodyweight` may leave its reps empty in any training mode, since the server does not store the mode. Add a new exercise to the server's copy and deploy the server before the app is released; until then, a push with the new exercise fails with 400. The server keeps the equipment catalog the same way, with the weight methods each equipment supports, in `src/main/resources/equipment-catalog.json`.
- The server keeps the plan editor's limits (`programInputLimits`): 14 items in a program, 20 exercises in a workout, and 20 sets in an exercise. Two devices that each add offline can pass a limit together, and the later one gets `CONFLICT` on the stored resources of that parent.
- A workout set has a random UUID. A drop or myo set group is its first set, which has no parent and is a `DROP` or `MYO` set, followed by sets whose `parentWorkoutSetId` is the first set, with the same set type and nothing between them, as `areValidPlannedSets` requires. The server checks the groups of each exercise as the operation would leave it, as for supersets. Within an operation, send a group's first set before the sets that point to it. Deleting the first set of a group deletes the group; send only its `DELETE` (`docs/sync-push-workout-set-create.md`).
- A workout in a program references its item through `workouts.program_item_id`, which is unique and not null, instead of `program_items.workout_id`. The client's SQLite schema now does the same. An item without a workout, such as a rest day, has no workout row and no workout field.
- Within an operation, the server applies a parent's create before its children's, whatever order the client sends them in, so a program and its items can be created in one operation. Within a resource type, it applies deletes first, so a setting reset and created again for the same equipment, or a row that takes a deleted row's sort key, can be sent in any order.
- Conflicts: `CONFLICT` covers more than a stale base version. The server also responds with `CONFLICT` when another device's earlier changes make a change impossible, although the change's base version matched:
  - Its sort key is taken, its program item already has a workout, or its unique key is taken: a note on the same exercise, or a configuration for the same gym and equipment. The response carries the resource that has it.
  - The operation's end state breaks a rule that spans several resources: an exercise twice in a workout, a broken superset link, a broken set group, a set that does not fit its exercise after a swap, or more items, exercises, or sets in a parent than its limit. The response carries the other device's resources involved.

  The server finds these before it writes anything of the operation, so it applies nothing of that operation, and the operations before it stay applied. A change that references a missing resource, including one that another device deleted, or an operation that breaks a rule on its own, is still rejected: with 400, or with 500 when the database's unique key catches it, as for two of its items with one sort key. A device pulls a `DELETE` before it pushes and drops its pending changes to the deleted resource and everything below it (see the next item), so a deleted resource reaches the server only when the delete lands between the device's pull and push. The 400 rolls back that push, and the next sync pulls the `DELETE`. After pulling, merge the pending changes with the pulled state and check these rules on the result. When the device's own pending change breaks one, drop that change and keep the pulled state, so the change that reached the server first stays. For a taken sort key, generate a new key instead of dropping the change. The client currently sends the merged change again, which would get the same `CONFLICT` until `SyncConflictStalledError`.
- Deleting a parent deletes every resource below it, and the client sends and the server records only the parent's `DELETE`. Deleting a program deletes its items, their workouts, the workouts' exercises, and the exercises' sets through `ON DELETE CASCADE` on each child's foreign key. Within one operation, the server applies a parent before its children, and skips a change to a resource that a parent's `DELETE` earlier in the operation already took with it, including a create under that parent. It records nothing for a skipped change. A create under a parent that was never stored is still rejected with 400. The client currently sends a `WORKOUT` `DELETE` for each of the program's workouts along with the program's `DELETE`; stop sending them. A client deletes the children locally when it pulls the parent's `DELETE`, and drops its pending changes to the parent and to every resource below it. Pull returns no state for those children, so the client finds them in its local data before it deletes them. Without this, a pending change to a child is sent after the child is gone, and every push fails on it with 400. Its SQLite schema cascades from programs to items, but not to workouts, because `program_items.workout_id` points from the item to the workout, so delete the program's workouts explicitly or reverse that foreign key. Pull returns no state for a child that has neither a row nor a `DELETE`, although its earlier changes stay in the operations. The current client rejects a pull whose resources do not cover every changed resource, so it must accept this.
- `ddl-auto=update` adds columns but does not change an existing foreign key or move data, so rebuild a database created before these changes. Upgrading one in place needs the foreign key on `program_items.program_id` recreated with `ON DELETE CASCADE`, and each workout's `program_item_id` filled from `program_items.workout_id` before the column becomes not null:

  ```sql
  UPDATE workouts w SET program_item_id = i.id FROM program_items i WHERE i.workout_id = w.id;
  ```

- The log tables dropped `version`, `updated_at`, and `sort_key` for an integer `position`, and their foreign keys now cascade from `users` down to `set_logs`. `ddl-auto=update` keeps the old columns, and the not-null `sort_key` fails every insert, so rebuild `training_logs`, `exercise_logs`, and `set_logs` in a database created before this change.
- `training_logs.started_at` became nullable for rest logs. `ddl-auto=update` keeps it not null, which fails every `REST_LOG` create with 500, so run this in a database created before this change:

  ```sql
  ALTER TABLE training_logs
      ALTER COLUMN started_at DROP NOT NULL,
      DROP CONSTRAINT training_logs_workout_details,
      ADD CONSTRAINT training_logs_workout_details CHECK (
          type <> 'WORKOUT' OR (
              workout_name_snapshot IS NOT NULL AND length(trim(workout_name_snapshot)) BETWEEN 1 AND 40
              AND duration_seconds IS NOT NULL AND duration_seconds >= 0
              AND notes IS NOT NULL
              AND source_workout_id IS NOT NULL
              AND started_at IS NOT NULL
          )
      );
  ```

## Server versions

The server assigns version 0 to a newly created resource and increments the version by 1 for each applied change. The client currently uses 0 to mean that a resource is not on the server and expects the first version to be 1. Update the client as follows.

- Represent a resource that is not on the server with a null `server_version`. Make every local `server_version` column nullable and keep the non-negative check for non-null values. The columns are defined in `src/infrastructure/db/schema.ts` and `src/domains/goal/schema.ts`. When migrating a local database, set rows with `server_version = 0` to null.
- Send a null `baseVersion` for a create. An update or delete sends the resource's current server version, which can be 0.
- Replace the comparisons with `INITIAL_SERVER_VERSION` that choose between a create and an update with null checks. `settings-resources.ts` compares with the literal 0. When resetting a local account, `local-account.ts` sets `server_version` to 0; set it to null instead.
- When deleting a resource whose create is still queued, `workout-session/repository.ts` and `gym/gym-profile.ts` send `FIRST_SERVER_VERSION` (1) as the delete's base version. Send 0, the version that the queued create will produce.
- `push/parse-response.ts` rejects an applied result whose version is below 1. Accept 0.
- Version arithmetic that adds 1 for each applied change, in `conflict/resolve-pull-conflicts.ts` and `push/redundant-delete.ts`, stays valid.
- Remaining decision: whether migrated server data keeps its existing versions, which start at 1, so that synced local rows keep valid versions.

## Authentication

The server signs users in and issues its own tokens, replacing Supabase Auth (`docs/auth.md`). Update the client as follows.

- Sign in with Google Sign-In in place of `supabase.auth.signInWithOAuth`, and send the ID token to `POST /auth/google`. Store the returned `accessToken` and `refreshToken` in the Keychain, not in SQLite.
- Send the `identityToken` from Sign in with Apple to `POST /auth/apple` in place of `supabase.auth.signInWithIdToken`, with the formatted full name as `name` when Apple returns one. Apple returns the name only on the first sign-in, so keep it on the device until a sign-in with it succeeds, and send it again when retrying.
- Show the returned `name` as the account name in place of `user_metadata`. Both sign-ins and the refresh return it.
- Use the returned `userId` as the signed-in account's ID: for scoping local data, for `Purchases.logIn`, and in place of `session.user.id`.
- Send `Authorization: Bearer <accessToken>` on sync requests. The sync paths are now `POST /sync` and `POST /sync/pull`, without a user ID. Remove the `POST /join` call and the per-device server user mapping in `sync/account/server-user.ts` (the `sync.server-user.v1:*` keys).
- Users created through `POST /join` are not carried over. They have no Google or Apple identity, so signing in creates a new user, and the server data of the old one can no longer be reached. Only development databases have such users: delete them or recreate the database. Clear the development app's data before removing the mapping too, because its synced rows refer to the old user's resources.
- When a request gets 401, call `POST /auth/refresh` once and retry with the new access token. Do not send `Authorization` on `/auth/google`, `/auth/apple`, `/auth/refresh`, or `/auth/logout`: an expired access token there gets 401 even when the refresh token is valid. Let only one refresh run at a time. When the refresh itself gets 401, the device has been signed out, possibly by "sign out of every device" on another device.
- Sign out by draining the sync queue as now, then calling `POST /auth/logout` with the refresh token and deleting the stored tokens. Offer "sign out of every device" (`POST /auth/logout-all`) as a separate item in the security settings.
- Delete an account with `POST /account/delete` in place of the Supabase function `delete-account` (`docs/account-deletion.md`). The app must remember which provider the user signed in with, because the server does not return it. For Apple, call `AppleAuthentication.signInAsync()` just before the request and send its `authorizationCode` as `appleAuthorizationCode`; for Google, send `{}`. The confirmation text is no longer sent.
- After 204, clear the local data as now and call `Purchases.logOut()` at once. The server deletes the RevenueCat customer within about a minute, and a later purchase request with the old user ID could create it again. After 503 nothing was deleted: keep the local data and offer a retry.
- Remaining decision: what to do with changes that are still queued on a device that was signed out from another device, before its local account data is cleared.

## Request limits

- Each signed-in user may send 30 requests a minute. A request over the limit changes nothing and gets 429 with `Retry-After` in seconds. Retry after that time, as the app already does (`isRetryableSyncError`). See `docs/rate-limit.md`.
- A push carries at most 100 operations and must have a `deviceId`, or it gets 400. The app's `PUSH_BATCH_SIZE` is 100, so keep it at 100 or less.
- A workout log has at most 20 exercises, and each exercise at most 20 sets besides its warm-ups (the same as a workout) and at most 10 warm-ups. A log over that gets 400, which rejects the whole push, so the session must keep these limits before it completes.
- A warm-up scheme, an exercise's or the default, has 1 to 10 steps, or it gets 400.

## Access tokens signed with a key pair

- Access tokens are signed with ES256 instead of HS256, and carry the key's ID in `kid`. The app sends them as before.
- `GET /.well-known/jwks.json` publishes the public key without sign-in. The exercise asset worker should check an access token with it (`createRemoteJWKSet` on that URL, algorithm `ES256`) and needs no secret. Deploy the worker change with the app version that signs in with this server.
