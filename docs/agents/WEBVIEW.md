# WebView: what was checked on the phone (stage 0, 23.12.2026)

Samsung SM-S9210, Android 17 (API 37), WebView 159.0.8154.107, `androidx.webkit` 1.18.0. On other versions check each
capability through `WebViewFeature.isFeatureSupported`. `CONFIGURE_PARTITIONED_COOKIES` and other
`STARTUP_FEATURE_*` are checked only by `isStartupFeatureSupported`: the ordinary check answers "no".

## How the browser presents itself (`web/BrowserIdentity.kt`)
- The `User-Agent` string and Client Hints brands change, `navigator.userAgentData` too.
- `REQUESTED_WITH_HEADER_ALLOW_LIST` is **not supported** in WebView 159, and the package name goes with every request. Workaround:
  `Profile.addCustomHeader(CustomHeader("X-Requested-With", "MyBrowser", setOf("*")))` — the header goes out with our name for pages, frames,
  fetch and service worker. **It must not be sent empty:** the `id.sber.ru` protection answers with a stub "certificates are not installed" (in the code `waf`, `user_blocked`), certificates have nothing to do with it. The header is per profile: set it on each before the first load.
- **Cannot be fixed:** requests made by the service worker itself go with the standard WebView string (`wv`, phone model).
  `CustomHeader("User-Agent", …)` is accepted but does not affect them.

## Profiles
- Cookies and `localStorage` do not mix, the default profile has its own storage. `setProfile` right after creating the WebView.
- `deleteProfile` in a process where the profile has already been opened throws `IllegalStateException`, even after `destroy()` and garbage collection.
  After an app restart it is deleted. So: mark "delete" and delete at the next launch before creating a WebView,
  and do not reuse the id of a deleted profile. Done — `PROFILES.md`.

## Scripts
- `addJavaScriptOnEvent` + `getExecutionWorld(web, name)`: worlds see neither the page's variables nor each other, the DOM is shared.
  Works in frames (cross-site too), on `about:blank` and on a page with CSP `script-src 'none'`. CSP does not forbid `eval` in an isolated world.
- `DOCUMENT_START` — `readyState=loading`, before page scripts; `DOCUMENT_END` — `interactive`.
- Messages: `addWebMessageListener(…, world, …)`. The object is visible only in its world, not to the page. The frame
  address and `isMainFrame` arrive; the answer is `replyProxy.postMessage`, code in the same frame and world is `replyProxy.executeJavaScript`.
- The main world is `JavaScriptExecutionWorld.PAGE_WORLD_NAME`; its object **is visible to the page**, do not put the extension bridge there.
- 10 worlds with a 1 MB script each: registration 82 ms, an empty page opened in 74 ms.

## `shouldInterceptRequest`
- **POST is not `ping`.** YouTube takes the video stream through POST to `googlevideo.com`, and EasyPrivacy has a rule "all third-party `ping`": while every POST counted as a ping too, no video played at all.
  A ping is only `Content-Type: text/ping` or the `Ping-To` header.
- Visible: page, frames, css, js, pictures, fetch, XHR, `sendBeacon`, favicon. Called from a background thread.
- There are `Referer` (from another site — only the root), `Accept`, `Client Hints`, the page's own headers. `Origin` — only for POST and cross-site requests.
- **No `Sec-Fetch-*`**, although they go to the server. Derive the request type: `isForMainFrame`; `Accept` with `text/html` — frame, `text/css` — style,
  `image/…` — picture; script, fetch and XHR have the same `Accept` (`*/*`) — tell apart by address, consider ambiguous for rules.
- WebSocket and the POST body are not visible. Blocking is an own 403 response with an empty body (checked on css).
- Service worker separately: `profile.serviceWorkerController.setServiceWorkerClient`, each profile has its own.
- `Range` responses, saved pages and video in the small window — `SAVED_PAGES.md`.

## Bottom panel
- **The panel pushes the page** (the user's decision 24.12.2026): the WebView height changes along with the panel, a site's bar pinned to the bottom is always visible.
  The price: blocks of `50vh` height shift then (684 → 796 px of window height). Before, the panel lay on top and the inset went through insets: the sites' bottom buttons were covered that way.
- The engine draws the added height late. So when the panel leaves, the page grows at once and the panel `PAGE_FIRST_MS` later (`PageScreen.kt`): otherwise an empty strip is visible between them.
- **The page height changes once per panel move, not on every frame** (1.0.144): grows at once, before the panel leaves, and narrows when the panel has already arrived. A smooth change made heavy sites
  recalculate every frame: on dns-shop.ru and in Yandex search the page ran at 57–75 fps while the panel moved, and at 110–117 while it stood; the user saw this as scrolling jerks and confirmed that it became "drastically better" (29.12.2026).
- The height is read only in `layout {}`: nothing is rebuilt.
- Page scrolling — `onScrollChanged`. Scrolling inside a block does not get there: a script in its own world listens to `scroll` with `capture: true`.
- Keyboard: the page window does not change, `visualViewport` narrows (796 → 470), the field scrolls itself into the visible part. Hide the panel when `ime > 0`.

## Pull to refresh
- The signal is the overridden `WebView.overScrollBy` with `scrollY + deltaY < 0`: the engine calls it only when nobody took the gesture.
  `isTouchEvent` is always `false` (the signal comes after the touch): track the finger yourself (`BrowserWebView`).
  `deltaY` arrives multiplied by the screen density **a second time** — divide by `density`. The threshold is about 90 dp.
- Checked: fires at the top of a page and at the top of an inner feed; silent in the middle of a feed, on a map (`touch-action: none`,
  `preventDefault`, Yandex Maps). `overscroll-behavior: contain` does not cancel the signal — read the style of `html` and `body` and do not reload.

## Page snapshot
- `PixelCopy` of the WebView area, straight to 540 px in width: 9–13 ms (the first time up to 36), the picture is exact. A visible page is needed;
  our panel gets into the shot — crop the bottom of the card.
- `WebView.draw(Canvas)`: 3–30 ms, the panel does not get in, but some layers are distorted (squashed labels on yandex.ru). A fallback only.
- WebP 80: 10–85 KB, compression 28–53 ms, in the background.

## Search by photo
- **Google:** `loadDataWithBaseURL("https://lens.google.com/", …)` with a form `encoded_image` + `processed_image_dimensions`; the file is put in
  by a script through `DataTransfer`, the form submits itself. Results open.
- **Yandex:** open `https://yandex.ru/images/`, wait for `input[type=file]`, put the file through `DataTransfer`, send `input` and `change`.
  The second way (the main one since stage 7) is the event `new ClipboardEvent('paste', {clipboardData})` on `body`; it works too. Submitting the form directly (`upfile`) does **not** work.

## Zoom and reload
- `reload()` brings back the previous zoom and position, `loadUrl` of the same address does not, and adds no "Back" entry (details — `PAGE_MENU.md`).
- `replyProxy.executeJavaScript` and `postMessage` may arrive out of order: wait for the answer to the first.

## Other
- `http://` opens in WebView only with `usesCleartextTraffic="true"` in the manifest.
- Order on a network error: `onReceivedError` before `doUpdateVisitedHistory`; the service error page sends its own title — do not take it.
- In `onclick="open(…)"` and `onclick="close()"` the methods of `document` are called, not of `window`: in test pages write `window.open`.
- `intent://` comes by itself, without a tap (Yandex Maps): do not let it into `shouldOverrideUrlLoading`, otherwise an error page instead of the site.
- `window.open` is `onCreateWindow`; the "Sign in with Google" window from Figma opens.
- There is no `Notification` and `PublicKeyCredential` on pages (the second is enabled by `setWebAuthenticationSupport`, not tried).
- `blob:` from an isolated world is read by an ordinary `fetch`, but with a strict CSP (`connect-src`) it cannot either. The workaround is `web/PageFiles.kt`.
- `onShowCustomView` comes before `document.fullscreenElement`: ask for the video size with retries.
- Without `getDefaultVideoPoster` there is a grey stretched engine picture in the video's place.
- Picking a picture through `GET_CONTENT` is replaced by Android with the gallery, where there is no "Files" — `OPEN_DOCUMENT`.
- Geolocation is off on the phone — `getCurrentPosition` never answers, refuse yourself.
- Autofill works only in the Activity the WebView was created in: `MutableContextWrapper` does not help, load the page anew.
- The old Activity stops **later** than the new one starts: a shared `onPause()` from it already puts out the new page (black screen) — `Browser.isIn`.
- What the autofill service sees: `adb shell dumpsys autofill`, then `logcat -s AssistStructure` — there are `Web domain` and the fields.
