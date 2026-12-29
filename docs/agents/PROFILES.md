# Profiles

Requirements — `docs/SPEC.md`, 8. Format and keys — as on the PC (`../MyBrowserWindows/src/Core/ProfileVault.cs`, `SYNC.md` 3.4).

## Who is responsible for what
- `profiles/ProfileManager` — all actions, one at a time, under a splash (`busy` → `ui/Profiles.kt`, `ProfileCover`); auto-close.
- `data/Session` — the open profile: its files, deferred writes, key. `AppData.prepare` reads in the background, `show` substitutes, `close` finishes writing and erases.
- `profiles/ProfileVault` — MBV1 (encryption), `ProfileSealing` — moving files there and back, `VaultFiles` — the `ProfileFiles` of a password-protected profile.
- `profiles/WebProfiles` — WebView profiles. `ui/Avatars.kt` — avatars, `ui/Profiles.kt` — list, menus, windows, `ui/ColorPicker.kt` — palette.

## WebView profile
- `default` lives in the WebView profile `Default`, `setProfile` is **not called** for it: the user's logins since the first stage are there. The others — `p-<id>`.
- Any new WebView: `WebProfiles.use(web, id)` as the first line after creation, `id` of the page's own profile (`page.store.profile`), not of the "open" one. Cookies — only `WebProfiles.cookies(id)`, not `CookieManager.getInstance()`.
- Deletion: the id into `Deleted` of `profiles.json`, the folder at once, the WebView profile at the next launch (`deleteMarked`). Do not create a profile with that id again until
  a restart.
- A WebView without `MULTI_PROFILE` — other profiles do not open, a request to update WebView.

## Password
- In `profiles.json` — `Crypto` (salt, iterations, private key under the password, public key). The data is one file `data.vault`, written whole 5 s
  after the first change and on going to the background. Only `avatar.png` remains open; name and color are in `profiles.json`.
- Not encrypted: cookies, site storages and the HTTP cache in WebView folders (the cache has addresses and page texts), downloaded files. The password window says so.
- **Interruption.** Order: new copy → check by reading → record in `profiles.json` → deletion of the old one. `profiles.json` decides what is true; leftovers are removed by
  `ProfileSealing.recover` at launch. It does not delete the only copy. A test interrupts every step (`ProfileSealingTest`) — it will check a new step by itself.
- Disk full on closing — encrypted data waits in memory (`VaultFiles.retryUnsaved`).
- Closes on: profile switch, window close, 5 minutes in the background (`AlarmManager` + own timer: in the background Android freezes the app).
  At launch the last profile without a password opens. The key and files are overwritten with zeros; Java strings — when the garbage collector removes them.
- Recents: Android 13+ — `setRecentsScreenshotEnabled(false)`, older — `FLAG_SECURE` only while the window is paused.
- The password is not saved anywhere, including in `rememberSaveable`.

## Opening speed
Measurement — `profiles/OpenTrace`: steps and milliseconds, without names, ids and addresses, only in the debug build and only in logcat (`adb logcat -d -s MBOpen`).
SM-S9210, 28.12.2026, test profile: 1.5 MB of bookmarks and history, 840 icons, `data.vault` 2.9 MB (the user's is 1.3 MB).

| From the tap | Before (1.0.130) | After (1.0.135) |
|---|---|---|
| Password checked | 1.51–1.55 s | 0.27–0.31 s |
| Then the profile is shown, the splash leaves | 0.20 s | 0.21–0.25 s |
| Switch to a profile without a password, including back to the main one | 0.21–0.33 s | 0.21–0.26 s |

- Almost all the waiting was the key from the password: 600,000 iterations of PBKDF2, 1.6 s with Android's (BouncyCastle). `Pbkdf2` computes the same in 0.3 s: format, salt and iteration count are unchanged.
  `Mac` from AndroidOpenSSL — 1.0 s. The iteration count must not be lowered for speed. Comparison with Android on the phone — `TestProfilesActivity --ez key true`. The sync key is computed by the same code.
- The rest is reading the data (0.05–0.14 s) while the splash appears (0.14 s). The previous profile is finished writing under it in 0.04–0.08 s, with changes in `data.vault` too. Moving this to the background, unpacking
  in several threads and drawing a progress bar is pointless: the engine is not unpacked here, the splash with avatar and name is visible all the time, there is no empty screen (checked frame by frame).

## On screen
The bottom left button → profile list and "Sync". A new profile — only in "Settings" → "Profiles" (`ProfilesSettings`).

## Name of the main profile
- `ProfileInfo.storedName` is what is recorded (`Name` in `profiles.json`) and goes to the cloud, `name` is what to show. Until the user changes the name, `name` is `profiles.default_name` in the program language; the recorded word does not change.
- Rename only through `MainName.rename`: saving what was shown is not an edit; typing "Основной" or "Main" is a name (`typedName`), it does not follow the language. `MainName.WORDS` is part of the protocol, do not extend for new languages.

## Color
- Not chosen — computed from the id (`data/ProfileColor`: FNV-1a over a set of 12 colors) and stored nowhere. **The set, its order and the calculation are part of the protocol, do not change:** colors on the PC and phone would diverge.
- A chosen one — `ProfileInfo.color`, `Color` in `profiles.json` (`#RRGGBB`), record `pcolor/<id>`. Always show through `ProfileColor.of`. Do not write the computed color into `color`.
- Changed in "Settings" → "Profiles" (`ColorCell` → `ColorDialog`), reset in "⋮" (`ProfileManager.recolor(id, null)`), the item exists only when a color is chosen. Saved without moving anything — the color does not become chosen.
- `Hsv` converts a color there and back without loss (test). The palette keeps the `Hsv` itself, not the color: otherwise grey and black would lose the hue.
- The letter is white, dark on a light color (`needsDarkLetter`, threshold shared with the PC).

## The new profile's folder
WebView writes down the profile folder number with a delay of up to 10 s (`INCOGNITO.md`). A program killed earlier would lose the profile data, and the next new one would get its folder. So:
- the folder of a just created one is remembered in `profiles.json` (`Fresh`, this phone only) and forgotten when WebView has written it down. A folder has one owner — `Profiles.keptIn`;
- at launch (`WebProfiles.restoreFresh` → `WebFolders.restore`) the lost ones are created again in number order and get their folders back. The number did not match — the folder is set aside as `mb-lost-<id>-…` and deleted only together with the profile;
- a new profile does not get a folder that already has something in it (`WebProfiles.newId`).
Before the first profile there is no `profile` section in `pref_store` — that is counter 0, not an error.

## Sync
Any action on a profile stops the pass: `work` — `SyncHub.pause()`, `lock` — `SyncHub.cut()`, then `profilesChanged()`. A password-protected profile is reconciled only while open.
A password set on another device — `takePassword` with the same keys. Details — `SYNC.md`.

## Downloads
A password-protected profile closed — its downloads are interrupted ("the profile was closed", can be retried). For a profile without a password they continue and are written into its list
(`AppData.changeDownloadsOf`). The notification has no file names of a password-protected profile.

## Checking on the phone
Only on your own profiles; do not touch the main one. `TestProfilesActivity` (debug): the vector from the PC on Android, avatar from `cache/` without the photo picker window.
Colors and palette without own data — `TestViewsActivity --es view colors`: "Save" changes only the list on screen. **Do not save a color in the real "Profiles": it will go to the user's cloud.**
Recents — `dumpsys window | grep mIsRealSnapshot` (`false` — no content). Memory — `am dumpheap -g`.
