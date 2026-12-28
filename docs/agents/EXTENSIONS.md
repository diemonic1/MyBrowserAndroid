# Расширения

В WebView расширений нет: всё ниже сделано приложением.

## Устройство (`ext/`)
| Файл | Что |
|---|---|
| `CrxFile`, `ExtPackage`, `ExtManifest`, `MatchPattern`, `PermissionText` | пакет, id, пути, manifest, `matches`, права словами; тексты — на языке программы, если он есть у расширения |
| `WebStore`, `ExtensionLibrary` | скачивание из магазина; пакеты телефона и общий список `ext/<id>` |
| `ExtStorage`, `LevelDb` | `chrome.storage` профиля; чтение данных с ПК (`x-…`) |
| `Extensions` | всё вместе: профиль, установка, вкл/выкл, обновление, вкладки, будильники |
| `RunningExtension` | включённое расширение: скрипты, фон, данные в памяти |
| `PageExtensions` | расширения на странице сайта: миры, скрипты, фреймы |
| `ExtRouter`, `ExtApi`, `ExtFetch`, `ExtFiles` | сообщения и порты; ответы на `chrome.*`; запросы; файлы по адресам |
| `NetRequest`, `RuleIndex`, `ExtRules` | правила `declarativeNetRequest`: запрос, указатель и сравнение, списки расширения |
| `SlimPackage` | что из пакета магазина хранить |
| `ExtWeb` | страницы самого расширения: фон, окно, настройки |
| `assets/ext/chrome.js` | сам `chrome.*`, один файл для всех трёх мест |

Экраны — `ui/ExtensionsScreen.kt`, `ui/ExtensionWindow.kt`.

- Пакет — zip в `files/data/extensions/`, на диск не распаковывается. Файлы отдаются по `https://<id>.mb-ext.invalid/…` (`shouldInterceptRequest`).
- Скрипты сайта — `addJavaScriptOnEvent` в отдельном мире расширения (`getExecutionWorld`). `document_start` и `document_end` вставляет движок, `document_idle` — приложение.
  Старый WebView без миров — расширения не работают вовсе.
- Фон (service worker или страница) — скрытый WebView, заводится по надобности. Будильники — только пока браузер на экране.
- Включено или нет и данные — в файлах профиля: `extensions.json`, `ext/<id>/…`. У профиля с паролем они в `data.vault`.
- В записи `ext/<id>` — ещё название `n` и значок `i` (png до 8 КБ): `Extensions.refresh` дописывает их для установленных здесь, если нет; чужие не меняет (`SharedExtension.describe`).
- Из облака ничего само не ставится и не включается (решение 23): только список «С других устройств» с кнопкой. Данные `x-…` берутся один раз, до первого запуска; профилю с паролем не приходят.
- `<style>`, который расширение добавило на страницу с запретом в CSP, `chrome.js` применяет через `adoptedStyleSheets`. Скрипт, вставленный в саму страницу, CSP не обходит.

## Блокировка запросов
`Extensions.intercept` ← `Page.shouldInterceptRequest` и service worker профиля. Поток движка, не главный. Любая ошибка — запрос проходит, один отчёт за запуск.

- **Указатель** — файл на каждый список, `cache/ext-rules/<пакет>/`, отображается в память. Нет или испорчен — строится из пакета; от удалённых и старых версий стирается.
  Правило лежит под одним редким словом шаблона, иначе под четвёркой букв, иначе под доменом, поэтому для адреса сравниваются единицы. Поменял формат — поменяй `MAGIC`.
- **Свои правила расширения**: динамические и включённые списки — `ext/<id>/rules.json` профиля, сессионные — только в памяти. Новая версия расширения — списки снова как в manifest.
- **Порядок**: больший приоритет; при равном allow → allowAllRequests → block → redirect. Из нескольких расширений: block, потом redirect.
- **Ответы**: block — 403 (у фрейма — пустая страница), сама страница — «Страница заблокирована»; redirect — файл из пакета или `data:`.
- **Тип запроса WebView не говорит.** `NetType.guess` судит по `Accept`, расширению файла, методу, `Range`, `Origin`. POST — это `xhr`, а не `ping`: иначе не работает YouTube (`WEBVIEW.md`). Не уверен — несколько типов, правило подходит, если подошёл любой.
- **Кто спрашивает** — `Origin` или `Referer`, без них — страница вкладки. Сайт с `no-referrer` во фрейме будет посчитан страницей вкладки.
- Граница сайта (`SiteDomain`) — короткий список вместо Public Suffix List: в редких зонах «свой» и «чужой» могут перепутаться.

| Замер (SM-S9210, `TestRulesActivity`) | uBlock Origin Lite | AdBlock |
|---|---|---|
| правил в списках по умолчанию | 18 893 | 67 131 |
| один запрос: середина / 99 % | 0,09 / 0,29 мс | 0,065 / 0,15 мс |
| первый запрос после запуска | 1,2 мс | 0,3 мс |
| подготовка указателя, один раз | 1,1 с | 2,6 с |
| указатель на диске | 5,2 МБ | 10,1 МБ |
| пакет на диске | 9,0 МБ | 24 МБ (целый — 80) |

В куче программы указатель места почти не занимает. Вся программа с открытыми вкладками и фоном расширения — 311 МБ с uBlock Origin Lite, 343–354 МБ с AdBlock (`dumpsys meminfo`, PSS); без расширений — 233 МБ с одной простой страницей (вкладки другие, поэтому сравнение грубое).

**WebView не даёт, такие правила пропускаются:** `modifyHeaders`, `upgradeScheme`, redirect на другой адрес (`transform`, `regexSubstitution`, `url` кроме `data:`), условия `responseHeaders`;
WebSocket и тело POST не видны. Поэтому uBlock Origin Lite не чистит адреса от меток и не показывает своё окно на опасных страницах (`strict-block`).

**Скрытие элементов** — сами расширения через `scripting`: uBlock Origin Lite — `registerContentScripts` (тысячи сайтов в `excludeMatches`, поэтому `*://*.site/*` сравниваются по хосту, а не
выражением), AdBlock — фон и `insertCSS`, для него есть `webNavigation`.

**AdBlock**: `SlimPackage` после проверки подписи выбрасывает карты исходников и списки чужих языков. Движок пишет о них в консоль «No subscription content file» — это только предупреждение.

## Что есть из `chrome.*`
- Есть: `storage` (local, sync, session, onChanged), `runtime` (сообщения, порты, getURL, onInstalled, onStartup, openOptionsPage), `tabs`, `action`, `alarms`, `scripting`
  (executeScript, insertCSS, registerContentScripts), `declarativeNetRequest`, `webNavigation` (onCommitted, onHistoryStateUpdated, onCompleted, getFrame, getAllFrames), `i18n`, `permissions.contains`, `fetch` к своим `host_permissions`.
- Для вида, ничего не делают: `contextMenus`, `notifications`, `commands`, `webRequest`, `idle`, `getMatchedRules` (поэтому счётчик AdBlock — 0). Окно одно, `windows` отвечает за него.
- Нет: `cookies`, `debugger`, `offscreen`, `sidePanel`, `identity`, `userScripts`.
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

- Расширение старого образца (manifest 2) не усыпляется, когда браузер ушёл в фон: его таймеры идут, пока Android не заморозит программу.

## Проверка
`ExtRulesTest.realPackages` гоняет настоящие пакеты, если они лежат в `.cache/ext/crx/<id>.crx`. Страницы видны через DevTools: `adb forward tcp:9333 localabstract:webview_devtools_remote_<pid>`.
`tools/ext_check/`: `server.py` — страницы (порт 8770, `adb reverse`), `server.py build` — тестовые расширения А (всё сразу) и Б (сосед, который пробует залезть в чужое).
Страница `/a` печатает, до чего дотянулась; отчёты — `.cache/ext/pages.log`. В поддельное облако их кладёт `peer ext-own` (`SyncPeer.kt`).
