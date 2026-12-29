# Downloads (`downloads/`)

- **A file's path:** the site offered (`Browser.onDownload`) → own question (`Downloads.offers`, several at once — one question) → `Downloads.start` →
  up to three threads → the shared "Downloads" folder (`SavedFile`, MediaStore; until finished the file is marked `IS_PENDING` and invisible to others). Android 8–9 — an ordinary
  file and write permission (not checked). "Download" in the long-press menu asks no question.
- **The list** is `AppData.downloads` (the profile's `downloads.json`, up to 500), written on a state change. Progress is `Downloads.progress`, in memory only.
- **Sources:** `Web` — we download it ourselves (`HttpDownload`): cookies from the WebView, each site its own, redirects by hand; on a break — resume
  by `Range` + `If-Range`, otherwise from the start; up to 5 attempts in a row. `Bytes` — `data:`. `Page` — `blob:`, the page reads 1 MB parts (`web/PageFiles.kt`).
- **`blob:`** lives only in the page: close the tab and the download breaks off, it cannot be retried. Scripts and workarounds are in `PageFiles`:
  delayed `revokeObjectURL`, the name from `<a download>` (WebView does not report it), strict CSP — the file is passed through an `input` field.
- **The service** (`DownloadService`, `dataSync`): keeps the app alive, one notification for all. Android 15+ gives 6 hours a day → `stopBySystem`.
  The app was killed — at launch such downloads are "interrupted", the partial file is deleted (`afterStart`).
  What is not in the list (incognito) — `SavedFile.cleanOnce`: once per launch and before the first new file it deletes its own records with `IS_PENDING`. Over adb they are visible only with a query with `?includePending=1`.
- Refusing a file: the page offers nothing more until it is touched (`Page.offersRefused`).
- `.apk` from the list is not opened: it needs the "Install unknown apps" right, we do not add it without the user's request.

## Cannot do
- A file in response to a form submission (POST) and behind the server's "username and password" window: WebView gives only the address, we make the request again without them.
- A site with its own certificate ("Open anyway"): the download does not trust it.

## Profiles
Cookies come from the WebView profile of that download; what happens when a profile closes — `PROFILES.md`, "Downloads".
