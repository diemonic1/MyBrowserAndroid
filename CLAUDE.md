# MyBrowser для Android — правила для агентов

Android-версия браузера с ПК (`../MyBrowserWindows`, WinUI 3 + WebView2): Kotlin + Jetpack Compose + системный
Android WebView. С пользователем общаться **по-русски**.

## Состояние
Сделаны каркас (этап 1), вкладки и веб-страница (этап 2), главный экран (этап 3), экран вкладок (этап 4), загрузки, разрешения сайтов, ссылки и окна страниц (этап 5), история и закладки (этап 6), меню «☰», поиск по фото и голосом, настройки (этап 7), профили с паролем (этап 8), синхронизация (этапы 9–10; с настоящим облаком и ПК ещё не проверена), расширения (этап 11; Ads Block ждёт синхронизации), блокировка рекламы — uBlock Origin Lite и AdBlock (этап 12). Дальше — по этапам, контекст между ними очищается:

1. `PROGRESS.md` — какой этап следующий, заметки и проблемы.
2. `docs/PLAN.md` — разделы 0–2 и свой этап. Делать один этап, записать итог в `PROGRESS.md`, остановиться. Этапы 5–13 идут подряд отдельными агентами — план, 0.6.

Функции, которых нет в плане, — только по просьбе пользователя.

## Главные правила
- Сборка устроена как в `S:\Programs\MyPrograms\Video\VideoPlayer_Android`; этот проект — образец, в нём ничего не
  менять. Словарь понятий и поведение браузера — `../MyBrowserWindows/CLAUDE.md`, протокол синхронизации —
  `../MyBrowserWindows/docs/SYNC.md`.
- **Ничего не устанавливать и не писать вне папки проекта:** никаких глобальных JDK/Gradle/SDK, `~/.gradle`,
  `~/.android`, переменных среды, пакетов в SDK Unity. Инструменты Unity — только на чтение, кеши — в `.cache/`.
- Не коммитить `.cache/`, `build/`, `local.env`, `*.apk`.

## Сборка
Только через `gradlew.bat` в корне: он берёт из `local.env` (`UNITY_ANDROID_PLAYER`, шаблон — `local.env.example`)
JDK 17, Android SDK и Gradle 8.13 из Unity 6000.0.70f1 и направляет все кеши и временные файлы в `.cache/`.

```
gradlew.bat testDebugUnitTest      # тесты на JVM
gradlew.bat assembleDebug          # app\build\outputs\apk\debug\MyBrowser_v1.0.<build>.apk
gradlew.bat installDebug           # на подключённый телефон
```

- Каждый `assemble*`/`install*` увеличивает номер сборки в `build-number.json` (коммитится); версия — `1.0.<build>`.
- `android.builder.sdkDownload=false`: AGP не докачивает части SDK. `compileSdk`/`buildToolsVersion` — только те,
  что есть в SDK Unity (36 / 36.0.0).
- Версии: AGP 8.10.1, Kotlin 2.1.21, Compose BOM 2025.05.01 — как в видеоплеере. Кеш Maven в `.cache/gradle`
  скопирован оттуда (без библиотек для видео); чего там нет, Gradle скачивает сам.
- Debug-подпись — `.cache/android/debug.keystore`: если удалить `.cache/`, новый APK не встанет поверх старого.

## Структура
```
app/src/main/java/com/lokal/browser/
  BrowserApp.kt, MainActivity.kt   запуск; единственная Activity
  data/      данные: AppData (состояние для экранов), JsonStore, ProfileFiles, модели — docs/agents/APPDATA.md;
             Bookmarks, History, Find (поиск в списках) — docs/agents/BOOKMARKS.md
  errors/    отчёты об ошибках — docs/agents/ERRORS.md
  web/       Browser (вкладки и их страницы), Snapshots (снимки для карточек), Page, BrowserWebView, PageError, PanelRules — docs/agents/TABS.md;
             Address («адрес или поиск», короткий адрес), Suggest (подсказки), BrowserIdentity (как представляемся сайтам, план 1.14)
             SiteIcons, IconFetch, LocalNetwork (значки сайтов) — docs/agents/HOME.md
             Questions, SystemAsk, SiteRequests, FileChooser, AppLinks, DefaultBrowser (что просит сайт) — docs/agents/SITES.md
             PageTranslation, Translator, PageLanguage, DesktopView, PhotoSearch, SiteData (меню «☰», «+», очистка) — docs/agents/PAGE_MENU.md
  profiles/  ProfileManager (действия с профилями, автозакрытие), ProfileVault, ProfileSealing, VaultFiles (шифрование), WebProfiles (cookies) — docs/agents/PROFILES.md
  sync/      SyncEngine (проход), SyncState (diff, merge), ProfileRecords (данные ↔ записи), SyncHost, SyncCrypto, S3Client, SyncConnection, JsonText;
             SyncHub (когда и что в приложении), AppSyncHost, CommonRecords, SyncSettings, KeystoreBox, SyncRhythm, SyncTexts — docs/agents/SYNC.md
  ext/       Extensions (всё вместе), ExtPackage и CrxFile (пакет), PageExtensions (скрипты на сайтах), ExtApi (`chrome.*`), ExtWeb (окна и фон), RuleIndex и ExtRules (блокировка запросов) — docs/agents/EXTENSIONS.md
  downloads/ Downloads (очередь и список), HttpDownload, SavedFile, FileNames, DownloadService (уведомление) — docs/agents/DOWNLOADS.md;
             файлы из самой страницы (`blob:`) — web/PageFiles.kt
  ui/        App (оболочка), Nav (переходы, «Назад»), Motion (все анимации, план 1.15), PageScreen,
             HomeScreen, HomeGrid, Backgrounds, EditButtonsScreen (главный экран) — docs/agents/HOME.md;
             HistoryScreen, BookmarksScreen, BookmarkDialogs, ListHeader (шапка списка с поиском) — docs/agents/BOOKMARKS.md;
             TabsScreen, SettingsScreen, DownloadsScreen, PageQuestions (вопросы сайтов), PressMenu (меню удержания), FullScreenView,
             PageBars (поиск на странице, полоска перевода), SearchInput (фото и голос), ClearDataDialog — docs/agents/PAGE_MENU.md;
             ExtensionsScreen, ExtensionWindow — docs/agents/EXTENSIONS.md;
             Profiles, Avatars (список профилей, окна, аватарки) — docs/agents/PROFILES.md;
             SyncScreen (настройки синхронизации и её вопросы) — docs/agents/SYNC.md;
             Browsing (действия с вкладками), AddressEditor (ввод адреса), BottomPanel, Menu (нижний лист), ErrorConsent, Components (кнопки, окно-вопрос, toast), Theme (Lk), Lucide
app/src/debug/                     проверки по adb: TestErrorActivity (пробная ошибка, пропажа движка), TestPhotoActivity (поиск по своей картинке), TestSiteDataActivity (очистка на отдельном профиле), TestProfilesActivity (шифрование и аватарка), TestSyncActivity (ядро синхронизации и его скорость), TestRulesActivity (скорость правил блокировки)
app/src/main/assets/page-translate.js  скрипт перевода, копия с ПК
app/src/main/assets/ext/chrome.js  `chrome.*` для расширений
app/src/test/                      тесты на JVM: data, downloads, errors, ext, profiles, sync, ui, web; `resources/sync-vectors.json` — копия с ПК
docs/agents/WEBVIEW.md             что умеет WebView, числа и обходы — читать перед работой со страницами
docs/SOURCES_NOTES.md              где в образцах лежит нужное каждому этапу
docs/checks/stage-<N>.md           что проверить руками
tools/phone.sh                     проверка на телефоне по adb: нажатия, снимки, запись анимаций, копия данных пользователя
tools/sync_check.sh                проверка синхронизации на поддельном хранилище (fake_s3.py) со вторым «устройством» (SyncPeer.kt в тестах)
tools/ext_check/                   тестовые расширения и страницы для них
tools/lucide2kt.mjs                значки: список внутри, создаёт ui/Lucide.kt; сами значки — `node_modules/lucide-react/dist/esm/icons` видеоплеера для ПК
tools/make_icon.py                 иконка приложения из ../MyBrowserWindows/Assets/app.ico
```
Вопросы пользователю — только своим окном (`ConfirmDialog`).
Кнопка, чей этап не настал, вызывает `notReady()`.
