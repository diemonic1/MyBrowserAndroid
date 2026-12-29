# Extensions

WebView has no extensions: everything below is done by the app.

## Structure (`ext/`)
| File | What |
|---|---|
| `CrxFile`, `ExtPackage`, `ExtManifest`, `MatchPattern`, `PermissionText` | package, id, paths, manifest, `matches`, permissions in words; texts are in the program language if the extension has it |
| `WebStore`, `ExtensionLibrary` | downloading from the store; the phone's packages and the common list `ext/<id>` |
| `ExtStorage`, `LevelDb` | the profile's `chrome.storage`; reading data from the PC (`x-…`) |
| `Extensions` | everything together: profile, installation, on/off, update, tabs, alarms |
| `ExtTabs` | tab numbers and which of them an extension sees (incognito — `INCOGNITO.md`) |
| `RunningExtension` | an enabled extension: scripts, background, data in memory |
| `PageExtensions` | extensions on a site's page: worlds, scripts, frames |
| `ExtRouter`, `ExtApi`, `ExtFetch`, `ExtFiles` | messages and ports; answers to `chrome.*`; requests; files by address |
| `NetRequest`, `RuleIndex`, `ExtRules` | `declarativeNetRequest` rules: request, index and comparison, the extension's lists |
| `SlimPackage` | what of a store package to keep |
| `ExtWeb` | the extension's own pages: background, popup window, settings |
| `assets/ext/chrome.js` | `chrome.*` itself, one file for all three places |

Screens — `ui/ExtensionsScreen.kt`, `ui/ExtensionWindow.kt`.

- A package is a zip in `files/data/extensions/`, not unpacked to disk. Files are served at `https://<id>.mb-ext.invalid/…` (`shouldInterceptRequest`).
- Site scripts — `addJavaScriptOnEvent` in the extension's own separate world (`getExecutionWorld`). `document_start` and `document_end` are injected by the engine, `document_idle` by the app.
  An old WebView without worlds — extensions do not work at all.
- The background (service worker or page) is a hidden WebView, started as needed. Alarms — only while the browser is on screen.
- Enabled or not, and the data, are in the profile's files: `extensions.json`, `ext/<id>/…`. For a password-protected profile they are in `data.vault`.
- The `ext/<id>` record also has the name `n` and icon `i` (png up to 8 KB): `Extensions.refresh` adds them for those installed here if missing; does not change others' (`SharedExtension.describe`).
- Nothing is installed or enabled from the cloud by itself (`docs/SPEC.md`, 10): only the "From other devices" list with a button. `x-…` data is taken once, before the first run; a password-protected profile does not receive it.
- A `<style>` that an extension added to a page with a CSP ban is applied by `chrome.js` through `adoptedStyleSheets`. A script inserted into the page itself does not bypass CSP.

## Request blocking
`Extensions.intercept` ← `Page.shouldInterceptRequest` and the profile's service worker. An engine thread, not the main one. Any error — the request passes, one report per launch.

- **Index** — a file per list, `cache/ext-rules/<package>/`, memory-mapped. Missing or broken — built from the package; those of removed and old versions are erased.
  A rule lies under one rare word of the pattern, otherwise under four letters, otherwise under the domain, so only a few are compared for an address. Changed the format — change `MAGIC`.
- **The extension's own rules**: dynamic ones and enabled lists — the profile's `ext/<id>/rules.json`, session ones — in memory only. A new extension version — lists again as in the manifest.
- **Order**: higher priority; on equal allow → allowAllRequests → block → redirect. Across several extensions: block, then redirect.
- **Responses**: block — 403 (for a frame, an empty page), for the page itself — "Page blocked"; redirect — a file from the package or `data:`.
- **WebView does not tell the request type.** `NetType.guess` judges by `Accept`, file extension, method, `Range`, `Origin`. POST is `xhr`, not `ping`: otherwise YouTube does not work (`WEBVIEW.md`). Not sure — several types, a rule fits if any one fits.
- **Who asks** — `Origin` or `Referer`, without them the tab's page. A site with `no-referrer` in a frame will be counted as the tab's page.
- The site boundary (`SiteDomain`) is a short list instead of the Public Suffix List: in rare zones "own" and "third-party" may be confused.

| Measurement (SM-S9210, `TestRulesActivity`) | uBlock Origin Lite | AdBlock |
|---|---|---|
| rules in the default lists | 18,893 | 67,131 |
| one request: median / 99 % | 0.09 / 0.29 ms | 0.065 / 0.15 ms |
| first request after launch | 1.2 ms | 0.3 ms |
| preparing the index, once | 1.1 s | 2.6 s |
| index on disk | 5.2 MB | 10.1 MB |
| package on disk | 9.0 MB | 24 MB (whole — 80) |

In the program heap the index takes almost no space. The whole program with open tabs and the extension background — 311 MB with uBlock Origin Lite, 343–354 MB with AdBlock (`dumpsys meminfo`, PSS); without extensions — 233 MB with one simple page (the tabs differ, so the comparison is rough).

**WebView does not allow, such rules are skipped:** `modifyHeaders`, `upgradeScheme`, redirect to another address (`transform`, `regexSubstitution`, `url` except `data:`), `responseHeaders` conditions;
WebSocket and the POST body are not visible. So uBlock Origin Lite does not strip tracking parameters from addresses and does not show its window on dangerous pages (`strict-block`).

**Element hiding** — the extensions themselves through `scripting`: uBlock Origin Lite — `registerContentScripts` (thousands of sites in `excludeMatches`, so `*://*.site/*` are compared by host, not
by expression), AdBlock — the background and `insertCSS`, `webNavigation` exists for it.

**AdBlock**: `SlimPackage` after checking the signature throws out source maps and lists of other languages. The engine writes "No subscription content file" about them to the console — just a warning.

## What there is of `chrome.*`
- Present: `storage` (local, sync, session, onChanged), `runtime` (messages, ports, getURL, onInstalled, onStartup, openOptionsPage), `tabs`, `action`, `alarms`, `scripting`
  (executeScript, insertCSS, registerContentScripts), `declarativeNetRequest`, `webNavigation` (onCommitted, onHistoryStateUpdated, onCompleted, getFrame, getAllFrames), `i18n`, `permissions.contains`, `fetch` to own `host_permissions`.
- For looks only, do nothing: `contextMenus`, `notifications`, `commands`, `webRequest`, `idle`, `getMatchedRules` (so the AdBlock counter is 0). There is one window, `windows` answers for it.
- Absent: `cookies`, `debugger`, `offscreen`, `sidePanel`, `identity`, `userScripts`.
- `storage.sync` lives on the phone only.

## Security — do not weaken
- CRX: all signatures are checked, the store signature is required, the id is derived from the key and must match. Own package from the cloud — id from the key and hash of the zip.
- The bridge exists only in the extension's world and on its pages. A script on a site has access only to `FOR_CONTENT` in `ExtApi`: messages and storage.
- Each extension has its own world, port, `ExtRouter` and `ExtStorage`. `MatchPattern` does not let `*` onto `*.invalid`, `PageExtensions` does not accept frames from these addresses:
  otherwise one extension would get onto another's pages.
- A site gets only `web_accessible_resources`. Paths go through `PackagePath`: `..` beyond the root — refusal. Sizes and file count are limited (`ExtPackage`).
- `ExtFetch`: every address, including after a redirect, is checked against `host_permissions`; the local network only if the host is named in the manifest explicitly.
- `executeScript` and `insertCSS`: a third-party frame only with the right to its site.
- Closing a profile: `Extensions.close()` stops and forgets everything.

## Limitations
- Answers of extension parts to each other are passed as text (`JsonText.quote`): raw JSON broke `sendMessage` (that is why Steam rates did not work).
- `localStorage` and IndexedDB of extension pages lie in WebView and are not encrypted for a password-protected profile.
- A file cannot be downloaded from the extension window (settings export). An extension page inside a site (iframe) has no `chrome`.
- `sender.url` does not change after `history.pushState`. After removal an empty folder `ext/<id>` remains.
- `ExtFetch` learns the server address separately from the connection: DNS substitution between them is theoretically possible.
- `LevelDb` is checked only on files assembled from the format description, not on a database from the PC.

- An old-style extension (manifest 2) is not put to sleep when the browser goes to the background: its timers run until Android freezes the program.

## Checking
`ExtRulesTest.realPackages` runs real packages if they lie in `.cache/ext/crx/<id>.crx`. Pages are visible through DevTools: `adb forward tcp:9333 localabstract:webview_devtools_remote_<pid>`.
`tools/ext_check/`: `server.py` — pages (port 8770, `adb reverse`), `server.py build` — test extensions A (everything at once) and B (a neighbour that tries to get into others' things).
`c` is the "spy" for incognito: in its background `seen` is everything heard, `await look()` is 80 calls that could show a page. Pages for it — `tools/incognito_check/server.py`, `/ext`.
Do not check blockers on real ad addresses: on the user's phone something else cuts them too, and a blocker substitutes stubs that "loaded". Use own addresses (`/ad_728x90.js`, `/prebid.js`) and the server log.
Page `/a` prints what it could reach; reports are in `.cache/ext/pages.log`. `peer ext-own` (`SyncPeer.kt`) puts them into the fake cloud.
