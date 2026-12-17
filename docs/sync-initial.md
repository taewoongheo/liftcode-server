# First sync

**Status.** Describes the first sync that `InitialSyncTest` and `SyncPullConcurrencyTest` cover. A first sync gives a device everything the user has. A pull (`SyncPullTest`) then gives it only what changed since.

A device needs a first sync when it has no data of the account: a new device, a reinstalled app, a sign-in after a sign-out, or a sign-in with another account. It also needs one when a pull rejects its cursor because it missed deleted entries of the change log (`sync-change-log-retention.md`).

## Request

`POST /sync/initial`, with the access token and no body. The token names the user, and the device ID is not needed, because the server stores nothing about the device here. The first pull records the device.

## Response

```json
{
  "lastSequence": 101,
  "resources": [
    { "resourceType": "PROGRAM", "resourceId": "3c2e8f17-9a4d-4e6b-b0f5-7d1a2c8e9b36", "version": 2, "deletedAt": null,
      "state": { "name": "PPL", "progressStartedAt": "2026-11-26T09:00:00Z" } },
    { "resourceType": "PROGRAM_ITEM", "resourceId": "a7d03c5e-1f94-4b68-8c27-5e9b0d4f6a13", "version": 0, "deletedAt": null,
      "state": { "programId": "3c2e8f17-9a4d-4e6b-b0f5-7d1a2c8e9b36", "sortKey": "V0" } }
  ]
}
```

| Key | Meaning |
|---|---|
| `lastSequence` | The last change that the resources include. Send it as `afterSequence` in the next pull. 0 when the user never pushed. |
| `resources` | The current state of each resource, in the same shape as in a pull. Deleted resources are left out. |

A parent comes before its children, so the device can insert the resources in order with foreign keys on. The first set of a drop group comes before the other sets of the group.

The response is complete: there are no pages and no second request. It is compressed when the request accepts gzip. Three years of workouts, 624 logs of 24 sets, take 4.0 MB, or 0.5 MB compressed.

## Server processing

1. Lock the user's row in shared mode. Respond with 401 if the user was deleted.
2. Read the resources of each type from their tables.
3. Read the sequence of the user's last change, also when its entry was deleted.

The lock makes the resources and `lastSequence` describe the same moment. A push locks the row in exclusive mode, so it waits until the first sync ends. Without the lock, this could happen:

| Time | First sync | Another device's push |
|---|---|---|
| t1 | Reads the program, named "PPL" | |
| t2 | | Renames it as change 101 and commits |
| t3 | Reads 101 as the last sequence | |
| t4 | Returns "PPL" with `lastSequence` 101 | |

The device would pull changes after 101, never receive the new name, and keep "PPL".

The resources come from the tables and not from `sync_change_log`, so they stay complete when old log entries are deleted.

## Client processing

In one local transaction, delete the data of any other account on the device, insert the resources, and save `lastSequence`. Then pull from `lastSequence`. If the request fails or the app stops before the transaction commits, send the request again.

Data made as a guest is not deleted. The app queues it as creates and pushes it after the first sync. Some resources exist once for each user or key, such as the default warmup scheme or the note on an exercise. When the account already has one, keep the account's and drop the guest's create before the push, as `applyPull` does now. Otherwise the server answers the create with `CONFLICT` and stops there, and the creates after it wait for another pull and push.

## Differences from the current client

The client has no request for the first sync. `prepareInitialSync` (`src/infrastructure/sync/account/initial-sync.ts`) saves 0 as the last pulled sequence, and the next pull reads the whole change log. This works only while the log keeps every entry. Before old entries are deleted, send `POST /sync/initial` there and save the returned `lastSequence` instead of 0.
