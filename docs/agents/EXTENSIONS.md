# Расширения

В WebView расширений нет: всё ниже сделано приложением. Блокировки запросов (`declarativeNetRequest`) пока нет — этап 12.

## Устройство (`ext/`)
| Файл | Что |
|---|---|
| `CrxFile`, `ExtPackage`, `ExtManifest`, `MatchPattern`, `PermissionText` | пакет, id, пути, manifest, `matches`, права по-русски |
| `WebStore`, `ExtensionLibrary` | скачивание из магазина; пакеты телефона и общий список `ext/<id>` |
| `ExtStorage`, `LevelDb` | `chrome.storage` профиля; чтение данных с ПК (`x-…`) |
| `Extensions` | всё вместе: профиль, установка, вкл/выкл, обновление, вкладки, будильники |
| `RunningExtension` | включённое расширение: скрипты, фон, данные в памяти |
| `PageExtensions` | расширения на странице сайта: миры, скрипты, фреймы |
| `ExtRouter`, `ExtApi`, `ExtFetch`, `ExtFiles` | сообщения и порты; ответы на `chrome.*`; запросы; файлы по адресам |
| `ExtWeb` | страницы самого расширения: фон, окно, настройки |
| `assets/ext/chrome.js` | сам `chrome.*`, один файл для всех трёх мест |

Экраны — `ui/ExtensionsScreen.kt`, `ui/ExtensionWindow.kt`.

- Пакет — zip в `files/data/extensions/`, на диск не распаковывается. Файлы отдаются по `https://<id>.mb-ext.invalid/…` (`shouldInterceptRequest`).
- Скрипты сайта — `addJavaScriptOnEvent` в отдельном мире расширения (`getExecutionWorld`). `document_start` и `document_end` вставляет движок, `document_idle` — приложение.
  Старый WebView без миров — расширения не работают вовсе.
- Фон (service worker или страница) — скрытый WebView, заводится по надобности. Будильники — только пока браузер на экране.
- Включено или нет и данные — в файлах профиля: `extensions.json`, `ext/<id>/…`. У профиля с паролем они в `data.vault`.
- Из облака ничего само не ставится и не включается (решение 23): только список «С других устройств» с кнопкой. Данные `x-…` берутся один раз, до первого запуска; профилю с паролем не приходят.
- `<style>`, который расширение добавило на страницу с запретом в CSP, `chrome.js` применяет через `adoptedStyleSheets`. Скрипт, вставленный в саму страницу, CSP не обходит.

## Что есть из `chrome.*`
- Есть: `storage` (local, sync, session, onChanged), `runtime` (сообщения, порты, getURL, onInstalled, onStartup, openOptionsPage), `tabs`, `action`, `alarms`, `scripting`
  (executeScript, insertCSS, registerContentScripts), `i18n`, `permissions.contains`, `fetch` к своим `host_permissions`.
- Для вида, ничего не делают: `contextMenus`, `notifications`, `commands`. Окно одно, `windows` отвечает за него.
- Нет: `declarativeNetRequest`, `webRequest`, `cookies`, `debugger`, `offscreen`, `sidePanel`, `identity`, `userScripts`.
- `storage.sync` живёт только на телефоне.

## Безопасность — не ослаблять
- CRX: проверяются все подписи, нужна подпись магазина, id выводится из ключа и должен совпасть. Свой пакет из облака — id из ключа и хеш zip.
- Мост есть только в мире расширения и на его страницах. Скрипту на сайте доступны лишь `FOR_CONTENT` в `ExtApi`: сообщения и storage.
- Каждое расширение — свой мир, свой порт, свой `ExtRouter` и `ExtStorage`. `MatchPattern` не пускает `*` на `*.invalid`, `PageExtensions` не принимает фреймы с этих адресов:
  иначе одно расширение попадёт на страницы другого.
- Сайт получает только `web_accessible_resources`. Пути — через `PackagePath`: `..` за корень — отказ. Размеры и число файлов ограничены (`ExtPackage`).
- `ExtFetch`: каждый адрес, и после перенаправления, — по `host_permissions`; местная сеть — только если хост назван в manifest прямо.
- `executeScript` и `insertCSS`: чужой фрейм — только с правом на его сайт.
- Закрытие профиля: `Extensions.close()` всё останавливает и забывает.

## Ограничения
- Ответы частей расширения друг другу передаются текстом (`JsonText.quote`): сырой JSON ломал `sendMessage` (так не работали курсы Steam).
- `localStorage` и IndexedDB страниц расширения лежат в WebView и у профиля с паролем не шифруются.
- Файл из окна расширения не скачать (экспорт настроек). Страница расширения внутри сайта (iframe) — без `chrome`.
- `sender.url` не меняется после `history.pushState`. После удаления остаётся пустая папка `ext/<id>`.
- `ExtFetch` узнаёт адрес сервера отдельно от соединения: подмена DNS между ними теоретически возможна.
- `LevelDb` проверен только на файлах, собранных по описанию формата, не на базе с ПК.

## Проверка
`tools/ext_check/`: `server.py` — страницы (порт 8770, `adb reverse`), `server.py build` — тестовые расширения А (всё сразу) и Б (сосед, который пробует залезть в чужое).
Страница `/a` печатает, до чего дотянулась; отчёты — `.cache/ext/pages.log`. В поддельное облако их кладёт `peer ext-own` (`SyncPeer.kt`).
