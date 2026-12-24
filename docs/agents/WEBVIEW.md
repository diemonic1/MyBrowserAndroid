# WebView: что проверено на телефоне (этап 0, 23.12.2026)

Samsung SM-S9210, Android 17 (API 37), WebView 159.0.8154.107, `androidx.webkit` 1.18.0. На других версиях каждую
возможность проверять через `WebViewFeature.isFeatureSupported`. `CONFIGURE_PARTITIONED_COOKIES` и прочие
`STARTUP_FEATURE_*` проверяются только `isStartupFeatureSupported`: обычная проверка отвечает «нет».

## Как браузер представляется (`web/BrowserIdentity.kt`)
- Строка `User-Agent` и марки Client Hints меняются, `navigator.userAgentData` тоже.
- `REQUESTED_WITH_HEADER_ALLOW_LIST` в WebView 159 **не поддерживается**, и имя пакета уходит с каждым запросом. Обход:
  `Profile.addCustomHeader(CustomHeader("X-Requested-With", "MyBrowser", setOf("*")))` — заголовок уходит с нашим именем у страниц, фреймов,
  fetch и service worker. **Пустым его слать нельзя:** защита `id.sber.ru` отвечает заглушкой «не установлены сертификаты» (в коде `waf`, `user_blocked`), сертификаты ни при чём. Заголовок свой у каждого профиля: ставить каждому до первой загрузки.
- **Не лечится:** запросы, которые делает сам service worker, идут со стандартной строкой WebView (`wv`, модель телефона).
  `CustomHeader("User-Agent", …)` принимается, но на них не действует.

## Профили
- Cookie и `localStorage` не смешиваются, у профиля по умолчанию своё хранилище. `setProfile` — сразу после создания WebView.
- `deleteProfile` в процессе, где профиль уже открывали, бросает `IllegalStateException`, даже после `destroy()` и сборки мусора.
  После перезапуска приложения удаляется. Значит: пометить «удалить» и удалить при следующем запуске до создания WebView,
  а id удалённого профиля не использовать повторно. Сделано — `PROFILES.md`.

## Скрипты
- `addJavaScriptOnEvent` + `getExecutionWorld(web, имя)`: миры не видят переменных страницы и друг друга, DOM общий.
  Работает во фреймах (и с другого сайта), на `about:blank` и на странице с CSP `script-src 'none'`. `eval` в изолированном мире CSP не запрещает.
- `DOCUMENT_START` — `readyState=loading`, до скриптов страницы; `DOCUMENT_END` — `interactive`.
- Сообщения: `addWebMessageListener(…, world, …)`. Объект виден только в своём мире, странице не виден. Приходят адрес
  фрейма и `isMainFrame`; ответ — `replyProxy.postMessage`, код в том же фрейме и мире — `replyProxy.executeJavaScript`.
- Основной мир — `JavaScriptExecutionWorld.PAGE_WORLD_NAME`; его объект **виден странице**, мост расширений туда не ставить.
- 10 миров по скрипту в 1 МБ: регистрация 82 мс, пустая страница открылась за 74 мс.

## `shouldInterceptRequest`
- **POST — не `ping`.** YouTube берёт поток видео через POST к `googlevideo.com`, а в EasyPrivacy есть правило «все сторонние `ping`»: пока каждый POST считался и пингом, видео не шло ни одно.
  Пинг — только `Content-Type: text/ping` или заголовок `Ping-To`.
- Видны страница, фреймы, css, js, картинки, fetch, XHR, `sendBeacon`, favicon. Вызов из фонового потока.
- Есть `Referer` (с чужого сайта — только корень), `Accept`, `Client Hints`, свои заголовки страницы. `Origin` — только у POST и запросов на чужой сайт.
- **Нет `Sec-Fetch-*`**, хотя серверу они уходят. Тип запроса выводить: `isForMainFrame`; `Accept` с `text/html` — фрейм, `text/css` — стиль,
  `image/…` — картинка; у скрипта, fetch и XHR `Accept` одинаковый (`*/*`) — различать по адресу, для правил считать неоднозначным.
- Не видны WebSocket и тело POST. Блокировка — свой ответ 403 с пустым телом (проверено на css).
- Service worker — отдельно: `profile.serviceWorkerController.setServiceWorkerClient`, у каждого профиля свой.
- Ответы на `Range`, сохранённые страницы и видео в маленьком окне — `SAVED_PAGES.md`.

## Нижняя панель
- **Панель выталкивает страницу** (решение пользователя 24.12.2026): высота WebView меняется вместе с панелью, прижатая к низу полоса сайта всегда видна.
  Цена — блоки высотой `50vh` при этом сдвигаются (684 → 796 px высоты окна). Раньше панель лежала поверх, а отступ шёл через insets: так нижние кнопки сайтов были закрыты.
- Движок рисует прибавку высоты с опозданием. Поэтому, когда панель уходит, страница растёт сразу, а панель — на `PAGE_FIRST_MS` позже (`PageScreen.kt`): иначе между ними видна пустая полоса.
- Высота читается только в `layout {}`: во время движения ничего не перестраивается.
- Прокрутка страницы — `onScrollChanged`. Прокрутка внутри блока туда не приходит: скрипт в своём мире слушает `scroll` с `capture: true`.
- Клавиатура: окно страницы не меняется, сужается `visualViewport` (796 → 470), поле само прокручивается в видимую часть. Панель прятать при `ime > 0`.

## Обновление потягиванием
- Сигнал — переопределённый `WebView.overScrollBy` с `scrollY + deltaY < 0`: движок зовёт его, только когда жест никто не забрал.
  `isTouchEvent` всегда `false` (сигнал приходит уже после касания): палец отслеживать самим (`BrowserWebView`).
  `deltaY` приходит умноженным на плотность экрана **второй раз** — делить на `density`. Порог — около 90 dp.
- Проверено: срабатывает вверху страницы и вверху внутренней ленты; молчит в середине ленты, на карте (`touch-action: none`,
  `preventDefault`, Яндекс Карты). `overscroll-behavior: contain` не отменяет сигнал — читать стиль у `html` и `body` и не обновлять.

## Снимок страницы
- `PixelCopy` области WebView, сразу в 540 px по ширине: 9–13 мс (первый раз до 36), картинка точная. Нужна видимая страница;
  в снимок попадает наша панель — низ карточки обрезать.
- `WebView.draw(Canvas)`: 3–30 мс, панель не попадает, но часть слоёв искажается (сплющенные подписи на yandex.ru). Только запасной способ.
- WebP 80: 10–85 КБ, сжатие 28–53 мс — в фоне.

## Поиск по фото
- **Google:** `loadDataWithBaseURL("https://lens.google.com/", …)` с формой `encoded_image` + `processed_image_dimensions`; файл кладётся
  скриптом через `DataTransfer`, форма отправляется сама. Открываются результаты.
- **Яндекс:** открыть `https://yandex.ru/images/`, дождаться `input[type=file]`, положить файл через `DataTransfer`, послать `input` и `change`.
  Второй способ (с этапа 7 — основной) — событие `new ClipboardEvent('paste', {clipboardData})` на `body`; тоже работает. Прямая отправка формы (`upfile`) **не** работает.

## Масштаб и перезагрузка
- `reload()` возвращает прежние масштаб и место, `loadUrl` того же адреса — нет, и записи в «Назад» не добавляет (подробно — `PAGE_MENU.md`).
- `replyProxy.executeJavaScript` и `postMessage` могут прийти не по порядку: дождаться ответа первого.

## Прочее
- `http://` в WebView открывается только с `usesCleartextTraffic="true"` в манифесте.
- Порядок при ошибке сети: `onReceivedError` раньше `doUpdateVisitedHistory`; служебная страница ошибки присылает свой заголовок — не брать.
- В `onclick="open(…)"` и `onclick="close()"` вызываются методы `document`, а не `window`: в тестовых страницах писать `window.open`.
- `intent://` приходит сам, без нажатия (Яндекс Карты): не пустить в `shouldOverrideUrlLoading`, иначе вместо сайта страница ошибки.
- `window.open` — `onCreateWindow`; окно «Войти через Google» с Figma открывается.
- `Notification` и `PublicKeyCredential` на страницах нет (второе включается `setWebAuthenticationSupport`, не пробовали).
- `blob:` из изолированного мира читается обычным `fetch`, но при строгом CSP (`connect-src`) нельзя и ему. Обход — `web/PageFiles.kt`.
- `onShowCustomView` приходит раньше, чем `document.fullscreenElement`: размер видео спрашивать с повторами.
- Без `getDefaultVideoPoster` на месте видео — серая растянутая картинка движка.
- Выбор картинки через `GET_CONTENT` Android подменяет галереей, где нет «Файлов», — `OPEN_DOCUMENT`.
- Геолокация выключена в телефоне — `getCurrentPosition` не отвечает никогда, отказывать самим.
- Автозаполнение работает только в той Activity, в которой WebView создан: `MutableContextWrapper` не помогает, страницу загружать заново.
- Старая Activity останавливается **позже**, чем запускается новая: общий `onPause()` из неё гасит уже новую страницу (чёрный экран) — `Browser.isIn`.
- Что видит служба автозаполнения: `adb shell dumpsys autofill`, затем `logcat -s AssistStructure` — там `Web domain` и поля.
