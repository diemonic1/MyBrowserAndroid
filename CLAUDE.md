# MyBrowser для Android — правила для агентов

Android-версия браузера с ПК (`../MyBrowserWindows`, WinUI 3 + WebView2): Kotlin + Jetpack Compose + системный
Android WebView. С пользователем общаться **по-русски**.

## Состояние
Все этапы плана (0–13) сделаны, идёт ручная проверка пользователем по `docs/checks/ACCEPTANCE.md`. **На телефоне пользователя синхронизация подключена к его настоящему облаку: данные там не подменять и не менять, они уедут на ПК.** Ads Block на телефоне не проверялся.
Перед работой — `PROGRESS.md` (решения, вопросы, известные проблемы) и `docs/agents/*` по теме; ТЗ — `docs/PLAN.md`, раздел 1.

Функции, которых нет в плане, — только по просьбе пользователя.

**Идёт большая работа по этапам** вместе с ПК (инкогнито, цвет профиля; список для пользователя — `CHECK.md` там же). План и журнал общие, в репозитории ПК: `../MyBrowserWindows/docs/incognito/PLAN.md`
и `PROGRESS.md` рядом. Там же — на каких этапах нужен телефон; сборки ставить по adb через Wi-Fi.

## Главные правила
- Сборка устроена как в `S:\Programs\MyPrograms\Video\VideoPlayer_Android`; этот проект — образец, в нём ничего не
  менять. Словарь понятий и поведение браузера — `../MyBrowserWindows/CLAUDE.md`, протокол синхронизации —
  `../MyBrowserWindows/docs/SYNC.md`.
- Инструменты и кеши — в стандартных местах (ниже), ничего из Unity не брать. `.cache/` в проекте — только для снимков, пакетов и файлов проверок.
- Не коммитить `.cache/`, `build/`, `local.properties`, `keystore.properties`, ключи, `*.apk`.
- **Закончил правку — сразу коммит и `git push` в `origin`**, без вопроса пользователю и не копя: тесты прошли, `assembleDebug` собрался. В коммит входит
  `build-number.json`; сообщение — по-английски, что изменилось для пользователя, с номером версии (как в истории). Ставить на телефон не обязательно.
  Пуш не прошёл — сказать пользователю, `--force` не использовать.

## Сборка
Обычный Gradle-проект: `gradlew.bat` в корне (Gradle Wrapper 8.13). Всё лежит в стандартных местах, общих для всех проектов:
Gradle, JDK 17 (`gradle/gradle-daemon-jvm.properties`) и библиотеки — в `~/.gradle`, скачиваются сами; Android SDK — в
`%LOCALAPPDATA%\Android\Sdk`, путь к нему — в `local.properties` (пишет Android Studio) или `ANDROID_HOME`.

```
gradlew.bat testDebugUnitTest      # тесты на JVM
gradlew.bat assembleDebug          # app\build\outputs\apk\debug\MyBrowser_v1.0.<build>.apk
gradlew.bat installDebug           # на подключённый телефон
gradlew.bat assembleDebug -Pprobe  # отдельное приложение com.lokal.browser.probe для проверок без данных пользователя, номер сборки не растёт
gradlew.bat assembleRelease        # выпускная, без подписи: на телефон не встанет, пока нет ключа (PROGRESS.md, этап 13)
```

- Каждый `assemble*`/`install*` увеличивает номер сборки в `build-number.json` (коммитится); версия — `1.0.<build>`.
- `*.apk` не коммитить: готовые сборки раздаются через GitHub Releases.
- **Ключ подписи** — в `keystore.properties` (не в git, шаблон `keystore.properties.example`); у пользователя это
  `S:\Programs\MyPrograms\AndroidKeystore\MyBrowserAndroid.keystore`. Без файла берётся обычный отладочный ключ, и такой APK не встанет
  поверх приложения пользователя. Ключ не коммитить и не терять.
- Версии: AGP 8.10.1, Kotlin 2.1.21, Compose BOM 2025.05.01; общие с видеоплеером и Lokal_android библиотеки держать
  одной версии.

## Структура
```
app/src/main/java/com/lokal/browser/
  BrowserApp.kt, MainActivity.kt   запуск; единственная Activity
  data/      данные: AppData (состояние для экранов), JsonStore, ProfileFiles, ProfileColor (цвет профиля), MainName (имя основного профиля), модели — docs/agents/APPDATA.md;
             Bookmarks, History, Find (поиск в списках) — docs/agents/BOOKMARKS.md; SavedPages, SealedFolder (большие зашифрованные файлы) — docs/agents/SAVED_PAGES.md
             PageStore (куда страница кладёт то, что оставляет), IncognitoSession — docs/agents/INCOGNITO.md
  errors/    отчёты об ошибках — docs/agents/ERRORS.md
  l10n/      L (тексты и язык программы), DatePatterns, LanguageMatch, Plurals, TextFile, AssetTexts — docs/LOCALIZATION.md
  web/       Browser (вкладки и их страницы), Snapshots (снимки для карточек), Page, BrowserWebView, SecretWebView (клавиатура в инкогнито), PageError, PanelRules, Detours (обход адресов, которые не открываются) — docs/agents/TABS.md;
             Address («адрес или поиск», короткий адрес), Suggest (подсказки), Services (популярные сервисы), BrowserIdentity (как представляемся сайтам, план 1.14)
             SiteIcons, IconFetch, LocalNetwork (значки сайтов) — docs/agents/HOME.md
             Questions, SystemAsk, SiteRequests, FileChooser, AppLinks, DefaultBrowser (что просит сайт) — docs/agents/SITES.md
             PageSaver, SavedCopy (сохранённые страницы и копии открытых для чтения без сети), PageVideo (видео для маленького окна) — docs/agents/SAVED_PAGES.md; BookmarkIcons (свои значки страниц: закладки, кнопки, вкладки)
             OpenMeteo, WeatherNow (погода) — docs/agents/WEATHER.md
             PageTranslation, Translator, PageLanguage, DesktopView, PhotoSearch, SiteData, PageShot (скриншот всей страницы), PngWriter (меню «☰», «+», очистка) — docs/agents/PAGE_MENU.md
  profiles/  ProfileManager (действия с профилями, автозакрытие), ProfileVault, Pbkdf2 (ключ из пароля), ProfileSealing, VaultFiles (шифрование), OpenTrace (замер открытия), WebProfiles (cookies) — docs/agents/PROFILES.md; Incognito (сессия), WebFolders — docs/agents/INCOGNITO.md
  sync/      SyncEngine (проход), SyncState (diff, merge), ProfileRecords (данные ↔ записи), SyncHost, SyncCrypto, S3Client, SyncConnection, JsonText, OtherTabs (вкладки других устройств, просьбы закрыть), SyncJournal, RequestStats (счёт запросов);
             SyncHub (когда и что в приложении), SyncJob (последняя отправка, когда приложение закрыли), AppSyncHost, CommonRecords, SyncSettings, KeystoreBox, SyncRhythm, SyncTexts — docs/agents/SYNC.md
  ext/       Extensions (всё вместе), ExtPackage и CrxFile (пакет), PageExtensions (скрипты на сайтах), ExtTabs (какие вкладки видны расширению), ExtApi (`chrome.*`), ExtWeb (окна и фон), RuleIndex и ExtRules (блокировка запросов) — docs/agents/EXTENSIONS.md
  downloads/ Downloads (очередь и список), HttpDownload, SavedFile, FileNames, DownloadService (уведомление) — docs/agents/DOWNLOADS.md;
             файлы из самой страницы (`blob:`) — web/PageFiles.kt
  ui/        App (оболочка), Nav (переходы, «Назад»), Motion (все анимации, план 1.15), PageScreen,
             HomeScreen, HomeClock (часы), HomeGrid, Backgrounds, Glass (размытие под панелью), IconColors (цвет капсул), EditButtonsScreen (главный экран) — docs/agents/HOME.md;
             WeatherSettings, WeatherIcon — docs/agents/WEATHER.md;
             HistoryScreen, BookmarksScreen, BookmarkDialogs, ListHeader (шапка списка с поиском) — docs/agents/BOOKMARKS.md;
             TabsScreen, OtherDeviceTabs (вкладки других устройств), SettingsScreen (список разделов и их страницы), DownloadsScreen, PageQuestions (вопросы сайтов), PressMenu (меню удержания), FullScreenView,
             PageBars (поиск на странице, полоска перевода), SearchInput (фото и голос), PageShotView (снимок страницы), ClearDataDialog — docs/agents/PAGE_MENU.md;
             CopyBuffer (буфер обмена, пометка для инкогнито), IncognitoLook (вид инкогнито: маска, цвета, тёмный главный экран) — docs/agents/INCOGNITO.md;
             ExtensionsScreen, ExtensionWindow — docs/agents/EXTENSIONS.md;
             Profiles, Avatars, ColorPicker (список профилей, окна, аватарки, палитра) — docs/agents/PROFILES.md;
             SyncMenu (цвет, меню и журнал), SyncScreen (настройки синхронизации и её вопросы) — docs/agents/SYNC.md;
             SavedPagesScreen, VideoWindow (картинка в картинке) — docs/agents/SAVED_PAGES.md;
             Browsing (действия с вкладками), AddressEditor (ввод адреса), BottomPanel, Menu (нижний лист), ErrorConsent, Components (кнопки, окно-вопрос, toast), Theme (Lk), Lucide
app/src/debug/                     проверки по adb: TestErrorActivity (пробная ошибка, пропажа движка), TestPhotoActivity (поиск по своей картинке), TestSiteDataActivity (очистка на отдельном профиле), TestProfilesActivity (шифрование и аватарка), TestSyncActivity (ядро синхронизации и его скорость), TestRulesActivity (скорость правил блокировки), TestLookActivity (окно на боку и крупный шрифт без настроек телефона), TestViewsActivity (виды с выдуманными данными: чужие вкладки, капсулы, журнал, скриншот, цвета профилей), TestShotActivity (скриншот всей страницы), TestIconsActivity (значки страниц одного сайта), TestIncognitoActivity (вкладки инкогнито командами)
app/src/main/assets/locales/       тексты программы, файл на язык; `ru.json` — исходный
app/src/main/assets/page-translate.js  скрипт перевода, копия с ПК
app/src/main/assets/page-save.js  скрипт сохранения страницы
app/src/main/assets/site-icon.js  значок для сайта без своего, копия с ПК (`DomainIcon.cs`)
app/src/main/assets/ext/chrome.js  `chrome.*` для расширений
app/src/test/                      тесты на JVM: data, downloads, errors, ext, l10n, profiles, sync, ui, web; `resources/sync-vectors.json` — копия с ПК
docs/agents/WEBVIEW.md             что умеет WebView, числа и обходы — читать перед работой со страницами
docs/SOURCES_NOTES.md              где в образцах лежит нужное каждому этапу
docs/checks/                       что проверить руками: ACCEPTANCE.md — общий список, stage-<N>.md — подробно по этапам
check-services.ps1                 живы ли внешние сервисы (перевод, подсказки, погода…), настоящими запросами: LiveServicesTest.kt, туда же — новые сервисы; обычные тесты его пропускают
tools/phone.sh                     проверка на телефоне по adb: нажатия, снимки, запись анимаций, копия данных пользователя
tools/sync_check.sh                проверка синхронизации на поддельном хранилище (fake_s3.py) со вторым «устройством» (SyncPeer.kt в тестах)
tools/incognito_check/             страница, которая оставляет все виды следов
tools/ext_check/                   тестовые расширения и страницы для них
tools/lucide2kt.mjs                значки: список внутри, создаёт ui/Lucide.kt; сами значки — `node_modules/lucide-react/dist/esm/icons` видеоплеера для ПК
tools/make_icon.py                 иконка приложения из ../MyBrowserWindows/Assets/app.ico
```
**Видимого текста в коде нет** — только через ключ: `L.t("…")`, сам текст в `ru.json`; файлы других языков не трогать (`docs/LOCALIZATION.md`).
Вопросы пользователю — только своим окном (`ConfirmDialog`).
Высота строки с текстом — `dp.forText()` (`Components`), иначе крупный шрифт телефона обрежется.
