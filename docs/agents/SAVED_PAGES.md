# Saved pages and video in the small window

## Saving (`web/PageSaver.kt`, `assets/page-save.js`)
- Files are collected by a script inside the page itself (own world `mybrowser-save`): a site with a robot check (Cloudflare at slowroads.io) answers the program directly
  with 403. The script cannot read third-party files without CORS — the program downloads them (`need`).
- Two kinds, chosen automatically (`kind`): **game** — a large `canvas` (a quarter of the screen or more) or three or more game files (models, sounds, wasm) among
  those loaded and in Cache Storage; everything else is a **snapshot** of the page.
  - Game: the original html, everything loaded, the whole Cache Storage and everything named in its scripts and styles (`NAMED`), from all frames. Names that
    a script assembles from pieces cannot be found this way.
  - Snapshot: a copy of what is on the page now, without scripts (`script-src 'none'`), with pictures, styles and shadow trees. Passwords are not written.
- A game without a large `canvas` and sounds (on html alone) will be saved as a snapshot and will not play.
- Slow Roads: 79 MB, about 13 s, all 413 named files in place.

## Opening (`web/SavedCopy.kt`, `Page.openCopy`)
- The page lives at its real address, `shouldInterceptRequest` serves files from the phone: `localStorage`, `#…` in the address and links work.
- A site's service worker belongs to no tab: all open copies answer its requests (`SavedCopy.shown`).
- A snapshot is opened through `loadDataWithBaseURL`: at the address, the site's worker would slip in the live page.
- `Range`: a 206 response with `Content-Range`, but the stream is from the start of the file: the engine skips to the needed place itself (`skip`, `available`).
- The site did not answer and there is a copy — it opens (`Browser.onUnreachable`). From a copy to the live one — "Open live page" or type the address.
- Checking offline without touching the phone: CDP `Network.emulateNetworkConditions offline` + `setBypassServiceWorker`; this does not suppress `shouldInterceptRequest` responses.

## Copies of opened pages (reading without internet)
- Every opened page is saved by itself 2.5 s after loading: `Page.keepSoon` → `PageSaver.keep` → `AppData.recent` (`recent-pages.json`, files in `recent/`). Always a snapshot, silently.
  No more than once in 5 minutes for one address; games and pages with a password field are not saved. The switch is `Settings.keepPages`, this phone only.
- Limits: 300 MB and 30 days in total (`SavedPages.within`); per page 20 MB, a file 4 MB, 300 files, 20 s — one hung file used to hold a copy for more than a minute.
- Metered network (`cheap`): pictures only of the own site and only from cache, third-party ones are looked up in the engine cache when shown. Styles are always downloaded. The program does not request local network addresses itself.
- Texts are gzip-compressed (`Entry.packed`): one ad blocker adds 700 KB of styles to a page.
- **The site did not answer** (`onReceivedError`): saved by hand → copy → engine cache (`openFromCache`: the page with `LOAD_CACHE_ONLY`, its files with `LOAD_CACHE_ELSE_NETWORK`) → error. A strip `OfflineStrip` on top.
- `SavedPage.from` is the address the site redirected from: without network that one is asked for.
- Substitute the copy **after** the engine's error page (`errorCame`): before, it was lost, and the tab stayed empty with the address `data:…`.
- After a copy the "Back" list has two entries: the attempt and `data:…`. `BackSteps` steps over them.
- A tab with a copy does not remember the copy (`tab.saved` is empty): next time it asks the site again. A copy has no "Back" list of its own — `Page.saveState` returns the previous one or nothing.
- Copies are deleted together with history (also one record at a time), cache and site data.
- Check: `adb reverse` to own server on the PC, `adb reverse --remove` — "the site is gone", also with an app restart. Real sites — CDP offline and "Reload".

## Video in the small window (`web/PageVideo.kt`, `ui/VideoWindow.kt`)
- A video **with sound** and at least 20,000 px² is playing → `setAutoEnterEnabled` (Android 12+) or `onUserLeaveHint` (8–11). Without sound it is usually ads and previews, we do not take them.
- The video is raised above the page as a `popover` (top layer: nothing clips it, no touch needed); a frame asks the page above it for this.
  An element that is already fullscreen must not be made a `popover` — it disappears.
- **The page does not change size**, only its image shrinks (`asVideoWindow`): YouTube every 0.3 s stops a player smaller than ~200 px.
- The window's cross is pause. The pause button is a `RemoteAction`; it cannot be sent from `adb`, the receiver is closed to others.
