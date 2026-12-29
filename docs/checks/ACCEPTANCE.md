# Final check by hand

The latest build is already on the phone. Go from top to bottom; details and rare cases are in `stage-<N>.md` in this folder. Something does not match — note the item number and the site.

## 1. Without preparation
1. Open the browser → home screen: clock and date, color to suit the picture; background and site logins in place.
2. Long-press the background → columns 2/3/4 (with two — capsules with the icon color), own picture, "Edit buttons". With a light picture the clock and phone icons are readable. (3)
3. Pull the home screen down → buttons instead of the clock, up → back, up once more → tabs. Under the bottom panel they are seen blurred. Long-press a button and drag → it moves, in two columns too. (3)
   Settings → "Weather": turn on, choose a city → temperature and icon under the date; the size changes; a tap on the weather → Yandex Weather of that city.
4. Type a word and a site address → suggestions (bookmarks, popular services, search), the site. On a page tap the field → "Delete" and "Copy" above the address. The loading bar is above the bottom panel. Scroll down → the panel hides, up → returns; the page changes height smoothly, the site's bottom buttons are always visible. On a short page (Cloud.ru sign-in) it does not hide. (2)
5. Your usual sites: sign-in, feed, video (YouTube, Yandex Video), fullscreen video, map. Yandex Music → the tab does not hang on `appmetrica`. Pull the page down → it reloads. (2, 5)
6. Open 4–5 sites → tab count → cards; the cross, swipe, "Undo", search at the bottom left. (4)
7. Close the browser from recents and open → tabs, history and bookmarks in place. (2, 6)
8. "☰" on a page: translation, find in page, desktop site, "Share", bookmark. (7)
9. History: days, search, deleting a record. Bookmarks: folder, move, reorder by finger. (6)
10. "+" → photo from the camera and from the gallery → results. Microphone → say → search. (7)
11. Send a photo to a site; download a file → notification, "Downloads", the file opens. (5)
12. Long-press a link and a picture → menu. A Telegram or phone link → a question first. (5)
13. Settings → "Profiles" → "New profile" → empty, without logins; set a password, minimize for 5 minutes → it closed by itself. Return to "Main" → everything as before. (8)
14. Rotate the phone on the home screen, a page and tabs → nothing lost, the page did not reload.
15. Phone settings → large font → home screen, "☰", settings are readable. Put the font back.
16. Airplane mode → reload a page → "No internet"; turn it off → it opens.
17. A week of ordinary life → in the phone's "Battery" MyBrowser spends almost nothing in the background.

- **Small window:** play a video with sound on YouTube → minimize the browser → the video plays in a small window; pause, enlarge, cross. The same from fullscreen and on other sites with video.
- **Tabs on closing:** open a new tab on the phone → swipe the browser from recents at once → in a few seconds it is visible on the PC among the phone's tabs.
- **Saved pages:** open a page → "☰" → "Save page" → turn on flight mode → "Settings" → "Saved pages" → open. Slow Roads — drive around, change the season and the car.
- **Reading without internet:** open 3–4 pages, wait about 10 seconds on each → close the browser → flight mode → open them again: text and pictures in place, "No internet, copy from …" at the bottom. A link to another opened page and "Back" work.
  Turn the network on → "Reload" → the live page. The same after opening over mobile internet. The switch is "Settings" → "Saved pages".
- **Scrolling screenshot:** open a long page, an infinite feed too → "☰" → "Take scrolling screenshot" → the shot at once, the page at the same place; "Save" and "Copy" (paste into a messenger).
- **Profile color** — `profile-color.md`.
- **Bookmark icons** — as on the PC, in all folders.

## 2. Your data is needed
18. **Bitwarden:** sign-in on a site, in a pop-up sign-in window, an offer to save a new password. (5, item 1)
19. **Default browser:** Settings → "Default browser" → "Make MyBrowser default" → a link from a messenger opened with us. (5, item 2)
20. **uBlock Origin Lite or AdBlock** (one of the two): install by the link from `stage-12.md`, go through your own 5–10 sites and YouTube.
21. **Steam Currency Converter:** install by the link from `stage-11.md`, enable → prices in your currency.
22. **Sync**, strictly by `stage-10.md`. **Do not connect the working PC version to the `mybrowser-test` folder:** real data would go into the trial folder, and trial edits into the working one.
    1. Phone: folder `mybrowser-test`, a new trial password → "Check connection" → "Turn on" → "Everything is synced".
    2. A second PC — under a separate Windows account, the same folder and password → bookmarks, history, a password-protected profile travel both ways.
    3. Turn off and delete the copy, remove the trial data from the phone, close MyBrowser on the PC and copy `%APPDATA%\MyBrowser`.
    4. Working folder and working password → "Check connection" must name your PC; if it does not, do not turn on.
    5. Tabs: on the PC open a site, wait 5 minutes or open the sync window there → on the phone the sync menu → "Tabs" → capsule on top → PC. Tap a tab → a copy here.
       The cross → it closed on the PC too. And the reverse: close a phone tab from the PC.
    6. Change a bookmark → the ring at the profile is white, then green. Open a site → the ring does not change. Without network → red. The journal is in the sync menu.
    7. "Statistics" there too: the request count grows, after an upload from the PC its numbers are visible; on the PC the same. On the 1st they start from zero.
    8. Sync settings: "Devices" and "Connection details" unfold, values are copied. The bin at an old device → a question → it disappears here and on the PC, bookmarks stay everywhere.
23. **D!EMONIC Ads Block** — after item 22: "Extensions" → "From other devices" → install, enable → settings as on the PC, ads are removed. (11, item 2)
24. **Error reports:** a trial one was not sent. If something crashes during the check, look in BugSnag that the report has the Android mark and nothing personal.
25. **Clearing "Site data"** signs out of all accounts: check only if you are ready to sign in again. (7, item 4)

## 3. Your decision is needed
26. Which blocker to keep and which other extensions are needed.
27. Signing the release build — the options are in `docs/SPEC.md`, 18.
28. PC version: whether to start from a clean slate when the sync folder changes, and whether to fix the small things found in it (same place).
29. What the agent decided by itself and can be changed — `docs/SPEC.md`, 17.
