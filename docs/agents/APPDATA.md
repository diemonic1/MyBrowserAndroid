# Где лежат данные

Папка `files/data/` приложения. Из резервной копии Android и переноса на новый телефон исключено всё
(`res/xml/data_extraction_rules.xml`, `allowBackup=false`): данные переносит синхронизация.

| Файл | Что | Код |
|---|---|---|
| `settings.json` | настройки, общие для профилей; имена и значения — как в `UiSettings` ПК; `Language` — язык программы, только этого телефона | `data/Settings.kt` |
| `profiles.json` | список профилей; `default` есть всегда, первый, без пароля. `Last` — открыть при запуске, `Deleted` — удалить профили WebView, `Folders` — где лежат сессии инкогнито (`INCOGNITO.md`) | `data/Profiles.kt` |
| `profiles/<id>/tabs.json` | открытые вкладки; `Desktop` — версия для ПК, `Saved` — открыта сохранённая страница, `Opener` — вкладка, со ссылки которой открыта; только этот телефон | `data/Tabs.kt` |
| `profiles/<id>/bookmarks.json` | закладки: записи `bm/` и порядок `bmo/` раздельно, как в `SYNC.md` | `data/Bookmarks.kt`, `BOOKMARKS.md` |
| `profiles/<id>/history.json` | история, до 5000, новые первыми | `data/History.kt` |
| `profiles/<id>/tab-state/<вкладка>` | история «Назад» вкладки (`web/PageState.kt`); удаляется вместе с вкладкой |
| `profiles/<id>/tab-shots/<вкладка>` | снимок страницы для карточки, WebP; удаляется вместе с вкладкой | `web/Snapshots.kt` |
| `profiles/<id>/home.json` | кнопки главного экрана, только этот телефон | `data/Home.kt` |
| `profiles/<id>/site-access.json` | ответы сайтам: камера, микрофон, место | `data/SiteAnswers.kt` |
| `profiles/<id>/downloads.json` | список загрузок, до 500 (сами файлы — в общей папке «Загрузки») | `data/Download.kt` |
| `profiles/<id>/saved-pages.json` | сохранённые страницы и ключи их файлов, только этот телефон | `data/SavedPages.kt`, `SAVED_PAGES.md` |
| `saved/<id профиля>/<страница>/` | файлы сохранённых страниц, зашифрованы; в хранилище профиля не помещаются | `data/SealedFolder.kt` |
| `profiles/<id>/recent-pages.json`, `recent/<id профиля>/<страница>/` | копии открытых страниц для чтения без сети, так же зашифрованы; до 300 МБ и 30 дней | `SAVED_PAGES.md` |
| `profiles/<id>/bookmark-icons/` | значки закладок с ПК | `web/BookmarkIcons.kt` |
| `profiles/<id>/tab-icons/`, `icon-misses.json` | значки сайтов; у кого не нашлось | `web/SiteIcons.kt` |
| `profiles/<id>/extensions.json`, `ext/<id>/` | что включено; данные расширений | `EXTENSIONS.md` |
| `extensions/` | пакеты расширений и общий список, на весь телефон | `EXTENSIONS.md` |
| `profiles/<id>/avatar.png` | аватарка, 128×128, открыта всегда | `ui/Avatars.kt` |
| `profiles/<id>/data.vault` | профиль с паролем: всё, что выше, кроме аватарки, одним зашифрованным файлом | `PROFILES.md` |
| `profiles/<id>/sync-p.json`, `sync-h.json` | состояние синхронизации: профиль, история | `SYNC.md` |
| `sync/` | подключение (`settings.json`, секреты зашифрованы), состояние общего раздела; не для профиля | `SYNC.md` |
| `weather.json` | последняя погода и её город, только этот телефон | `web/WeatherNow.kt`, `WEATHER.md` |
| `background-<время>.webp` | свой фон главного экрана (имя — в `settings.json`) | `ui/Backgrounds.kt` |

Вне `data/`: `files/error-reports/` — неотправленные отчёты об ошибках (`ERRORS.md`).

## Правила
- Читать и писать только через `JsonStore` поверх `ProfileFiles`. Профиль с паролем — другая реализация
  `ProfileFiles` (`VaultFiles`), код выше неё не меняется.
- Запись атомарная: `<имя>.tmp` → переименование. Файл испорчен или новее нас → копия `<имя>.broken-<время>`, начинаем с пустого.
- Файл, который синхронизируется, испорчен → `onBroken` стирает и состояние синхронизации, иначе пустой список значил бы «всё удалено».
- Правка пользователя зовёт `AppData.onEdit`, пришедшее из облака — нет (`AppData.sync…`).
- Поменялся формат — поднять `version` у `JsonStore` и дописать `migrate`.
- Id профиля и пути файлов могут прийти из облака: проверки — `ProfileInfo.isValidId`, `FolderFiles.isSafePath`.
- Значения записей хранятся с теми же полями, что в `SYNC.md` (`t`, `u`, `p`…), чтобы синхронизации не пришлось их переводить.
  Незнакомые поля хранит состояние синхронизации (`SYNC.md`).
- `AppData` — состояние для экранов, менять только с главного потока. Вкладки, кнопки, закладки и история пишутся с задержкой (`DelayedSave`, 1, 1, 0,5 и 10 с)
  одним потоком и сразу — при уходе приложения в фон (`AppData.flush`).
