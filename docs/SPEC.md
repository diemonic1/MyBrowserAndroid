# What the browser must be like

The user's requirements and the decisions made. How it works in the code — `docs/agents/*`. Where it differs from the PC version, this file is right; the exception is the sync format, there
`../MyBrowserWindows/docs/SYNC.md` is right. Features that are not here — only at the user's request.

The development plan and journal are done and deleted. They are in git history: `git show 5e7c5b4:PROGRESS.md` (what was checked and how), `git show 5e7c5b4:docs/PLAN.md`.

## 1. Look references
`docs/reference/`: `1-main-bottom-bar.png` — the bottom row of buttons; `2-main-screen.jpg` — home screen (do not take the top buttons, chips and Alice); `3-default-background.webp` — default background;
`4-tabs-empty.jpg`, `5-tabs-grid.jpg` — tabs screen (the order of cards in the picture is wrong, see 5). Do not use Yandex logos and icons.

## 2. Three screens
Home (it is also the new tab, appears on every launch), web page, tab list. An empty home screen does not count as a tab. Tabs are saved after the app is closed.
Rotation works, there is no separate tablet layout. The theme is dark, languages are files (`docs/LOCALIZATION.md`).

## 3. Home screen (`docs/agents/HOME.md`)
- A full-screen picture with a clock and date on it, weather if wanted. Long-press the background — "Change background", "Edit buttons", a grid of 2, 3 or 4 columns (with two — capsules).
- Site buttons are **the phones' own list**: not the PC apps and not bookmarks. Any number, can be changed, deleted and reordered. Without sync a new phone has none, only "Add".
- Pull down — buttons instead of the clock, up — back, up once more — tabs. The motion follows the finger.
- Each profile has its own buttons, the background and grid are shared. **The buttons are synced** (the user's decision, 29.12.2026): a new phone gets them from the cloud. The background and grid are not sent to other devices.
- **The weather settings are synced** (the user's decision, 29.12.2026; before that they were each phone's own): on or off, city, degrees, icon, size, what a tap opens. A new phone gets them from the cloud. The weather on the PC start page is set separately.
- A tap on a button opens a new tab.
- The search line "Search or type URL": "+" on the left (a photo from the camera or gallery → search by picture at once), microphone on the right.
- The bottom row is exactly 4 buttons: profile, incognito, tab count, "☰". A light blur under it. There is no "new tab" here: the home screen is the new tab itself (the user's decision, 29.12.2026).
- In incognito the profile button on the home screen does not open the list but returns the ordinary screen, as the mask does (the user's decision).

## 4. Web page (`docs/agents/TABS.md`)
- The same bottom panel, with "new tab" in place of incognito. The line shows only the site, the full address on tap. Reload on the left, microphone on the right, no ellipsis.
- Pull the page down — reload. The panel hides on scrolling down and appears on scrolling up; the phone's system bar does not hide.
- "Back" on the first page of a tab — to the tab from whose link it was opened, otherwise to the home screen, the tab stays.
- Suggestions while typing: bookmarks, popular services, history, search engine.
- Long-press on a link and on a picture — menu: new tab, copy, share, download, find the picture.

## 5. Tabs screen (`docs/agents/TABS.md`)
- Cards in two columns with a page snapshot. **The newest is in the bottom right corner**, the second in the bottom left, the third above the first: right to left, bottom to top. Empty space occurs only at the top left.
- Close — the cross or a swipe; "Undo" is visible for a few seconds.
- Search at the bottom left, new tab at the bottom right, between them history, bookmarks and incognito. At the top — the choice of device and its tabs.

## 6. The "☰" menu (`docs/agents/PAGE_MENU.md`)
Always: history, downloads, bookmarks, extensions, power saving mode, settings. On a page also: share, translate, desktop site, find, scrolling screenshot, save page, bookmark.

## 7. History, bookmarks, downloads (`docs/agents/BOOKMARKS.md`, `DOWNLOADS.md`)
Each profile has its own history and bookmarks, bookmarks have folders, as on the PC. Downloads go to the phone's shared "Downloads" folder, the download list is not sent to other devices.

## 8. Profiles (`docs/agents/PROFILES.md`)
- Own to a profile: tabs, history, bookmarks, downloads, buttons, logins, enabled extensions and their data. App settings are shared.
- The password is at least 4 characters, as on the PC; the main profile has no password. Login only by password, no fingerprint.
- The data of a password-protected profile is encrypted. **Cookies and logins stay in the app's storage unencrypted** (the user's decision), the password window says so honestly.
- It closes on a profile switch, on closing the app and after 5 minutes in the background. Its content is not shown in recents, but **screenshots are allowed**: do not set `FLAG_SECURE` permanently.

## 9. Sync (`docs/agents/SYNC.md`)
- The whole PC protocol, both ways. PC apps are not visible on the phone but are stored and passed on. Logins are not synced.
- On opening, while running and on going to the background; not while the app is closed. There is no sync notification.
- Extension data arrives once, at the first install.

## 10. Extensions (`docs/agents/EXTENSIONS.md`)
Must work:

| Extension | Id |
|---|---|
| D!EMONIC Ads Block | `fgcfdfgdgdpdhifofollnaabpfafjmcb` |
| Steam Currency Converter | `ocabaebkfcojookdnihccpcngaaigfan` |
| uBlock Origin Lite | `ddkjiahejlhfcafbddmgiahcphecmpfh` |
| AdBlock | `gighmmpiobklfepjocnamgkkbiglidom` |

- For blockers the main thing is that there are no ads, their windows and settings — as far as possible.
- Extensions arrive from the PC disabled. **Nothing enables itself, and enabling is not offered.**
- D!EMONIC Currency Converter is not needed.

## 11. Error reports (`docs/agents/ERRORS.md`)
The BugSnag project and key are the same as on the PC, with the `android` mark. Only with consent, without addresses, paths and names; while a password-protected profile is open — nothing. Do not send a trial error to BugSnag.

## 12. Settings
The list of sections — `ui/SettingsScreen.kt`. New ones — at the user's request.

**Updates** (the user's decision, `docs/RELEASE.md`): the app checks GitHub releases at the start and offers a newer version; the check can be turned off and run by hand in the settings. The PC and Android versions are released and updated separately, by their own tags and scripts, in the same two repositories, which the user makes public.

**Power saving mode** (the user's decision, 02.01.2027, `docs/agents/ECO.md`): one mode, as on the PC, switched in its own section and in the "☰" menu. Its leaf is green while it is on and like the other icons otherwise; the section says on or off. Dark pages are a separate switch there.

## 13. What we do not do
Site notifications, an ellipsis in the line, buttons at the top of the home screen, continuous sync of extension data, the PC's sidebar and edge panel, app popups.

## 14. How the browser presents itself to sites (`web/BrowserIdentity.kt`, `docs/agents/WEBVIEW.md`)
As DuckDuckGo for Android (the user's decision): it also runs on the system WebView.
- `User-Agent` — of an ordinary mobile browser: without WebView marks, phone model and exact version, the engine number is real. "Desktop site" — `X11; Linux x86_64` without `Mobile`.
- Client Hints: `MyBrowser` instead of `Android WebView`. Present as Chrome only if signing in to Google does not work otherwise; now it works under its own name.
  Trap: `getUserAgentMetadata` throws `UnsupportedOperationException` on some WebViews.
- `X-Requested-With` — `MyBrowser`: otherwise the package name goes out, and to an empty one Sber answers with a refusal.
- Set on every new WebView before the first load, the same for all tabs and profiles.
- **Do not embed** the Mintsifry (Russian Ministry of Digital Development) root certificate (the user's decision). The app does not trust certificates installed in the phone either, so `sberbank.ru` and `online.sberbank.ru`
  show "Connection isn’t secure".

## 15. Animations
The user's request: **everything new gets light and fast animations**: screens, menus, windows, rows and cards, tabs and profiles, presses.
- Take the ready ones from `ui/Motion.kt`: appearance 170 ms, leaving 110, movement across the screen 220, the home screen fades in over 240. Nothing longer than 250 ms except movement following the finger.
- Animation does not delay the action: a press fires at once, the next one does not wait for the end.
- What the finger leads follows it exactly and finishes at its speed. An interrupted movement continues from the current place.
- Nothing blinks: the lower screen stays while the upper one leaves. Move a layer (`graphicsLayer`), do not rebuild the layout every frame.

## 16. Password managers (`docs/agents/SITES.md`)
Bitwarden and other autofill services fill logins on sites, in frames and in sign-in windows. We do not read, store or log passwords ourselves.

## 17. Decided without the user, can be changed
**Sites and downloads**
- Before every download — a question with the name and size, except "Download" from the long-press menu. A downloaded `.apk` is not opened from the list: that needs the right to install apps.
- "Open in new tab" shows the new tab at once. "Back" on a page opened from another app goes to the home screen.
- MIDI — always refused. A third-party frame asks for permissions every time. Third-party cookies are allowed, as in Chrome. The certificate page has "Open anyway" — for routers and home servers.
- We do not offer by ourselves to become the default browser: only an item in the settings (the user's decision).

**History and bookmarks**
- A site from them opens in the current tab if the list was opened from a page, and in a new one if from the home screen.
- "Add to bookmarks" shows a window with the title, address and folder. The top level "Bookmarks" is the PC bookmarks bar. A new or moved one goes to the end of the folder.
- A bookmark and an empty folder are deleted at once, a folder with content and the whole history — after a question. There is no "Undo".
- Clearing the history (the user's decision, 29.12.2026): a window with the period — last hour, day, week, all time — and the number of entries that will go. The last chosen period is remembered on this phone and not synced; the same on the PC.

**Menu and search**
- What is said by voice is searched at once. Search by photo is always in a new tab. Translation is not offered by itself.
- "Desktop site" applies to one tab and the windows it opened. In the clearing window nothing is preselected; it does not touch bookmarks, downloads and site permissions.

**Profiles**
- A new profile opens at once, after switching — the home screen. At launch — the last profile without a password.
- A password-protected profile closed — its downloads are interrupted. It can be deleted only with the password; with a forgotten password it can be neither opened nor deleted. Name and avatar are visible without the password.

**Sync**
- A folder other than `mybrowser-test` — a separate warning before connecting. After turning off, the key and password remain for turning on again.
- The question about vanished bookmarks, if closed, repeats in 30 minutes; until answered the profile is not reconciled.
- The profile password was removed on another device — its files in the cloud are closed only by the sync password, as on the PC.

**Extensions**
- Installed from the store by link through "+", updates are checked once a day and by a button. Your own one deleted on another device disappears here too.
- From AdBlock the lists in Russian, English, the phone's language and the common ones are kept. After the first enabling it opens `getadblock.com` with the install number, as on the PC; the app does not interfere.
- "Page blocked" — without an "open anyway" button.
- Extension notifications and menu items are not shown, export to a file from their window does not work.

Incognito — `docs/agents/INCOGNITO.md`.
- **The app is `com.diemonic.myBrowser`** since 1.0.154 (the user's decision). Before that it was `com.lokal.browser` (1.0.153 — `com.daemonic.myBrowser`, a misheard name): Android sees them as two apps, the user moves the data and removes the old one.
- **The release build is signed with the same key as the debug one** (`S:\Programs\MyPrograms\AndroidKeystore\MyBrowserAndroid.keystore`): updates install over the app and the data stays. Copy the key file to a safe place: if it is lost, no update can be installed. A store would need an own key and a reinstall.

## 18. Waiting for the user
- **Checking by hand** — `docs/checks/ACCEPTANCE.md`.
- **Which blocker to keep.** A check on 23.12.2026 on gazeta.ru, lenta.ru and sport-express.ru: both remove the ads on the first screen; uBlock Origin Lite let through 0–1 tracking responses, AdBlock 4–5, and it takes more space. YouTube was not checked.
- **Which other extensions are needed** on the phone: the rest were not checked.
- **PC version:** whether to start as for the first time if the cloud folder was changed (on the phone it is so). Until then do not connect the working program to the test folder.
- **Small things of the PC version found on 23.12.2026** (they do not corrupt data; before fixing check they are not fixed yet, fix with the user's consent): the order of bookmarks after simultaneous edits of one folder
  (`SYNC.md` 5.2, code `SyncProfile.ApplyBookmarks`); after a restart the state files are rewritten once, and an interrupted upload is forgotten (`SyncEngine._written`, `_unfinished`); after changing the sync password
  the files of a closed password-protected profile stay on the PC under the old key until it is opened; old image batches in the cloud are not deleted.
