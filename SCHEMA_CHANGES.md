# Schema Changes

Server schema changes to account for when updating the LiftCode client.

## Fractional indexing for ordered items

- Server mappings use a string `sort_key` in place of integer `position` for workout exercises, workout sets, exercise logs, and set logs. Keys sort in ascending order and are unique within the parent list. `ProgramItem` also uses the shared `OrderedItem` mapping.
- When migrating existing rows, assign keys in the original `position` order within each parent list. When updating the client, preserve list order across sync and use fractional keys wherever the client needs to generate or compare server sort keys.
- Generate a new key at a random point between its neighbors' keys, not at their midpoint. Two devices that insert at the same position while offline compute the same midpoint, and the second push would then fail on the duplicate key. A random point makes that collision unlikely. Inserting a row never changes the keys of existing rows, so a device that pushes a long-queued insert adds its row between the neighbors it last saw and leaves the other rows unchanged.
- Moving a row is an update of that row's key alone, also to a random point between its new neighbors. The parent and the other rows keep their keys and versions, so two devices that move different rows do not conflict. Two devices that move the same row conflict on its version.
- The server checks only that a key is a canonical fractional index, and rejects a duplicate key within the parent list with 400. That rejection fails the whole push. Program items follow this rule now; the other ordered rows will follow it when they are synced.

## Standalone workouts

Store a standalone workout directly in `workouts`. When migrating client programs with `training_mode = 'workout'`, keep the workout ID and update references to the wrapper program. Create and sync standalone workouts without a program row or a `training_mode` field.

## Program progress and completions

- Store the current progress boundary in nullable `programs.progress_started_at` (`timestamptz`). Null means the program has not started. Set it on the first start and replace it on each restart; preserve previous training logs. Omit `program_runs` from the new server schema. When implementing scheduling, derive the next item from completions belonging to the current progress period and the current program order. Start at the first item when there is no completion and wrap after the last item. Scheduling and client migration remain to be implemented.
- Migrate workout completion details and rest completions into `training_logs` with type `WORKOUT` or `REST`. Repoint exercise logs to `training_log_id`. Preserve the program ID, item ID, program name, and item position at completion. Standalone workouts have no program context.
- Capture and sync both `started_at` and `completed_at` for rest entries. Existing client rest records contain only `completed_at`; handling missing historical start times remains a migration decision.
- Update scheduling and sync to read completion history from the logs.

## Default gym

The server stores the default gym in `users.default_gym_id` and has removed `gym_settings`. Migrate each user's existing selection and sync future selection changes with the user version.

- Before deleting the selected gym, clear `User.defaultGym` and flush the user in the same transaction so its version increments. The FK no longer uses `ON DELETE SET NULL`; deleting a selected gym without first clearing the reference is rejected. Implement this orchestration in the future deletion service, and replace the existing FK action when migrating an existing database.
- Deleting a user deletes all gyms they own through `gyms.user_id` (`ON DELETE CASCADE`).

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

Identify each equipment configuration by a deterministic sync UUID derived from its gym and equipment, as for other keyed settings. The pair `(gym_id, equipment_id)` stays unique. Each configuration has its own version. When updating client sync, use the configuration's version for edits to its weight method, bar weight, ranges, and plates.

## Equipment weight range positions

Keep each range's stored integer `position` when loading, editing, and syncing it. Display ranges in ascending position order. The client currently rewrites the full list using array indices. Update it to insert, edit, or delete only the affected rows. Preserve gaps after deletion and append new ranges at `max(position) + 1` for the same gym and equipment, starting at 0 for an empty list.

## Equipment bar weight

Each gym and equipment pair has at most one bar weight. Store it in the nullable `gym_equipment_weight_settings.bar_weight` column alongside `bar_unit`. When migrating, copy the existing value by `(gym_id, equipment_id)` before dropping `gym_equipment_bar_settings`. A missing row maps to null. Switching weight methods preserves the saved bar weight.

## Warmup schemes

- Merge `warmup_default_settings` and `exercise_warmup_settings` into `warmup_schemes`. A user default uses the user's ID as its primary key and has a null `exercise_key`. Exercise overrides are unique per user and exercise.
- Merge `warmup_default_steps` and `exercise_warmup_steps` into `warmup_steps`. Preserve each step's position, weight percentage, and optional rep count under its `scheme_id`. Saving edits replaces the scheme's ordered list.

Reset a customization by deleting its scheme. Resolve an exercise override first, then the user's default, then the built-in 40% × 8, 60% × 5, and 80% × 3.

## Goals, body measurements and exercise notes

- Use the existing deterministic exercise-note sync UUID as the primary key of `exercise_notes`. The pair `(user_id, exercise_key)` stays unique. Clearing a note keeps its ID and stores null.
- Keep the user's local `measured_on` date when syncing a body measurement. The server manages its audit timestamps separately from the time of measurement.
- Send the user's selected distance unit explicitly. The server defaults to `KM` and a fresh client database defaults to `mi`.

## Workout and statistics settings

- Identify each rest timer override by the client's deterministic keyed-settings UUID. The pairs `(user_id, category)` and `(user_id, exercise_id)` stay unique. Every device must derive the same ID for the same pair so that concurrent offline edits target one resource.
- Map client `exercise_key` to server `exercise_id` and `duration_seconds` to `duration`. Duration remains an integer number of seconds. Null clears an override and zero explicitly disables the wait.
- Preserve SQL null for unconfigured statistics favorites and a JSON empty array for an explicitly empty selection.
- Store the home selection in `users.program_id` or `users.workout_id`. A table check prevents both from being populated; both may be null before a selection. Update client storage and sync to use these references instead of `program_state.active_program_run_id`.

## Row-level sync

- Sync each server row as its own resource with its own ID and version. A workout, each of its exercises, and each of its sets are separate resources, as are program items. Replace the aggregate workout payload (`exerciseList`, `setLists`) and the program `removedItemIds` field with one change per row.
- A push change carries the resource type, resource ID, change kind, base version, and values. An update sends only the changed fields. A delete sends no values. Resource types, change kinds, and push result statuses use uppercase constant names, such as `WORKOUT_SET`, `UPDATE`, and `APPLIED`. The client currently sends and expects lowercase values, such as `program`, `create`, and `applied`.
- The server records each applied operation in `sync_change_log`. Its server-assigned `sequence` is the pull cursor. Retrying an operation with the same `operationId` applies it once.
- Pull returns operations in sequence order and, as before, `resources`: one current state for each resource those operations changed, except a child deleted along with its parent (see below). Each change carries the resource type, resource ID, change kind, resulting version, and the values the server applied. Apply the states in `resources`. Use the operations to acknowledge queued operations and to find the fields the server changed.
- When a resource has unsent local changes, treat the keys of each pulled change's values as the fields the server changed. Remove the `logicalFields` expansion of nested payloads.
- Record a row deletion only as a `DELETE` change in `sync_change_log`. There is no tombstone table. Pull reports a deleted resource from its `DELETE` change, with no `state`.
- Every synced row has a UUID resource ID. Workouts and other user-created rows use random UUIDs. Rows that must be unique per key, such as rest timer overrides and equipment configurations, use deterministic UUIDs.
- A workout exercise has a random UUID, as a program item does. The server does not check that a workout has each exercise once: two devices that add the same exercise to a workout offline both keep theirs, and the client must accept a pulled workout that has the same exercise twice (`study/10-deterministic-id-reuse.md`). An update can change `exerciseKey`, so a swap keeps the exercise's ID and sets.
- Replace a workout exercise's `supersetWithNext` with `supersetWith`: `NEXT` on the front exercise of a superset, `PREVIOUS` on the back one, and `NONE` otherwise. Every change that links or unlinks a pair, including a move that splits a pair (`reindexWorkoutExercises`) and a delete of one exercise of a pair, sends `supersetWith` for both exercises in one operation. Two links that share an exercise then conflict on it. After merging pulled state with pending changes, check the workout's supersets (each `NEXT` followed by a `PREVIOUS` and each `PREVIOUS` preceded by a `NEXT`) and drop the device's own pending `supersetWith` changes that break them, so the link that reached the server first stays (`docs/sync-push-workout-exercise-update.md`).
- A workout in a program references its item through `workouts.program_item_id`, which is unique and not null, instead of the client's `program_items.workout_id`. An item without a workout, such as a rest day, has no workout row and no workout field.
- Within an operation, the server applies a parent's create before its children's, whatever order the client sends them in, so a program and its items can be created in one operation.
- A change that references a missing parent, including one that another device deleted, is rejected with 400. A duplicate sort key is rejected with 400 (see "Fractional indexing for ordered items").
- Deleting a parent deletes every resource below it, and the client sends and the server records only the parent's `DELETE`. Deleting a program deletes its items, their workouts, the workouts' exercises, and the exercises' sets through `ON DELETE CASCADE` on each child's foreign key. The client currently sends a `WORKOUT` `DELETE` for each of the program's workouts along with the program's `DELETE`; stop sending them. A client deletes the children locally when it pulls the parent's `DELETE`. Its SQLite schema cascades from programs to items, but not to workouts, because `program_items.workout_id` points from the item to the workout, so delete the program's workouts explicitly or reverse that foreign key. Pull returns no state for a child that has neither a row nor a `DELETE`, although its earlier changes stay in the operations. The current client rejects a pull whose resources do not cover every changed resource, so it must accept this.
- `ddl-auto=update` does not change an existing foreign key, so a database created before the cascade needs the foreign key on `program_items.program_id` recreated with `ON DELETE CASCADE`, or the schema rebuilt.

## Server versions

The server assigns version 0 to a newly created resource and increments the version by 1 for each applied change. The client currently uses 0 to mean that a resource is not on the server and expects the first version to be 1. Update the client as follows.

- Represent a resource that is not on the server with a null `server_version`. Make every local `server_version` column nullable and keep the non-negative check for non-null values. The columns are defined in `src/infrastructure/db/schema.ts` and `src/domains/goal/schema.ts`. When migrating a local database, set rows with `server_version = 0` to null.
- Send a null `baseVersion` for a create. An update or delete sends the resource's current server version, which can be 0.
- Replace the comparisons with `INITIAL_SERVER_VERSION` that choose between a create and an update with null checks. `settings-resources.ts` compares with the literal 0. When resetting a local account, `local-account.ts` sets `server_version` to 0; set it to null instead.
- When deleting a resource whose create is still queued, `workout-session/repository.ts` and `gym/gym-profile.ts` send `FIRST_SERVER_VERSION` (1) as the delete's base version. Send 0, the version that the queued create will produce.
- `push/parse-response.ts` rejects an applied result whose version is below 1. Accept 0.
- Version arithmetic that adds 1 for each applied change, in `conflict/resolve-pull-conflicts.ts` and `push/redundant-delete.ts`, stays valid.
- Remaining decision: whether migrated server data keeps its existing versions, which start at 1, so that synced local rows keep valid versions.
