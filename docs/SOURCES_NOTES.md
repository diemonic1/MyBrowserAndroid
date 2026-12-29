# Where the needed things are in the models (by stages)

Verified 23.12.2026. Line numbers may shift: search by name. `PC` = `../MyBrowserWindows`,
`VP` = `S:\Programs\MyPrograms\Video\VideoPlayer_Android\app\src\main\java\com\lokal\video`. The models are read-only.

## Stage 1. Skeleton
| Needed | Where |
|---|---|
| Theme, DM Sans/Mono fonts, text styles | VP `ui/Theme.kt` (`Lk` :18, `sansStyle` :65), fonts — `res/font` |
| lucide icons | VP `ui/Lucide.kt` :29, generator — `tools/lucide2kt.mjs` in the video player root |
| Buttons, switch, choice, `toast` | VP `ui/Components.kt`: `IconBtn` :49, `PillButton` :62, `SwitchRow` :118, `ChoiceRow` :136, `toast` :168 |
| Menu (bottom sheet) | VP `ui/Menu.kt`: `MenuAction` :33, `MenuSpec` :36, `ContextSheet` :40 |
| Question window, input field | VP `ui/VideoDialogs.kt`: `ConfirmDialog` :50, `LkTextField` :65 |
| Transitions and saved stack | VP `ui/Nav.kt` (`Nav` :60), shell — `ui/App.kt` (`App` :59) |
| Settings in SharedPreferences | VP `data/Prefs.kt` :16 |
| JSON: atomic write, copy of a broken file, versions | VP `data/JsonStore.kt` :16; deferred write — `data/AppData.kt` `DebouncedWriter` :48; PC `src/Core/ProfileFiles.cs` `JsonFiles` :62 |
| Profile files (plain and encrypted behind one interface) | PC `src/Core/ProfileFiles.cs`: `ProfileFiles` :13, `FolderFiles` :170, `VaultFiles` :240 |
| Models | PC `src/Core/Bookmarks.cs` :12, `src/Core/BrowsingHistory.cs` :7, `src/Core/Profiles.cs` :12–72, `src/Core/Models.cs` `UiSettings` :317; record fields — `docs/SYNC.md` 5.1–5.4 |
| BugSnag | PC `src/Core/ErrorReports.cs`: `Allow` :38, `Forbid` :56, `Report` :89, `Clean` :250; key — `src/Core/ErrorReportsKey.cs`; consent question — `src/Dialogs/ErrorConsent.cs`; description — `docs/ARCHITECTURE.md`, "Error reports" |

## Stage 2. Tabs and page
| Needed | Where |
|---|---|
| Short address | PC `src/MainWindow.xaml.cs` `Short` :1119 |
| "Address or search", search engine address | PC `src/Core/Models.cs` `UrlUtil` :765: `TryNormalizeSite` :820, `NormalizeAddress` :873, `SearchUrl` :880 |
| Suggestions | PC `src/MainWindow/MainWindow.Suggest.cs`: bookmarks `MatchBookmarks` :144, `BookmarkScore` :157; Google and Yandex addresses — `FetchSuggestionsAsync` :206 |
| Wrong keyboard layout | PC `src/Core/KeyboardLayout.cs` :7 |
| History record | PC `src/Core/BrowsingHistory.cs`: `Record` :89, `UpdateTitle` :111 |
| Saving tabs | PC `src/Core/Profiles.cs`: `TabState` :42 |
| Model for "pull down" | VP `ui/LibraryParts.kt` `PullToRescan` :83 (look only; the signal — `docs/agents/WEBVIEW.md`) |

## Stage 3. Home screen
| Needed | Where |
|---|---|
| Site icon from the root | PC `src/Icons/IconFetch.cs`: `FetchBestAsync` :29, `DeclaredFromHtmlAsync` :61 |
| Do not request local networks | PC `src/Core/Models.cs`: `IsLocalNetwork` :780, `IsLocalAddress` :792; `docs/SYNC.md` 5.2 |
| Dragging list rows | VP `ui/Settings.kt` `ReorderableFolders` :189 |

## Stage 4. Tabs screen
Nothing ready. Pictures in memory and on disk — VP `data/Thumbs.kt` :16. Page snapshot — `docs/agents/WEBVIEW.md`.

## Stage 5. Files, downloads, links
| Needed | Where |
|---|---|
| Download queue (logic) | VP `data/DownloadManager.kt`: `enqueue` :221, `cancel` :506, `retry` :556 (throw out everything about yt-dlp) |
| Service and notification | VP `data/DownloadService.kt` :44, `build` :150 |
| Downloads screen | VP `ui/DownloadsScreen.kt`: `DownloadsScreen` :197, `DownloadRow` :238, `formatBytes` :77 |
| `alert`/`confirm`/`prompt` | PC `src/Pages/ScriptDialogs.cs` :18, :61 |
| A file from another app | VP `data/OpenedFile.kt` :18 |

## Stage 6. History and bookmarks
| Needed | Where |
|---|---|
| Bookmark tree | PC `src/Core/Bookmarks.cs`: `BookmarkStore` :34, `FindByUrl` :105, `Remove` :203, `Move` :210, `Key` :131 |
| History by days, search | PC `src/Core/BrowsingHistory.cs` `DayText` :198; `src/MainWindow/HistoryPanel.cs`: `Matches` :242, `Fill` :252, lazy loading `More` :282 |
| Search screen | VP `ui/SearchScreen.kt` :54 |

## Stage 7. Menu, photo, translation, settings
| Needed | Where |
|---|---|
| Translation | PC `src/Core/Translation/`: `page-translate.js`, `PageTranslator.cs` (`GoogleTranslator` :25, `Encode` :82, `Decode` :98), `PageLanguage.cs`; link with the page — `src/Pages/PageTranslation.cs` (`Translate` :122, `ShowOriginal` :186) |
| Search by photo | PC `src/MainWindow/MainWindow.ImageSearch.cs`: Lens address :28, form fields :137, shrinking to 1600 — `ScaledPngAsync` :185. How to send from WebView — `docs/agents/WEBVIEW.md` |
| Settings: list and pages | VP `ui/Settings.kt`: `SettingsScreen` :95, `SettingsMenu` :114; "Cache and data" — `ui/DataSettings.kt` :62 |

## Stage 8. Profiles
| Needed | Where |
|---|---|
| Keys and MBV1 | PC `src/Core/ProfileVault.cs`: `Create` :34, `Rewrap` :44, `Unlock` :62, `SealBytes` :109, `OpenBytes` :120, `EncryptStream` :417, `DecryptStream` :497; `docs/SYNC.md` 3.4, Java traps — 3.5 |
| Interrupted encryption | PC `src/Core/ProfileVault.cs` `SealFolder` :138, `Verify` :216; `ProfileSealing.cs`; `src/Core/ProfileRecovery.cs` |
| Password windows, order of actions | PC `src/Dialogs/DialogHost.Password.cs`: `AskPassword` :13, `AskNewPassword` :16; `src/Profiles/ProfilePasswords.cs`: `Set` :14, `Change` :142, `Remove` :169 |

## Stages 9–10. Sync
| Needed | Where |
|---|---|
| Protocol and order of work | PC `docs/SYNC.md`, section 10; examples — `docs/sync-vectors.json` |
| Key, MBS1, hash | PC `src/Core/Sync/SyncCrypto.cs` :22, :28, :42, :58 |
| S3 signature | PC `src/Core/Sync/S3Client.cs` `Build` :141 |
| diff and merge | PC `src/Core/Sync/SyncState.cs`: `Diff` :73, `Merge` :115 |
| A pass | PC `src/Core/Sync/SyncEngine.cs` `RunAsync` :109; in-memory storage — `src/Core/Sync/SyncSettings.cs` `MemoryStore` :80 |
| Profile records | PC `src/Core/Sync/SyncProfile.cs`: `Capture` :52, `Apply` :124, `ApplyHistory` :190 |
| Link with the app, rhythm, questions | PC `src/Profiles/SyncHub.cs`: `RunAsync` :124, `TestAsync` :163, `MeasureAsync` :178, `SyncHost` :285, `ConfirmMassDeleteAsync` :694 |
| Screen | PC `src/Settings/SettingsPage.Sync.cs` |

## Stages 11–12. Extensions
| Needed | Where |
|---|---|
| CRX, id, manifest | PC `src/Core/Extensions/ExtensionPackage.cs`: `IdFromKey` :32, `ParseCrx` :50, `ExtractZip` :110, `ManifestInfo` :412 |
| Library, downloading from the store | PC `src/Core/Extensions/ExtensionLibrary.cs`: `InstallCrx` :160, `DownloadCrxAsync` :285 |
| Extension data (LevelDB) | PC `src/Core/Extensions/ExtensionLibrary.cs`: `PackData` :424, `StagePackedData` :450 (there is no LevelDB reader there, write your own on Android) |
| Substituting `chrome.*` | PC `src/Core/Extensions/Bridge/shim.js`, `bridge.js`; the program's answers — `src/Extensions/ExtensionRuntime.cs` `HandleAsync` :499 |
| Permissions in Russian | PC `src/Core/Extensions/PermissionText.cs` :10 |
