# The "☰" menu, screenshot, translation, find in page, desktop site, photo, voice, clearing

The menu is assembled by `openMainMenu` (`ui/BottomPanel.kt`). An error page has no "Translate page" or "Find in page".

## Translation (`web/PageTranslation.kt`, `Translator.kt`, `PageLanguage.kt`, `assets/page-translate.js`)
- The script is a copy of the PC one (`src/Core/Translation/page-translate.js`), edit there, copy here. Before "Translate page" is pressed the page has only
  a short link (`LINK`) in the `mybrowser-translate` world, the script itself is installed on press through `executeJavaScript`; waiting for its answer
  is mandatory: a message may overtake the script.
- `hello` from the main frame = a new document → the translation is reset. Navigation inside a single-page site continues the translation.
- The language is detected by the phone itself (`TextClassifier.detectLanguage`, Android 10+), if it does not know — `auto` at Google. Translated into the program language (`L.web`); a page
  almost entirely in it (80 %) does not go to Google. On the PC the threshold is 40 %: there the button is only offered, here the person has already asked.
- Only the main frame is translated. A Google refusal (4xx) is not retried, connection — up to three times; "Retry" is on the bar.

## Find in page
`Page.find/findNext/closeFind` + `ui/PageBars.kt` `FindBar`. Closes on a new page and a tab switch.

## Desktop site (`web/DesktopView.kt`, `BrowserIdentity`)
- The tab remembers it (`Desktop` in `tabs.json`, does not go to sync); a window opened by the page inherits it.
- The `User-Agent` string alone is not enough: the site's `meta viewport` is replaced with `width=1024` by a script in its own world.
- Switch through `loadUrl`, not `reload`: a reload brings back the previous scale, and only part of the width is visible. `zoomBy` does not help.
- Turning it on takes `originalUrl` if the site moved to another address (`m.site`).

## Save page
`SAVED_PAGES.md`. An open saved page has "Open live page" instead of this item.

## Scrolling screenshot (`web/PageShot.kt`, `web/PngWriter.kt`, `ui/PageShotView.kt`)
The user's request (26.12.2026): as on the PC (`../MyBrowserWindows/docs/ARCHITECTURE.md`, item 58) — **the page is not scrolled**, only what is already loaded is captured. 0.2–1 s.
- WebView for a moment becomes as tall as the page (`BrowserWebView.stretch`) and is drawn in software in 1024 px strips; meanwhile a picture of the screen lies on top (`Page.cover`), `Page.shooting` turns off the panel rules.
- In a tall window `100vh` blocks stretch — the script remembers the heights of all elements and gives the grown ones their old ones back (`pin`). If a block inside the page scrolls, only it grows.
- An infinite feed loads one portion when stretched, it does not get into the shot. Unloaded pictures stay empty.
- Did not suit: DevTools through our own socket (`Page.captureScreenshot` shifts the page and gives empty strips), `capturePicture` and `draw` without stretching (draw only the visible).
- On a reduced canvas light seams are visible between the engine tiles: draw at full size, shrink afterwards.
- Limits: 50,000 CSS px of length, 65,000 px of height, 40 million pixels; a picture taller than 16384 px is not shown on screen, so a shot is a list of strips, and the PNG is written row by row.
- Video and WebGL are not drawn in software. Check — `TestShotActivity` (own pages, `--es url` — a site, `--ez screen true` — the real page screen), the window — `TestViewsActivity --es view shot`.

## Search by photo (`web/PhotoSearch.kt`, `Page.searchPhoto`, `ui/SearchInput.kt`)
- Google: the form submits itself, results in 2 s. Yandex: the picture is "pasted" into `yandex.ru/images`, the answer in 6–8 s;
  do not retry before 20 s — it would be sent twice. The sign of a result is `isYandexResult`.
- While `photo != null` the page is intermediate: not written to history and the tab, the loading bar is on, after the result `clearHistory`,
  so that "Back" does not send the picture again. The Yandex captcha is waited for up to 5 minutes (not checked).
- An own photo from the camera is deleted right after reading.

## Voice
`openVoiceSearch` → the system window (`ACTION_RECOGNIZE_SPEECH`), we do not need the microphone permission. No service — `SystemAsk.open(onNoApp)`.

## Clearing (`web/SiteData.kt`, `ui/ClearDataDialog.kt`)
- `SiteData.clear(web, …)` cleans the profile `web` belongs to. From the settings — the open profile, its name is in the window title. After clearing site data, pages are loaded anew (`Browser.openAnew`).
- **Do not run a real clearing on the user's phone:** their logins are there, there is no copy of the cookies. Check on a separate profile —
  `am start -n com.diemonic.myBrowser/com.lokal.browser.TestSiteDataActivity`, then restart and `--ez delete true`.

## Checking without the photo picker window
The Android window shows personal pictures. Put an own picture in `cache/` and `am start -n com.diemonic.myBrowser/com.lokal.browser.TestPhotoActivity --es file test.jpg`; `--ez noVoice true` — no speech service.
