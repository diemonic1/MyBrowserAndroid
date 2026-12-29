# Stage 9 — what to check by hand

Almost nothing: the sync core is done, it has no screen, it is not enabled in the app yet. Build 1.0.50 is already on the phone.

1. The browser opens and works as before.
2. Bookmarks → folders and order as before.

Exchange with the cloud and the PC is checked at stage 10.

## What it was checked with without you
- All examples from `sync-vectors.json` on the computer; on the phone the same, except the fingerprint, the old history id and two of the three storage requests.
- All "on two devices" checks from `SYNC.md`, section 10, by tests on the computer, the cloud is fake, in memory. The tests are `SyncDevicesTest`.
- The storage client on a local fake server: read, write, list, delete, refusals, overload, interruption, wrong keys.
- Speed on the phone — `docs/agents/SYNC.md`.

The real storage was not used, keys and password were neither requested nor read.
