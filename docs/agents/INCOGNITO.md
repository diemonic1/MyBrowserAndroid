# Incognito

The basis is stage 13 of the plan shared with the PC (done and deleted; in the PC repository history: `git show e9e026a:docs/incognito/PLAN.md`), version 1.0.136. Screens — stage 14, 1.0.137. Extensions — stage 15, 1.0.138.

## Structure
- `data/PageStore` is where a page puts everything it leaves. Two owners: `OpenProfile` (files of the open profile through `AppData`) and `IncognitoSession` (memory only).
  Anything new a page wants to remember — only through `page.store`, not straight into `AppData`.
- `data/IncognitoSession` — tabs, the "Back" list, snapshots, icons, answers to sites, consents to certificates. After `end()` it accepts nothing.
- `profiles/Incognito` — start and end of the session; `session == null` means there is none. There is one session per program and it does not depend on the profile.
- The session has its own WebView profile `p-incognito-<32 hex>`. The id is written to `Deleted` (`profiles.json`) **before creating** the profile, the folder (`Folders`) right after. This does not go to sync.
- The end is when there are neither tabs nor closed ones that can still be brought back. Pages are destroyed, `SiteData.clear` erases the WebView profile, the profile itself is deleted at the next launch.
  Before erasing, the profile name is compared with the WebView's (`mayErase`): another profile cannot be cleared this way.
- Switching and closing a profile do not touch the session: `Browser.closeAll` unloads only the profile's pages. The Activity is closed (`isFinishing`) — the session ends.
- A WebView without `MULTI_PROFILE`, or the mark could not be written — the session does not start, the user gets a message.

## What the probes showed (WebView 159, Android 17)
- `deleteBrowsingData` at once removes cookies, localStorage, IndexedDB, Cache API, OPFS, service worker and cache. Empty databases and service files remain (~0.4 MB).
- A new session can be started at once, with another id.
- **WebView writes down which profile is in which `Profile <n>` folder only ~10 s after creation** (`app_webview/pref_store`). If the program is killed earlier, `deleteProfile` does not know about the profile
  and deletes nothing, and the next new profile gets the same folder **with all the other one's data**. Hence `WebFolders`: the session folder is remembered, at launch it is deleted even without WebView (only if
  it is not in `pref_store`), and a session starts only in a new folder. The mark is removed 20 s after deletion if the folder is gone.
  Ordinary profiles — `PROFILES.md`, "The new profile's folder".
- Deletion at launch adds tens of milliseconds to it (cold start 582–643 ms against 532–620).

## Who writes what in incognito
| Place | In incognito |
|---|---|
| History, "recent" copies for reading offline | not written; saved and "recent" copies are not shown instead of a page |
| Tabs, their state, snapshots, icons | session memory. The program makes no icon requests of its own, takes what the engine gave |
| Answers to sites (camera, location…), certificates | session memory |
| Cookies, storages, cache, service worker | the session's WebView profile |
| Downloads | the file stays; the record is `Downloads.incognito`, in memory; no name in the notification; the session's cookies. A started download finishes after the session ends (`SessionCookies`: does not write into a cleared profile) |
| "Save page" | stays in the profile, so a question first (`Ui.savingPage`) |
| Bookmark | ordinary, stays: the user makes it |
| A photo for a site | `cache/camera/incognito`, deleted with the end of the session and at launch |
| Copied things | own menu items, address bar and screenshot — with `EXTRA_IS_SENSITIVE` (`ui/CopyBuffer.kt`). The system "Copy" over selected text is intercepted (`SecretWebView.startActionMode`, 1.0.142): a script takes the text, first asking the site with a `copy` event; copied without formatting. **Not marked:** "Cut", text in a third-party site's frame (the script cannot reach it, the engine copies), the sites' own `navigator.clipboard`. Check — `TestIncognitoActivity --es do clip`, only in the probe app. The Samsung keyboard offers to paste even a marked one at once |
| Extension window over incognito | keyboard as on pages (`web/SecretWebView.kt`), a photo for a site goes to the incognito folder |
| Screenshot copy for the clipboard | `cache/shots/incognito`, deleted at launch; a saved screenshot stays |
| Error reports | not created while the session is on (`ErrorReports.incognito`), including about a crash |
| Sync | takes only `AppData.tabs` and profile data: the session is not there |
| Android log | the program writes no addresses |
| Keyboard | we ask it not to memorize (`IME_FLAG_NO_PERSONALIZED_LEARNING`) on pages and in all our fields |
| Recent apps list | content hidden (`Ui.isPrivate`): an incognito page, the dark home screen, the tab list while there is a session, and downloads with session records |

## What remains on disk
- While the session is on — everything sites put into its WebView profile (`Profile <n>` folders in `app_webview` and `cache/WebView`).
- After the last tab is closed the test page's marks are not in the files. Empty databases and `Network Persistent State` remain: WebView keeps there the names of servers with HTTP/3,
  and whether `deleteBrowsingData` clears them cannot be checked on an own page without https. All this until the next launch.
- The program was killed or swiped from recents — Android ends the process at once, the session data lies until the next launch (or until background sync, it starts the program too).
- A partial file of a killed program — see `DOWNLOADS.md`: Android removes it itself, only the name is known.
- A trace cannot be avoided for files, bookmarks, saved pages and screenshots made by the user.

## Screens (stage 14, 1.0.137)
- **The mode is `Ui.incognito`**: a page in the stack — as it is, otherwise `Ui.homeIncognito` (home screen). Left the page — the home screen stays in its mode (the `Ui.nav` setter).
  It becomes ordinary after closing a tab in the list if no incognito is left, after a profile switch, by the mask button and by the profile button (on the dark home screen it does not open the list).
- Everything the user opens takes the mode from there: `openInput`, `openInNewTab`, `openButton`, `openSavedPage` (the live address instead of a copy). A new way to open something goes through them too.
  Voice and photo remember the mode **at the moment of the request**. A link from another app is always ordinary (`openFromPage(url, incognito = false)`); a tab from an extension — see "Extensions".
- The look is `ui/IncognitoLook.kt`: the `Mask` icon, colors (chosen by the user: different on home, page and tabs), `MaskBadge`, `MaskButton`, `IncognitoIntro`, `CloseIncognitoButton`. Panel colors — `PanelColors`.
- `SecretInput` sets `IME_FLAG_NO_PERSONALIZED_LEARNING` on all our fields while `Ui.incognito`, including in question windows. Check: `dumpsys input_method | grep imeOptions`, bit `0x1000000`.
- Long-press menu: "Open in Incognito" — only on an ordinary page and only for links to sites. `Referer` is not passed.
- `Browser.tabs` is ordinary tabs and the session in one list; there are no own icon requests for session tabs.
- **"Back" and layers over the page.** After a cold start the page gets into composition later than the menu, and the handler registered last wins: "Back" with the menu open closed the tab
  under it, in incognito together with the session. So the page's handlers ask `Ui.covered`; add a new layer over the screens there.
- "Back" from the first page also returns to an ordinary tab it was opened from: `Browser.openerOf`. While undo is visible the session is alive, `forgetClosed()` ends it.

## Extensions (stage 15, 1.0.138)
- The permission is `ProfileExtension.incognito`, no by default: the profile's `extensions.json`, field `Incognito`. It does not get into sync records (`IncognitoTest`): it belongs to this phone and this profile.
  The author forbade it (`"incognito": "not_allowed"`) — it cannot be enabled (`ExtManifest.mayIncognito`); `split` works as `spanning`: one instance for ordinary tabs and incognito.
- **What an extension sees is decided only by `Extensions.tabs(ext)` and `ExtTabs.seen`.** A new `chrome.*` call that has a tab or an address goes only through them. For a not allowed one the active tab remains the ordinary one:
  "no active one" would give incognito away. Incognito tab numbers start at 1,000,000,001: ordinary ones have no gaps.
- Events — `Extensions.hearing(incognito)`, scripts and styles — `PageExtensions.attach`, requests and files to a site — `intercept(…, incognito)`, service worker — `Workers(incognito = true)` on the session profile (`watchWorkers`, once).
- Disabled while incognito is open — disconnected at once. Enabled — from the next page load; the extension itself is not restarted.
- The profile was switched with a live session: `close()` disconnects the previous profile's extensions from its pages (`detachAll`), after a page reload the new profile's allowed ones work.
- A tab that an extension opens: for an allowed one — as the user is looking now or as it asks itself (`windows.create({ incognito })`), for the others — ordinary.
- The extension's own requests go with the cookies of the open profile, not the session. A delayed `document_idle` run goes through `Extensions.main`: WebView's own `post` does not fire for a tab that is not on screen.
- **What an allowed extension recorded stays after the session**, and the switch says so. AdBlock 6.58.1 writes the names of all sites to `ewe:cdp-page-view`; uBlock Origin Lite left no addresses.

## Checking
- `IncognitoTest` — session memory, mark, folders, "another's cannot be erased", download cookies.
- A separate app without the user's data: `gradlew assembleDebug -Pprobe` (the build number does not grow), `PKG=com.diemonic.myBrowser.probe . tools/phone.sh`, `install`, at the end `unprobe`.
- `python tools/incognito_check/server.py`, `adb reverse tcp:8771 tcp:8771`, pages `http://<mark>.localhost:8771/page`; commands — `TestIncognitoActivity`. `/dark` — a slow dark page with links, `/video` — a video (clip `.cache/site/v.mp4`) and a file. A download needs the address `127.0.0.1`: only WebView knows `*.localhost`. Then `run-as $PKG grep -rlaF <mark> .`
- It is more reliable to take everything to the computer (`adb exec-out run-as $PKG tar cf - .`) and search there: in UTF-8, UTF-16, base64 and inside gzip; next to it an ordinary tab with its own mark, which must be found.
- Checked this way at stage 16 (1.0.138, together with `tools/sync_check.sh`): the decrypted cloud files have no incognito marks either with the session open or after; the program data has none right after "Close all Incognito tabs".
  The program was killed with an open session — the data lies until the next launch, after it there is none.
- The first download notification raises a system question, and `phone.sh` does not tap in another app's window: `adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS` before the check. Downloaded files go to the shared `Download` folder: delete your own.
