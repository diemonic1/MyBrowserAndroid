# MyBrowser для Android

Браузер для телефона — пара к MyBrowser для Windows (`../MyBrowserWindows`). Kotlin, Jetpack Compose, страницы показывает системный Android WebView. Android 8.0 и новее.

Умеет: вкладки со снимками, главный экран с кнопками сайтов, история и закладки, загрузки, поиск по фото и голосом, перевод страниц, версия для ПК, профили (в том числе с паролем),
синхронизация с ПК через своё S3-хранилище, расширения из Chrome Web Store (проверены Steam Currency Converter, uBlock Origin Lite, AdBlock).

## Сборка
Нужен Unity 6000.0.70f1 с модулем Android: из него берутся JDK, SDK и Gradle. Скопировать `local.env.example` в `local.env`, вписать путь, затем:

```
gradlew.bat testDebugUnitTest
gradlew.bat installDebug
```

Всё скачанное и кеши остаются в `.cache/`. APK — `app/build/outputs/apk/debug/`.

## Где что
- `CLAUDE.md` — правила и структура кода, `docs/agents/` — устройство по темам.
- `docs/checks/ACCEPTANCE.md` — что проверить руками.
- `PROGRESS.md` — что сделано, известные проблемы, вопросы; `docs/PLAN.md` — план.
- `THIRD_PARTY_NOTICES.md` — чужой код.
