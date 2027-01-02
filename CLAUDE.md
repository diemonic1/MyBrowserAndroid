# MyBrowser for Android — rules for agents

The Android version of the PC browser (`../MyBrowserWindows`, WinUI 3 + WebView2): Kotlin + Jetpack Compose + the system
Android WebView. Talk to the user **in Russian**.

## State
Everything planned is done; the user is checking by hand with `docs/checks/ACCEPTANCE.md`. **On the user's phone sync is connected to their real cloud: do not substitute or change the data there, it will travel to the PC.** Ads Block has not been checked on the phone.
Before working — `docs/SPEC.md` (requirements, the user's decisions, what is waiting for them) and `docs/agents/*` for the topic; before checking on the phone — `docs/agents/TESTING.md`.

Features that are not in `docs/SPEC.md` — only at the user's request. Record a new decision of the user there.

Install builds on the phone by adb over Wi-Fi.

## Language: English only

- **All code, comments, names, tests, scripts, project files, docs, commit messages, release descriptions on GitHub, log lines and exception texts are written in English only.** The user speaks Russian, and you answer
  in Russian, but nothing of that goes into the files, commits or releases.
- **Russian, like any other language except English, may appear only in the translation files** (`app/src/main/assets/locales/<code>.json`).
- Any text a person sees, **error messages included**, goes through the localization system: `L.t("key")`, the text itself in the translation file. An exception or a log line
  stays in English; if an error has to be shown, show a localized text and write the English one to the log.
- **Every new or changed text is translated at once into all languages the app supports**: the key goes into every `app/src/main/assets/locales/<code>.json` (now `ru`, `en`, `tr`), with the number forms of each language.
  Deleted a key: delete it in every file. Then `python tools/locales.py` must show every language complete and without errors.
- The only exceptions are data, not text: words people type (service search, keyboard layouts), words in saved files and in the sync protocol, test samples that are about
  non-English text, the user's own terms in the vocabulary. Each such string in the code is in the list with its reason in `SourceTextsTest.kt`; do not add a log line or an error there.

## Main rules
- The build is set up as in `S:\Programs\MyPrograms\Video\VideoPlayer_Android`; that project is the model, change nothing
  in it. The vocabulary and browser behaviour — `../MyBrowserWindows/CLAUDE.md`, the sync protocol —
  `../MyBrowserWindows/docs/SYNC.md`.
- Tools and caches go in the standard places (below), take nothing from Unity. `.cache/` in the project is only for screenshots, packages and check files.
- Do not commit `.cache/`, `build/`, `local.properties`, `keystore.properties`, keys, `*.apk`.
- **Finished a change — commit and `git push` to `origin` at once**, without asking the user and without piling up: tests passed, `assembleDebug` built. The commit includes
  `build-number.json`; the message is in English, what changed for the user, with the version number (as in the history). Installing on the phone is not required.
  The push failed — tell the user, do not use `--force`.

## Build
An ordinary Gradle project: `gradlew.bat` in the root (Gradle Wrapper 8.13). Everything lives in the standard places shared by all projects:
Gradle, JDK 17 (`gradle/gradle-daemon-jvm.properties`) and libraries — in `~/.gradle`, downloaded automatically; the Android SDK — in
`%LOCALAPPDATA%\Android\Sdk`, the path to it is in `local.properties` (written by Android Studio) or `ANDROID_HOME`.

```
gradlew.bat testDebugUnitTest      # JVM tests
gradlew.bat assembleDebug          # app\build\outputs\apk\debug\MyBrowser_v1.0.<build>.apk
gradlew.bat installDebug           # to the connected phone
gradlew.bat assembleDebug -Pprobe  # a separate app com.diemonic.myBrowser.probe for checks without the user's data, the build number does not grow
gradlew.bat assembleRelease        # release build, signed with the same key; publish-release.ps1 makes it (docs/RELEASE.md)
```

- The app is `com.diemonic.myBrowser` for Android (`applicationId`, the user's decision; never change it again: it would be another app without the data), the code stays in the package `com.lokal.browser`.
- Every `assemble*`/`install*` increments the build number in `build-number.json` (committed); the version is `1.0.<build>`.
- Do not commit `*.apk`: ready builds are distributed through GitHub Releases. `publish-release.ps1` — only at the user's direct request, with `-Notes` if the user wants a description (always in English, docs/RELEASE.md).
- **The signing key** is in `keystore.properties` (not in git, template `keystore.properties.example`); for the user it is
  `S:\Programs\MyPrograms\AndroidKeystore\MyBrowserAndroid.keystore`. Without the file the ordinary debug key is used, and such an APK will not install
  over the user's app. Do not commit or lose the key.
- Versions: AGP 8.10.1, Kotlin 2.1.21, Compose BOM 2025.05.01; keep the libraries shared with the video player and Lokal_android
  at one version.

## Structure
```
app/src/main/java/com/lokal/browser/
  BrowserApp.kt, MainActivity.kt   startup; the only Activity
  data/      data: AppData (state for the screens), JsonStore, ProfileFiles, ProfileColor (profile color), MainName (name of the main profile), models — docs/agents/APPDATA.md;
             Bookmarks, History, Find (search in lists) — docs/agents/BOOKMARKS.md; SavedPages, SealedFolder (large encrypted files) — docs/agents/SAVED_PAGES.md
             PageStore (where a page puts what it leaves behind), IncognitoSession — docs/agents/INCOGNITO.md
  errors/    error reports — docs/agents/ERRORS.md
  l10n/      L (program texts and language), DatePatterns, LanguageMatch, Plurals, TextFile, AssetTexts — docs/LOCALIZATION.md
  web/       Browser (tabs and their pages), Snapshots (pictures for the cards), Page, BrowserWebView, SecretWebView (keyboard in incognito), PageError, PanelRules, Detours (ways around addresses that do not open) — docs/agents/TABS.md;
             Address ("address or search", short address), Suggest (suggestions), Services (popular services), BrowserIdentity (how we present ourselves to sites, SPEC 14)
             SiteIcons, IconFetch, LocalNetwork (site icons) — docs/agents/HOME.md
             Questions, SystemAsk, SiteRequests, FileChooser, AppLinks, DefaultBrowser (what a site asks for) — docs/agents/SITES.md
             PageSaver, SavedCopy (saved pages and copies of opened ones for reading offline), PageVideo (video for the small window) — docs/agents/SAVED_PAGES.md; BookmarkIcons (the pages' own icons: bookmarks, buttons, tabs)
             OpenMeteo, WeatherNow (weather) — docs/agents/WEATHER.md
             Eco (power saving mode, dark pages) — docs/agents/ECO.md
             PageTranslation, Translator, PageLanguage, DesktopView, PhotoSearch, SiteData, PageShot (screenshot of the whole page), PngWriter (the "☰" and "+" menus, clearing) — docs/agents/PAGE_MENU.md
  profiles/  ProfileManager (profile actions, auto-close), ProfileVault, Pbkdf2 (key from a password), ProfileSealing, VaultFiles (encryption), OpenTrace (timing of opening), WebProfiles (cookies) — docs/agents/PROFILES.md; Incognito (session), WebFolders — docs/agents/INCOGNITO.md
  sync/      SyncEngine (a pass), SyncState (diff, merge), ProfileRecords (data ↔ records), SyncHost, SyncCrypto, S3Client, SyncConnection, JsonText, OtherTabs (other devices' tabs, requests to close), SyncJournal, RequestStats (request counting);
             SyncHub (when and what in the app), SyncJob (the last upload, when the app has been closed), AppSyncHost, CommonRecords, SyncSettings, KeystoreBox, SyncRhythm, SyncTexts — docs/agents/SYNC.md
  ext/       Extensions (everything together), ExtPackage and CrxFile (package), PageExtensions (scripts on sites), ExtTabs (which tabs an extension sees), ExtApi (`chrome.*`), ExtWeb (windows and background), RuleIndex and ExtRules (request blocking) — docs/agents/EXTENSIONS.md
  downloads/ Downloads (queue and list), HttpDownload, SavedFile, FileNames, DownloadService (notification) — docs/agents/DOWNLOADS.md;
             files from the page itself (`blob:`) — web/PageFiles.kt
  updates/   AppReleases (releases on GitHub), Updates (check, download, install), window — ui/UpdateDialog.kt — docs/RELEASE.md
  ui/        App (shell), Nav (transitions, "Back"), Motion (all animations, SPEC 15), PageScreen,
             HomeScreen, HomeClock (clock), HomeGrid, Backgrounds, Glass (blur under the panel), IconColors (capsule color), EditButtonsScreen (home screen) — docs/agents/HOME.md;
             WeatherSettings, WeatherIcon — docs/agents/WEATHER.md;
             HistoryScreen, BookmarksScreen, BookmarkDialogs, ListHeader (list header with search) — docs/agents/BOOKMARKS.md;
             TabsScreen, OtherDeviceTabs (other devices' tabs), SettingsScreen (list of sections and their pages), Flags (flags of the languages), DownloadsScreen, PageQuestions (sites' questions), PressMenu (long-press menu), FullScreenView,
             PageBars (find in page, translation bar), SearchInput (photo and voice), PageShotView (page picture), ClearDataDialog — docs/agents/PAGE_MENU.md;
             CopyBuffer (clipboard, the mark for incognito), IncognitoLook (incognito look: mask, colors, dark home screen) — docs/agents/INCOGNITO.md;
             ExtensionsScreen, ExtensionWindow — docs/agents/EXTENSIONS.md;
             Profiles, Avatars, ColorPicker (profile list, windows, avatars, palette) — docs/agents/PROFILES.md;
             SyncMenu (color, menu and journal), SyncScreen (sync settings and its questions) — docs/agents/SYNC.md;
             SavedPagesScreen, VideoWindow (picture in picture) — docs/agents/SAVED_PAGES.md;
             Browsing (actions on tabs), AddressEditor (address input), BottomPanel, Menu (bottom sheet), ErrorConsent, Components (buttons, question window, toast), Theme (Lk), Lucide
app/src/debug/                     checks over adb: TestErrorActivity (a trial error, the engine going missing), TestPhotoActivity (search by own picture), TestSiteDataActivity (clearing on a separate profile), TestProfilesActivity (encryption and avatar), TestSyncActivity (sync core and its speed), TestRulesActivity (speed of blocking rules), TestLookActivity (window on its side and large font without the phone's settings), TestViewsActivity (views with made-up data: other devices' tabs, capsules, journal, screenshot, profile colors), TestShotActivity (screenshot of the whole page), TestIconsActivity (icons of the pages of one site), TestIncognitoActivity (incognito tabs by commands)
app/src/demo/                      the version for the screenshots (`assembleDemo`, com.diemonic.myBrowser.demo, no internet, the build number does not grow): DemoData writes invented data before the app starts, DemoActivity goes through the screens and saves the pictures
app/src/main/assets/locales/       program texts, one file per language; `ru.json` is the source
app/src/main/assets/page-translate.js  translation script, a copy from the PC
app/src/main/assets/page-save.js  page saving script
app/src/main/assets/site-icon.js  icon for a site without its own, a copy from the PC (`DomainIcon.cs`)
app/src/main/assets/ext/chrome.js  `chrome.*` for extensions
app/src/test/                      JVM tests: data, downloads, errors, ext, l10n, profiles, sync, ui, web; `resources/sync-vectors.json` is a copy from the PC
docs/agents/WEBVIEW.md             what WebView can do, numbers and workarounds — read before working with pages
docs/SPEC.md                       what the browser must be like: requirements and decisions
docs/agents/TESTING.md             checking on the phone: order, prohibitions, traps
docs/SOURCES_NOTES.md              what was taken from where in the models (PC, video player)
docs/checks/                       what to check by hand: ACCEPTANCE.md — the common list, stage-<N>.md — detail by stages
check-services.ps1                 whether external services are alive (translation, suggestions, weather…), with real requests: LiveServicesTest.kt, add new services there; ordinary tests skip it
tools/phone.sh                     checking on the phone over adb: taps, screenshots, recording animations, a copy of the user's data
tools/screenshots/                 make-screenshots.bat: installs the demo version beside the real app, takes `screenshots/SK1–SK4.png` (home screen, site buttons, extensions, tabs) with made-up data in English, removes it. After a visible change of these screens run it again
tools/sync_check.sh                sync check on a fake storage (fake_s3.py) with a second "device" (SyncPeer.kt in the tests)
tools/incognito_check/             a page that leaves every kind of trace
tools/ext_check/                   test extensions and pages for them
tools/lucide2kt.mjs                icons: the list is inside, creates ui/Lucide.kt; the icons themselves are `node_modules/lucide-react/dist/esm/icons` of the PC video player
tools/make_icon.py                 app icon from ../MyBrowserWindows/src/Assets/app.ico
```
**No visible text in the code** — only through a key: `L.t("…")`, the text itself in the files of all languages (`docs/LOCALIZATION.md`).
Questions to the user — only with our own window (`ConfirmDialog`).
Height of a line with text — `dp.forText()` (`Components`), otherwise the phone's large font will be clipped.
