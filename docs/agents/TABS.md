# Tabs and page

- **A tab** is a record in `AppData.tabs`, **a page** (`web/Page.kt`) is its WebView. No more than the last 6 pages are in memory
  (`Browser.MAX_LIVE`; two in the power saving mode, `ECO.md`), the rest are unloaded; on low memory one remains. Opened a tab — the page loads again,
  with the "Back" history (`WebView.saveState` → `tab-state/<id>`; a WebView of another version may not accept it — just the address opens).
- Everything a screen does goes through `ui/Browsing.kt` (`openInput`, `showTab`, `closeTab`): both the action and the transition between screens are there.
- A WebView is created with `MutableContextWrapper`: it outlives the Activity. It is destroyed through `post`, not inside its own call.
- The current tab was closed — there is no current one, the home screen is shown. A window closed itself (`window.close`) — return to the tab that opened it.
- "Back": through the page history → to the tab from whose link this one was opened (`TabState.opener`; this one closes for good, `Browser.returnToOpener`) → to the home screen (the tab stays). The opener was closed — straight to home.
- `window.open` without a user tap is forbidden (pop-up ads).

## Address and errors
- `Page.address`: the error's address → the typed address until the site answers → the page's address. An address the page navigates to by itself
  is visible only after the answer: otherwise a site could show someone else's address over its own content.
- The error page is ours, over the WebView. After a certificate refusal the WebView stays on the previous page, after a network error on the error address;
  so "Back" and "Reload" compare `web.url` with the error address.
- `onReceivedSslError` comes for pictures too. Whether it is the page — by `pending` (the address of the page still awaited): it is set by
  `loadUrl`, `shouldOverrideUrlLoading` (redirects) and `shouldInterceptRequest`.
- "Open anyway" applies to this certificate of this site until the app restarts.
- While a page has no title, WebView gives the address without `http://` instead — `isRealTitle`.

## Panel
- The page panel colors are taken from Yandex Browser: `PagePanel` #3A3A3D, `PageField` #EAEAEC. The loading bar is above the panel, with the panel hidden — at the bottom edge.
- `PanelRules`: a threshold of 24 dp in one direction; at the top of the page, while loading and on an error the panel is visible, with the keyboard it is hidden.
- The panel pushes the page rather than lying over it (`WEBVIEW.md`, "Bottom panel"). On a page without scrolling or with scrolling smaller than the threshold the panel does not hide. Checked every 400 ms while the page is visible.
- Until the page is touched the panel does not hide (`touched`): Yandex Video scrolls itself while loading. While the panel moves (`PANEL_MOVES_MS`), scrolling is not counted: the height change causes it.
- `Detours` are addresses that do not open in the browser: the counter link `redirect.appmetrica.yandex.*` (on the user's phone the connection to it breaks) → straight to the site behind it; `plus.yandex.ru/app/…` → the Plus home page.

## Typing an address (`AddressEditor`)
- Suggestions bottom up: bookmarks (`Settings.suggestBookmarks`, the setting `ui/SuggestBookmarks` shared with the PC), popular services, history, search engine (`Suggest.join`).
- Services are `web/Services.kt`, a port of `SiteSuggest.cs` and `ServiceList.cs`: links from the suggestions of both search engines and an own list. The list is a copy from the PC, change in both. They cannot be turned off. Icons that are missing are
  from Yandex's collection, the site itself is not requested.
- While the field holds the untouched page address, "Delete" and "Copy" are above it.

## The engine crashed
`Browser.onEngineGone`: killed by the system — the page loads again by itself; crashed — "The page crashed" and a button, so as not to
crash in a loop. Check: `adb shell am start -n com.diemonic.myBrowser/com.lokal.browser.TestErrorActivity --es engine killed|crashed` (does not write to BugSnag).

## Tabs screen (`ui/TabsScreen.kt`)
- Card order is `TabCards.order`: the grid goes bottom up (`reverseLayout`) and right to left (RTL only on the grid, inside a card the direction is normal).
- **The snapshot** (`Snapshots.take`) is taken at the moment the page leaves the screen: `setOnScreen(false)`, tab switch, `onPause`. The frame with the new screen
  is not drawn yet, so `PixelCopy` takes the previous one. The menu and the address field cover the page: the snapshot is before they appear (`Browser.covered`).
- The last 24 snapshots are in memory, the rest are read from disk when the card appears.
- **Closing by the user** (`Browser.closeTab`) does not delete the tab's files at once: `Browser.closed` waits for "Undo", after 5 s or on leaving
  the screen — `forgetClosed`. Did not make it (the app was killed) — `AppData.openProfile` removes the leftovers. A window that closed itself cannot be brought back.
- "Undo" gives the tab a **new id** (files and snapshot move): another device's request to close it could remain on the old one (`SYNC.md`).
- **Other devices' tabs** (`ui/OtherDeviceTabs.kt`): a capsule on top, visible if anyone has tabs. No snapshots, the icon only from cache, without network. A tap opens a copy here,
  the cross is a request to close there; no `Id` — no cross. The list is `AppData.otherTabs`.
- Buttons at the bottom center: history, bookmarks, incognito. The mask (`openIncognitoHome`) opens the dark home screen and, unlike the button on it, never turns the mode off.
- Another device's request is `Browser.closeAsked`: at once and without "Undo".
- A swiped card closes the tab when it has flown away, and if the screen was closed earlier, in `onDispose`. The finger-following shift is written straight into state, not through `launch { snapTo }`:
  a late coroutine broke off the fly-away, and the card stuck halfway and the tab did not close.
