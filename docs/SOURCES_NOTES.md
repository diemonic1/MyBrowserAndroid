# Где в образцах лежит нужное (по этапам)

Сверено 23.12.2026. Номера строк могут сдвинуться: искать по имени. `ПК` = `../MyBrowserWindows`,
`VP` = `S:\Programs\MyPrograms\Video\VideoPlayer_Android\app\src\main\java\com\lokal\video`. Образцы только читать.

## Этап 1. Каркас
| Нужно | Где |
|---|---|
| Тема, шрифты DM Sans/Mono, стили текста | VP `ui/Theme.kt` (`Lk` :18, `sansStyle` :65), шрифты — `res/font` |
| Значки lucide | VP `ui/Lucide.kt` :29, генератор — `tools/lucide2kt.mjs` в корне видеоплеера |
| Кнопки, переключатель, выбор, `toast` | VP `ui/Components.kt`: `IconBtn` :49, `PillButton` :62, `SwitchRow` :118, `ChoiceRow` :136, `toast` :168 |
| Меню (нижний лист) | VP `ui/Menu.kt`: `MenuAction` :33, `MenuSpec` :36, `ContextSheet` :40 |
| Окно-вопрос, поле ввода | VP `ui/VideoDialogs.kt`: `ConfirmDialog` :50, `LkTextField` :65 |
| Переходы и сохранённый стек | VP `ui/Nav.kt` (`Nav` :60), оболочка — `ui/App.kt` (`App` :59) |
| Настройки в SharedPreferences | VP `data/Prefs.kt` :16 |
| JSON: атомарная запись, копия битого файла, версии | VP `data/JsonStore.kt` :16; отложенная запись — `data/AppData.kt` `DebouncedWriter` :48; ПК `Core/ProfileFiles.cs` `JsonFiles` :62 |
| Файлы профиля (обычные и зашифрованные за одним интерфейсом) | ПК `Core/ProfileFiles.cs`: `ProfileFiles` :13, `FolderFiles` :170, `VaultFiles` :240 |
| Модели | ПК `Core/Bookmarks.cs` :12, `Core/BrowsingHistory.cs` :7, `Core/Profiles.cs` :12–72, `Core/Models.cs` `UiSettings` :317; поля записей — `docs/SYNC.md` 5.1–5.4 |
| BugSnag | ПК `Core/ErrorReports.cs`: `Allow` :38, `Forbid` :56, `Report` :89, `Clean` :250; ключ — `Core/ErrorReportsKey.cs`; вопрос о согласии — `ErrorConsent.cs`; описание — `docs/ARCHITECTURE.md`, «Отчёты об ошибках» |

## Этап 2. Вкладки и страница
| Нужно | Где |
|---|---|
| Короткий адрес | ПК `MainWindow.xaml.cs` `Short` :1119 |
| «Адрес или поиск», адрес поисковика | ПК `Core/Models.cs` `UrlUtil` :765: `TryNormalizeSite` :820, `NormalizeAddress` :873, `SearchUrl` :880 |
| Подсказки | ПК `MainWindow.Suggest.cs`: закладки `MatchBookmarks` :144, `BookmarkScore` :157; адреса Google и Яндекса — `FetchSuggestionsAsync` :206 |
| Неверная раскладка | ПК `Core/KeyboardLayout.cs` :7 |
| Запись истории | ПК `Core/BrowsingHistory.cs`: `Record` :89, `UpdateTitle` :111 |
| Сохранение вкладок | ПК `Core/Profiles.cs`: `TabState` :42 |
| Образец «потянуть вниз» | VP `ui/LibraryParts.kt` `PullToRescan` :83 (только вид; сигнал — `docs/agents/WEBVIEW.md`) |

## Этап 3. Главный экран
| Нужно | Где |
|---|---|
| Значок сайта из корня | ПК `IconFetch.cs`: `FetchBestAsync` :29, `DeclaredFromHtmlAsync` :61 |
| Локальные сети не запрашивать | ПК `Core/Models.cs`: `IsLocalNetwork` :780, `IsLocalAddress` :792; `docs/SYNC.md` 5.2 |
| Перетаскивание строк списка | VP `ui/Settings.kt` `ReorderableFolders` :189 |

## Этап 4. Экран вкладок
Готового нет. Картинки в памяти и на диске — VP `data/Thumbs.kt` :16. Снимок страницы — `docs/agents/WEBVIEW.md`.

## Этап 5. Файлы, загрузки, ссылки
| Нужно | Где |
|---|---|
| Очередь загрузок (логика) | VP `data/DownloadManager.kt`: `enqueue` :221, `cancel` :506, `retry` :556 (выкинуть всё про yt-dlp) |
| Сервис и уведомление | VP `data/DownloadService.kt` :44, `build` :150 |
| Экран загрузок | VP `ui/DownloadsScreen.kt`: `DownloadsScreen` :197, `DownloadRow` :238, `formatBytes` :77 |
| `alert`/`confirm`/`prompt` | ПК `ScriptDialogs.cs` :18, :61 |
| Файл из чужой программы | VP `data/OpenedFile.kt` :18 |

## Этап 6. История и закладки
| Нужно | Где |
|---|---|
| Дерево закладок | ПК `Core/Bookmarks.cs`: `BookmarkStore` :34, `FindByUrl` :105, `Remove` :203, `Move` :210, `Key` :131 |
| История по дням, поиск | ПК `Core/BrowsingHistory.cs` `DayText` :198; `HistoryPanel.cs`: `Matches` :242, `Fill` :252, подгрузка `More` :282 |
| Экран поиска | VP `ui/SearchScreen.kt` :54 |

## Этап 7. Меню, фото, перевод, настройки
| Нужно | Где |
|---|---|
| Перевод | ПК `Core/Translation/`: `page-translate.js`, `PageTranslator.cs` (`GoogleTranslator` :25, `Encode` :82, `Decode` :98), `PageLanguage.cs`; связь со страницей — `PageTranslation.cs` (`Translate` :122, `ShowOriginal` :186) |
| Поиск по фото | ПК `MainWindow.ImageSearch.cs`: адрес Lens :28, поля формы :137, уменьшение до 1600 — `ScaledPngAsync` :185. Как отправить из WebView — `docs/agents/WEBVIEW.md` |
| Настройки: список и страницы | VP `ui/Settings.kt`: `SettingsScreen` :95, `SettingsMenu` :114; «Кеш и данные» — `ui/DataSettings.kt` :62 |

## Этап 8. Профили
| Нужно | Где |
|---|---|
| Ключи и MBV1 | ПК `Core/ProfileVault.cs`: `Create` :34, `Rewrap` :44, `Unlock` :62, `SealBytes` :109, `OpenBytes` :120, `EncryptStream` :417, `DecryptStream` :497; `docs/SYNC.md` 3.4, ловушки Java — 3.5 |
| Оборванное шифрование | ПК `Core/ProfileVault.cs` `SealFolder` :138, `Verify` :216; `ProfileSealing.cs`; `Core/ProfileRecovery.cs` |
| Окна пароля, порядок действий | ПК `DialogHost.Password.cs`: `AskPassword` :13, `AskNewPassword` :16; `ProfilePasswords.cs`: `Set` :14, `Change` :142, `Remove` :169 |

## Этапы 9–10. Синхронизация
| Нужно | Где |
|---|---|
| Протокол и порядок работы | ПК `docs/SYNC.md`, раздел 10; примеры — `docs/sync-vectors.json` |
| Ключ, MBS1, хеш | ПК `Core/Sync/SyncCrypto.cs` :22, :28, :42, :58 |
| Подпись S3 | ПК `Core/Sync/S3Client.cs` `Build` :141 |
| diff и merge | ПК `Core/Sync/SyncState.cs`: `Diff` :73, `Merge` :115 |
| Проход | ПК `Core/Sync/SyncEngine.cs` `RunAsync` :109; хранилище в памяти — `Core/Sync/SyncSettings.cs` `MemoryStore` :80 |
| Записи профиля | ПК `Core/Sync/SyncProfile.cs`: `Capture` :52, `Apply` :124, `ApplyHistory` :190 |
| Связь с приложением, ритм, вопросы | ПК `SyncHub.cs`: `RunAsync` :124, `TestAsync` :163, `MeasureAsync` :178, `SyncHost` :285, `ConfirmMassDeleteAsync` :694 |
| Экран | ПК `SettingsPage.Sync.cs` |

## Этапы 11–12. Расширения
| Нужно | Где |
|---|---|
| CRX, id, manifest | ПК `Core/Extensions/ExtensionPackage.cs`: `IdFromKey` :32, `ParseCrx` :50, `ExtractZip` :110, `ManifestInfo` :412 |
| Библиотека, скачивание из магазина | ПК `Core/Extensions/ExtensionLibrary.cs`: `InstallCrx` :160, `DownloadCrxAsync` :285 |
| Данные расширения (LevelDB) | ПК `Core/Extensions/ExtensionLibrary.cs`: `PackData` :424, `StagePackedData` :450 (читателя LevelDB там нет, на Android писать свой) |
| Подмена `chrome.*` | ПК `Core/Extensions/Bridge/shim.js`, `bridge.js`; ответы программы — `ExtensionRuntime.cs` `HandleAsync` :499 |
| Права по-русски | ПК `Core/Extensions/PermissionText.cs` :10 |
