# Home screen

- **Buttons** — the profile's `home.json` (`data/Home.kt`), order in the file = order on screen: the first is at the bottom left. Background and column count are shared
  by the profiles, in `settings.json`; they do not go to sync.
- **Clock** — `HomeClock.kt`: in the buttons' place until the home screen is pulled down; fades by `HomeState.openness`. Digits — Special Sans Digits, as on the PC tablo
  (`res/font/clock_digits.ttf`: the same file as `src/Assets/tablo/fonts/SpecialSansDigits.ttf` on the PC; it has only digits and the colon, no letters). Date — Roboto Light. Color — dark or white —
  by the brightness of the picture exactly under the clock (`Picture.lightAt`, `ClockFace.isDark`).
- **Grid** — `HomeGrid` (pure, with tests): rows grow upward from a line, only the line's height moves. Usually all rows are above the screen, pulled down — all are visible; what did not fit
  scrolls further. In 2 columns the buttons are capsules (`Capsule`), each 43 % of the screen width. State — `HomeState.shift` in `HomeScreen.kt`.
- **Bottom-up — tabs** (`HomeState.pull`, threshold — `HomeGrid.opensTabs`): only from the normal position; with the buttons revealed the same movement hides them. Both the screen and the bottom panel catch it (`pulls`).
- The shift is read only in `graphicsLayer`: nothing is rebuilt during the movement. `HomeState.grid` is state, otherwise the layers would not learn of new insets.
- Touches are caught by `Buttons`: it lies over the picture, a handler on the picture itself would get nothing. A button's long-press must be **inside**
  `clickable` (after it in the chain), otherwise after a long-press the tap fires too.
- Long-press and release — button menu, long-press and drag — reorder; at the screen edge the rows scroll by themselves. The list editor — `EditButtonsScreen.kt`.
- **Capsule color** — `IconColors.calm`: the icon's main saturated color, darkened to 4.5 contrast with white text; a grey icon — `NEUTRAL`. Computed once per icon
  (`WeakHashMap`). A white icon without a background (`isWhite`) gets a dark circle.
- **Glass under the panel** — `Glass`: the screen is drawn into a `GraphicsLayer`, the panel draws its half-size copy with `BlurEffect` 6 dp: the user asked for a light blur (Android 12+; below — a dark translucent one).
  Name what moves under the glass in `moves`: otherwise it is not redrawn. Measured on 1.0.71 (debug, 24 capsules, scrolling): 50 % of frames 5 ms, 95 % 7 ms.
- **Background** — `Backgrounds`: file `background-<time>.webp`. `Picture.bottomLight` — the lighter the bottom, the darker the glass under white icons. A light top (`isTopLight`) — the clock and the phone's
  icons on the home screen are dark (`App.kt`), there is no dimming under them; dark — white. The grey haze at the top is weak (`HAZE`): a strong one the user called dirty.
  Choice — the system `PickVisualMedia`, no permissions needed.

## Site icons (`web/SiteIcons.kt`, `web/IconFetch.kt`)
- The profile's `tab-icons/<site>.png`, as on the PC. A large icon is not replaced by a small one.
- From an open page: `onReceivedIcon` (small) and `onReceivedTouchIconUrl`. For buttons without an icon — once from the site **root**:
  `apple-touch-icon.png`, `favicon.ico`, then `<link rel=icon>` of the main page. A failure is remembered for 7 days (`icon-misses.json`).
- **The PC scheme** (the user's request of 26.12.2026; `../MyBrowserWindows/src/Icons/TabIcons.cs`): first the page's own icon, and only without it the site icon. Otherwise apps of one site
  (`name.github.io/…`) share an icon — of the one opened last. Show and request everywhere through `BookmarkIcons`, not through `SiteIcons`.
  A bookmarked page or a home screen button: `bookmark-icons/p_<sha1 of the address>.png`, shared with the PC, written at every opening. One chosen on the PC by hand (`pinned.txt`) does not change.
  For other pages their own icon is remembered until the program closes, then the site icon is seen.
- The engine gives all icons of a page one by one and in any order (48, 32, 192): the largest is taken until the page names others (`Page.iconCame`).
- No own icon — `assets/site-icon.js` (a copy of `DomainIcon.cs`): the main domain's favicon, then a logo on the page; arrives like an ordinary one.
- Check — `TestIconsActivity --es urls "address address"`.
- Local networks are not requested: the name is checked, then the addresses from DNS, and the same after every redirect (`LocalNetwork`).
- SVG is not supported: instead of the icon — the first letter of the label.
- `SiteIcons` keeps icons by site name for the open profile; on a profile switch they are reset (`Browser.forgetProfile`). In memory — the last 300
  (`data/Recent.kt`), the rest are read from disk when needed again.

## Animations
The home screen only fades in (`Motion.fade`), without sliding — both from a page by "Back" and as a new tab from under the tab list (the user's decision of 24.12.2026).
All times and transitions — `ui/Motion.kt`, rules — `docs/SPEC.md`, 15.
