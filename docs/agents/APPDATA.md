# Where the data is

The app's `files/data/` folder. Everything is excluded from Android backup and transfer to a new phone
(`res/xml/data_extraction_rules.xml`, `allowBackup=false`): sync carries the data.

| File | What | Code |
|---|---|---|
| `settings.json` | settings shared by the profiles; names and values as in the PC `UiSettings`; `Weather…` — synced between phones (`WEATHER.md`); `Language` — program language, this phone only | `data/Settings.kt` |
| `profiles.json` | profile list; `default` always exists, first, without a password. `Last` — open at launch, `Deleted` — delete the WebView profiles, `Folders` — where incognito sessions lie (`INCOGNITO.md`) | `data/Profiles.kt` |
| `profiles/<id>/tabs.json` | open tabs; `Desktop` — desktop site, `Saved` — a saved page is open, `Opener` — the tab from whose link it was opened; this phone only | `data/Tabs.kt` |
| `profiles/<id>/bookmarks.json` | bookmarks: `bm/` records and `bmo/` order separately, as in `SYNC.md` | `data/Bookmarks.kt`, `BOOKMARKS.md` |
| `profiles/<id>/history.json` | history, up to 5000, newest first | `data/History.kt` |
| `profiles/<id>/tab-state/<tab>` | a tab's "Back" history (`web/PageState.kt`); deleted together with the tab |
| `profiles/<id>/tab-shots/<tab>` | page snapshot for the card, WebP; deleted together with the tab | `web/Snapshots.kt` |
| `profiles/<id>/home.json` | home screen buttons, synced between phones | `data/Home.kt` |
| `profiles/<id>/site-access.json` | answers to sites: camera, microphone, location | `data/SiteAnswers.kt` |
| `profiles/<id>/downloads.json` | download list, up to 500 (the files themselves are in the shared "Downloads" folder) | `data/Download.kt` |
| `profiles/<id>/saved-pages.json` | saved pages and the keys of their files, this phone only | `data/SavedPages.kt`, `SAVED_PAGES.md` |
| `saved/<profile id>/<page>/` | files of saved pages, encrypted; do not fit in the profile storage | `data/SealedFolder.kt` |
| `profiles/<id>/recent-pages.json`, `recent/<profile id>/<page>/` | copies of opened pages for reading offline, encrypted the same way; up to 300 MB and 30 days | `SAVED_PAGES.md` |
| `profiles/<id>/bookmark-icons/` | bookmark icons from the PC | `web/BookmarkIcons.kt` |
| `profiles/<id>/tab-icons/`, `icon-misses.json` | site icons; which had none | `web/SiteIcons.kt` |
| `profiles/<id>/extensions.json`, `ext/<id>/` | what is enabled; extension data | `EXTENSIONS.md` |
| `extensions/` | extension packages and the common list, for the whole phone | `EXTENSIONS.md` |
| `profiles/<id>/avatar.png` | avatar, 128×128, always unencrypted | `ui/Avatars.kt` |
| `profiles/<id>/data.vault` | password-protected profile: everything above except the avatar, as one encrypted file | `PROFILES.md` |
| `profiles/<id>/sync-p.json`, `sync-h.json` | sync state: profile, history | `SYNC.md` |
| `sync/` | connection (`settings.json`, secrets encrypted), state of the common section; not for a profile | `SYNC.md` |
| `weather.json` | last weather and its city, this phone only | `web/WeatherNow.kt`, `WEATHER.md` |
| `background-<time>.webp` | own home screen background (the name is in `settings.json`) | `ui/Backgrounds.kt` |

Outside `data/`: `files/error-reports/` — unsent error reports (`ERRORS.md`).

## Rules
- Read and write only through `JsonStore` over `ProfileFiles`. A password-protected profile is another implementation
  of `ProfileFiles` (`VaultFiles`), the code above it does not change.
- Writing is atomic: `<name>.tmp` → rename. A file is broken or newer than us → a copy `<name>.broken-<time>`, start from empty.
- A file that is synced is broken → `onBroken` erases the sync state too, otherwise an empty list would mean "everything deleted".
- A user's edit calls `AppData.onEdit`, what came from the cloud does not (`AppData.sync…`).
- The format changed — raise the `version` of `JsonStore` and add to `migrate`.
- A profile id and file paths can come from the cloud: the checks are `ProfileInfo.isValidId`, `FolderFiles.isSafePath`.
- Record values are stored with the same fields as in `SYNC.md` (`t`, `u`, `p`…), so that sync does not have to translate them.
  Unknown fields are kept by the sync state (`SYNC.md`).
- `AppData` is the state for the screens, change only from the main thread. Tabs, buttons, bookmarks and history are written with a delay (`DelayedSave`, 1, 1, 0.5 and 10 s)
  by one thread, and at once when the app goes to the background (`AppData.flush`).
