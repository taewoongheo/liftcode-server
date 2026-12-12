# Sync push: create a workout set

**Status.** Describes the create that the tests in `SyncPushWorkoutSetCreateTest`, `SyncPushWorkoutSetCreateValidationTest`, and `SyncPullTest` cover. Updates and deletes are described in `sync-push-workout-set-update.md` and `sync-push-workout-set-delete.md`.

## Request

Workout sets use the same endpoint and request shape as exercises: `POST /sync/{userId}`. Each planned set is its own `WORKOUT_SET` resource with its own random UUID and version. An exercise and its sets can be created in one operation.

```json
{
  "deviceId": "6f1c2a7e-3b4d-4c5e-9f60-718293a4b5c6",
  "operations": [
    {
      "operationId": "3c4d5e6f-7a8b-4c9d-0e1f-2a3b4c5d6e7f",
      "occurredAt": "2026-12-10T11:00:00Z",
      "changes": [
        {
          "resourceType": "WORKOUT_SET",
          "resourceId": "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
          "changeKind": "CREATE",
          "baseVersion": null,
          "values": {
            "workoutExerciseId": "9d4f1b27-3c8e-4a65-b0d2-7e1f3a5c6b84",
            "parentWorkoutSetId": null,
            "sortKey": "V0",
            "setType": "WORKING",
            "targetRepsMin": 8,
            "targetRepsMax": 10,
            "targetDurationSeconds": null,
            "targetDistance": null
          }
        }
      ]
    }
  ]
}
```

## Values

| Key | Type | Meaning |
|---|---|---|
| `workoutExerciseId` | UUID | The set's exercise. It exists on the server or is created in the same operation. It never changes. |
| `parentWorkoutSetId` | UUID or null | The first set of the set's drop or myo group, or null for a set outside a group and for the first set of one. |
| `sortKey` | string | The set's position in its exercise, as a fractional index. Sets sort in ascending key order. |
| `setType` | string | `WORKING`, `WARMUP`, `DROP`, `MYO`, or `FAILURE`. |
| `targetRepsMin`, `targetRepsMax` | integer or null | The reps range, each from 0 to 9999, with the minimum not above the maximum. |
| `targetDurationSeconds` | integer or null | From 0 to 999999. |
| `targetDistance` | number or null | Kilometers, from 0 to 1609343.98390756 (999,999.99 miles). |

Every key is required. The keys marked "or null" may be null.

### What a set may hold

A set must fit what its exercise measures, as the client's plan editor requires (`areValidPlannedSets`). The server looks up the exercise in its copy of the app's catalog (`exercise-catalog.json`).

| Tracking type | Set types | Required targets |
|---|---|---|
| `REPS`, such as `pull_up` | `WORKING`, `WARMUP`, `MYO`, `FAILURE` | `targetRepsMin` and `targetRepsMax`, each from 1 |
| `WEIGHT_REPS`, such as `barbell_bench_press` | all five | `targetRepsMin` and `targetRepsMax`, each from 1 |
| `TIME`, such as `plank` | `WORKING`, `WARMUP` | none |
| `TIME_DISTANCE`, such as `running` | `WORKING`, `WARMUP` | none |

`squat_bodyweight` may leave both reps targets null. The client allows this in one training mode, which the server does not store, so the server allows it in every mode.

A swap changes an exercise's key (`sync-push-workout-exercise-update.md`), so a set can stop fitting because of another device's swap. The server checks each set against its exercise as the operation would leave them. A set and an exercise that the operation does not change already fit, since both were checked when they were stored. When a set does not fit:

- if the operation adds or changes the set but not the exercise, another device may have swapped the exercise, so the response is `CONFLICT` on the exercise.
- if the operation swaps the exercise but leaves the set, another device may have added the set, so the response is `CONFLICT` on the set.
- if the operation changes both, it contradicts itself, and the request is rejected with 400.

### Drop and myo set groups

A group is a `DROP` or `MYO` set without a parent, followed by sets whose `parentWorkoutSetId` is that first set, with the same set type and no other set between them. The first set cannot have a parent itself.

```
"a0" WORKING   parent null
"b0" DROP      parent null      ← first set of a group
"c0" DROP      parent b0
"d0" DROP      parent b0
"e0" WORKING   parent null      ← the group ends here
```

Two devices can break a group together while each keeps it, by adding different sets offline: the phone adds a working set after the group, and the tablet adds a drop set to the end of the group. Both pick a key after `d0`, so the tablet's drop set can land after the working set. The server checks each exercise as the operation would leave it, and the later device gets `CONFLICT` on the other device's sets involved, as for supersets (`sync-push-workout-exercise-update.md`).

An exercise has at most 20 sets. Two devices can pass the limit together, and the later one gets `CONFLICT` on the exercise's stored sets.

## Server processing

1. If the operation ID was already applied, return the stored result.
2. Reject the request with 400 if `baseVersion` is not null, a key is missing or unknown, a key that cannot be null is null, `sortKey` is not canonical, a target is out of range, `targetRepsMin` is above `targetRepsMax`, or `parentWorkoutSetId` is the set's own ID.
3. If a set with the same ID exists and belongs to the user, respond with `CONFLICT` and its current version. If it belongs to another user, reject the request with 400.
4. If a stored set in the exercise that the operation does not change already has the `sortKey`, respond with `CONFLICT` and that set's version.
5. Check each exercise the operation touches, as the operation would leave it: at most 20 sets, every group as described above (`ExerciseSetList`), and every set fits the exercise (see "What a set may hold"). If a rule is broken, respond with `CONFLICT` and the other device's sets involved. If only sets the operation changes are involved, the operation contradicts itself, and the request is rejected with 400. A parent in another exercise, or one that does not exist, breaks a group.
6. Apply the operation's changes with each parent before its children. Exercises are applied before their sets, and the sets in the order the client sent them, so send the first set of a group before the sets that point to it. A set sent before its parent is rejected with 400.
7. When applying the set, reject the request with 400 if the exercise does not exist, including one that another device deleted, or belongs to another user.
8. Save the set at version 0 and record the change in `sync_change_log` with every value as the server stored it, null values included.

A conflict in steps 3 to 5 applies nothing of the operation, and a 400 fails the whole push, as for exercises.

## Response

```json
{
  "results": [
    {
      "operationId": "3c4d5e6f-7a8b-4c9d-0e1f-2a3b4c5d6e7f",
      "status": "APPLIED",
      "sequence": 63,
      "resources": [
        { "resourceType": "WORKOUT_SET", "resourceId": "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d", "version": 0 }
      ]
    }
  ]
}
```

## Pull state

Pull returns a set that still exists with every value, null values included:

```json
{
  "resourceType": "WORKOUT_SET",
  "resourceId": "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
  "version": 0,
  "deletedAt": null,
  "state": {
    "workoutExerciseId": "9d4f1b27-3c8e-4a65-b0d2-7e1f3a5c6b84",
    "parentWorkoutSetId": null,
    "sortKey": "V0",
    "setType": "WORKING",
    "targetRepsMin": 8,
    "targetRepsMax": 10,
    "targetDurationSeconds": null,
    "targetDistance": null
  }
}
```

## Differences from the current client

- The client sends sets inside the workout's values as `setLists`, with integer `position`. The server takes one `WORKOUT_SET` change per set with a string `sortKey`.
- The client sends set types in lowercase, such as `working`. The server takes uppercase names.
- The client saves a group by inserting every set without a parent and then setting `parent_workout_set_id` (`persistWorkoutSets`). It must send each set's parent in its create, with the first set of the group first.
