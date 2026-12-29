# Sync

The protocol is `../MyBrowserWindows/docs/SYNC.md`, the model `../MyBrowserWindows/src/Core/Sync/*.cs`. Verified against the PC version 23.12.2026 (`7d5d767`), profile color 26.12.2026 (`df67a6a`), deleted profile and vanished keys 26.12.2026 (`415db1c`), main profile name 29.12.2026 (`6d13012`);
`app/src/test/resources/sync-vectors.json` is a copy of its `docs/sync-vectors.json` from commit `6d13012`. Verify again before working: the protocol changes.

## Who is responsible for what (`sync/`)
- `JsonText` — JSON as text: values from other devices are stored and passed on letter for letter, compared as values.
- `SyncState` (`SyncItem`) — section records, `diff`, `merge`. Pure logic.
- `ProfileRecords` — profile data ↔ records; `PhoneRecords` — the phone's bookmarks, history and home screen buttons (`hb/`, `hbo`: the PC has none, it keeps them and passes them on). The data is immutable: applying means getting new data.
- `SyncEngine` — a pass, image batches, upload, connection check (`test`), deleting own folder (`deleteOwn`), size estimate (`dry` with `MemoryStore`).
- `SyncHost` — what the core needs from the app; `AppSyncHost` is the app itself: reads and changes the open profile on the main thread, a closed one without a password in files.
- `SyncCrypto` — key, MBS1, fingerprint; AES and PBKDF2 are from `ProfileVault`. `S3Client` (`ObjectStore`) — storage. `SyncConnection` — setup fields and their validation.
- `CommonRecords` — settings and profiles ↔ records, list of known keys (`supports`). Pure logic.
- `SyncSettings` — `data/sync/settings.json`, secrets sealed with `KeystoreBox` (Android Keystore, key `sync`). `SyncRhythm` — when a pass runs. `SyncTexts` — size and connection in words.
- `OtherTabs` — other devices' tabs and requests to close (`t-`, `q-`); lies in the profile's `other-tabs.json`, encrypted for a password-protected profile. `SyncJournal` — the journal: a pass's `SyncReport`, record kinds, `data/sync/journal.json`, the last 50. Both are pure logic.
- `RequestStats` — "Statistics": requests to the storage per month, `data/sync/requests.json`. Every attempt is counted (`S3Client.onRequest`). The numbers travel to other devices inside `manifest` (`Requests`, SYNC.md);
  **nothing is sent just for their sake** — otherwise the counter itself would create requests. So others' numbers are as of their last upload. The size estimate (`dry`) is not counted.
- `SyncHub` — all this in the running app: enabling, passes, stopping, questions, state for the screen. Main thread. Menu, color and journal — `ui/SyncMenu.kt`, settings — `ui/SyncScreen.kt`, also `SyncQuestions` (windows over everything) there.

Everything is blocking, do not call from the main thread. `SyncException` texts are for the user; `S3Exception.details` is for the report, there are no keys in it.

## Rules
- **New data that is synced:** the key goes into `CommonRecords.supports`, a user edit goes through `AppData`, and it calls `onEdit(quiet)` (`quiet` — changes all the time, can wait and does not change the color:
  history, tabs, icons). What came from the cloud is put with `AppData.sync…` — without `onEdit`, otherwise a pass would trigger a pass.
- A key becomes known only if on the phone it means the same as on the PC. The rest lies with `hl`, `p` without `l` and is passed on. A key whose answer became "yes" after an update
  is first applied, then put into the snapshot (except `ui/` — `diff` knows about them itself).
- `read` returns the same `files` object while the profile is open; for a closed one too (`closedFiles`). `commit` compares by reference: the user was earlier — `false`, the core will repeat.
- `flush` = `AppData.save()`: waits for the writes and **throws the error**. `DelayedSave` does not lose data after a failure. The state must not get ahead of the data.
- **A broken data file is not "everything deleted":** `JsonStore.onBroken` erases the sync state of this section, and the data comes back from the cloud. Connect a new data file the same way.
- Before any action on a profile `ProfileManager.work` calls `SyncHub.pause()`: the pass breaks off at once even if the network is silent (`S3Client.cancellable`), and it is waited for. `lock()` cannot wait — it calls `cut()`:
  after it the pass changes nothing. While `ProfileManager.busy`, passes do not start.
- `SyncState.place` is whose state this is (address, bucket, folder). Another folder connected — we start as for the first time: the cloud takes precedence, deletions from the test folder do not move into the working one.
  The PC does not have this.
- A profile deleted on another device is not reconciled until the user answers: its key was deleted along with it, and the data would go out unencrypted. "Keep" (`SyncEngine.restoreProfile`, in one piece) restores everything from `CommonRecords.OF_PROFILE`:
  add a new record that belongs to a profile there too. Until the answer do not touch the color and avatar file (`CommonRecords.keeps`): if the deletion is applied, there is nothing to restore.
  The profile came back to life without an answer (renamed here or kept on another device) — the core restores the other records itself after `merge`: `CommonRecords.restoreRevived`, rules shared with the PC (`src/Core/Sync/ProfileRecords.cs`),
  change only together. There too — renamed here later than deleted there, but before the deletion arrived: `profile` and `pcrypto` in file `c` were deleted at the same instant (equal `s` and `d`) — the profile was deleted as a whole.
- **A profile here has a password but there is no live `pcrypto` — its files are never uploaded** (`syncProfile`, the reason is in `skipped`): otherwise they are sealed only by the sync password. The password was removed on another device, or an old PC version restored the profile
  without keys; the records do not tell them apart (`lostKeys`), so we ask: `SyncQuestion.LostPassword`. "Restore password" — `restoreProfile`; removed here too — it is synced unencrypted.
  "Not now" — the window does not pop up by itself until a restart, but stays in the menu and sync settings.
- **A password was set on a closed profile or on another device** (not yet entered here) — data cannot be uploaded, but the old files without the profile key lie in the cloud. `SyncEngine.reseal` takes them from its own folder and seals them with the profile's public key;
  the content is the same, so nothing vanishes for others. The old file stays in force until a new one has taken its place; `k-*` batches get new names, old ones are deleted after `manifest`. Each file is checked on its own: `Sealed` in `published.json`
  (file → key mark, as on the PC) — sealed or does not exist, do not look again. One cannot judge by the `b-` pointer alone: the profile was sealed in the middle of a pass — `t-` could have stayed unencrypted. For pictures the sign is `seal:` in `b-`,
  it goes last: interrupted — the next pass repeats. Profile data and state are neither read nor changed here. Old batches are deleted the same way on any password change. What was not sent goes when the profile is opened.
- **Profile color** (`pcolor/<id>`, SYNC.md 5.1): `CommonRecords.applyColors` after `apply` — a new profile arrives with its own at once. No profile yet — the record waits (`isDone`); not a color or a bad id — skipped.
  Deleting the record means "default". The PC's protection against an older version on the same data (`own` in `common.json`) is not needed here: Android does not install an old
  version over a new one, and there is no copy of the data (`allowBackup=false`).
- **Profile name and notifications** are merged separately (SYNC.md 5.1, `profileFields`): `CommonRecords.profilesBefore` → diff → `profileEdits`, `retypeName` → merge → `mergeFields`.
- **Weather** (`ui/Weather…`, seven settings, `CommonRecords.WEATHER`): between phones only, the PC keeps the records and passes them on. No city — no `ui/WeatherCity` record; deleted — no city here. A broken or out-of-range value changes nothing.
  Weather nobody has set up (`isUntouchedWeather`) is not sent at all, so defaults never pass for a choice; the first change sends the whole set, and from then on it is ordinary records. Where the phone's weather meets the cloud's for the first time
  (first connection or first pass after the update), the cloud's wins whatever the times and device ids: `awaitWeather` before `diff`. Only what the cloud lacks is sent.
- **Name of the main profile** (`pname/default`, SYNC.md 5.1; `data/MainName`): `profile/default` gets the recorded word (`storedName`), not the shown name. The record exists only if the user typed "Основной" or "Main" themselves; it is not deleted
  and is not part of `OF_PROFILE`: the main profile cannot be deleted. The first sync — `isUntouchedMain` in `diff` and `keepTypedName` after `merge`: the default name does not beat a typed one. Change only together with the PC (`src/Core/MainName.cs`).
- A password was set on a profile on another device: here it is the same password and the same keys (`ProfileManager.takePassword`), do not create your own.
- **Quiet files** (`h-`, `t-`): `SyncEngine.publish` holds them 5 minutes from the first noticed change (`quietSince`), the old version stays in `manifest`. At once: `run(quiet = true)`
  (the menu or sync settings are open, the app left the screen), a tab was closed on request (`urgent`), the cloud has no such file yet or it is sealed with the profile's previous key.
- **Call** (`SyncHub.callOthers`, `SyncEngine.call`, `Call` in `manifest`; PC `docs/SYNC.md`, 7): the sync menu was opened — other devices at their next check send the quiet files too.
  While the menu is open (no longer than 2 minutes), passes run every 5 s (`SyncRhythm.watch`). An answered call is remembered in `Remote.answered`, only after a successful upload. In the background the phone does not see calls.
- **Requests to close:** the executed version of another's `q-` is remembered in `OtherTabs.answered`. Another's file failed to read — everything known about the device stays (`silent`).
- **Removing another device** (`SyncEngine.removeDevice`, the bin in the settings): the only case when another's folder is written to; the rules are in the PC's `docs/SYNC.md`, 9. A removed device that is alive sends its files again (`forgetLost`).
- **Color** — `SyncPhase.of`: only non-quiet edits (`edits`, `sentEdits`) and a pass started by the user (`byUser`) count. The ordinary once-a-minute check does not change the color.
- A pass without changes writes nothing: neither journal nor tabs. The same error in a row — one journal record.
- Rhythm: 5 s after an edit, once a minute on screen, one pass on going to the background; after an error 1, 2, 4, 8, 10 minutes. No timers in the background. Turned off — we do not even touch the Keystore.
- **Closing by swiping from recents:** Android kills the process 30–500 ms after `onStop`, the pass does not make it. So in `onPause`, if there is something to send, `SyncJob` is scheduled — an expedited `JobScheduler` job:
  the process is killed — the system raises it again at once without a screen, and `SyncHub.sendLeft` sends the remainder. No network — the job waits for it. There is no notification and must not be (the user's request): a foreground service requires one, and
  the 10 s grace applies no more than once in 2 minutes. In the new process a password-protected profile is closed: if it was killed before the end of the pass, this profile's tabs go when it is opened. A password-protected profile closes after the upload (`ProfileManager.lockWhenSent`), and if the app was opened earlier, at once.
- Http — only `127.0.0.1` and only in the debug build (`SyncConnection.allowLocal`).
- App data moved to another phone: the Keystore key will not fit — a new device id, sync turned off, enter the secrets again.
- Secrets — not in `rememberSaveable`, not in the log; the sync screen is hidden in recents (`Ui.isPrivate`).
- The core hands over extension data (`x-…`) at the first enabling of the extension (`EXTENSIONS.md`), the phone does not publish its own.

## Where it is done differently from the PC (no difference in the cloud)
- An interrupted upload is remembered on disk (`Unfinished` in `published.json`): Android kills the app more often. After a restart `manifest` is finished, pictures do not go a second time.
- When listing, own vanished files are uploaded again, and everything extra in own folder is deleted, including files under the previous sync password.
- After a restart a pass without changes writes nothing to disk.
- Unknown fields of known records are kept on an edit on the phone (`PhoneRecords.keepUnknown`).
- A tab address — only `http://` and `https://`; a device id with `/` is not accepted.

## Protocol peculiarities (the same as on the PC)
- The order of bookmarks that are not in the common order list (right after simultaneous edits of one folder) may differ between devices: `Apply` starts from
  the order that was shown, not from the common one. The folder contents are always the same (`randomEditsComeTogether`: 100 random histories on three devices). Cured by any reorder in the folder.
- "Undo" after a mass deletion restores bookmarks, but those whose order is already written without them go to the end of the folder.
- The app was killed between writing data and state — what was applied counts as an edit of this device: the value is the same, the time newer.
- Tree: `Bookmarks.parents` repeats `ApplyBookmarks` step for step. Do not change, otherwise the folders of phone and PC would diverge.
- Old pictures that no records refer to any more are not removed from the index.

## Checks
`SyncVectorsTest` — PC examples, `SyncDevicesTest` — the "two devices" of section 10 and interruptions, `SyncStateTest`, `S3ClientTest` (local server). `TestDevice` is a device in memory;
`PcRecords` in it is the PC apps, repeated only for tests. On the phone: `sync-vectors.json` in `cache/`, `am start -n com.diemonic.myBrowser/com.lokal.browser.TestSyncActivity --es vectors sync-vectors.json`, answers —
`logcat -s MBCheck`. `OtherTabsTest`, `SyncJournalTest` — tabs and journal. `HomeButtonsSyncTest` — home screen buttons, `WeatherSyncTest` — weather settings, both also through the PC and an older phone. `ProfileColorSyncTest` — colors, including through a device without them. `ProfileDeletedSyncTest` — a profile deleted on another device: avatar, color, password before the answer and after; the password exists here but there are no keys in the cloud; renamed before the deletion arrived; a password set on a closed profile or on another device, an interruption at every file. `SyncAppTest` — everything between the core and the app that does not need Android. The real cloud — only with the user and first in the `mybrowser-test` folder.

Phone (SM-S9210, debug build 1.0.50, cloud in memory, no network): key 1.6 s (since 1.0.135 0.3 s); 6 MB encrypted in 0.17 s, opened in 0.05 s; 970 bookmarks, 5000 history records and 200 icons:
first pass 0.24 s, receiving everything on the second device 0.67 s, a pass without changes 0.12 s, 10 new pages 0.4 s.

### Checking on the phone without the cloud
`. tools/sync_check.sh` → `save_data` → your own data through `put` → `install` → `s3_up`. A fake storage is raised (`tools/fake_s3.py`: checks the signature, `/_ls`, `/_log`, failures `/_mode?drop=1&only=PUT&after=2`,
`/_mode?delay=1`) and a second device (`SyncPeer`: `peer links name 5`, `peer sync`, `peer profile`, `peer password`, `peer name word` — the main one's name, …; `peer seals id` — whether the profile's files are sealed with its key). `fill` fills the screen with made-up keys. In your own data turn error reports off
(`ErrorReports:false`). At the end: delete your profiles through the app, `restore_data`, `s3_down`. `adb reverse --remove` does not break an open connection: for no network use `/_mode?drop=1`.
