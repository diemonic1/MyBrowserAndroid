# MyBrowser для Android

Браузер для телефона — пара к MyBrowser для Windows (`../MyBrowserWindows`). Kotlin, Jetpack Compose, страницы показывает системный Android WebView. Android 8.0 и новее.

Умеет: вкладки со снимками, главный экран с кнопками сайтов, история и закладки, загрузки, поиск по фото и голосом, перевод страниц, версия для ПК, профили (в том числе с паролем),
синхронизация с ПК через своё S3-хранилище, расширения из Chrome Web Store (проверены Steam Currency Converter, uBlock Origin Lite, AdBlock).

## Сборка
Нужны Android SDK и любая Java в `JAVA_HOME` или `PATH`. Проще всего поставить Android Studio и открыть в ней папку проекта.

Из командной строки: путь к SDK — в `local.properties` (`sdk.dir=C:/Users/<имя>/AppData/Local/Android/Sdk`) или в переменной
`ANDROID_HOME`. Нужны платформа 36 и build-tools 36.0.0. Gradle 8.13, JDK 17 и библиотеки `gradlew` скачает сам, недостающие части SDK — тоже, если приняты
лицензии (`sdkmanager --licenses` или SDK Manager в Android Studio).

```
gradlew.bat testDebugUnitTest      # тесты на JVM
gradlew.bat assembleDebug          # app/build/outputs/apk/debug/MyBrowser_v1.0.<build>.apk
gradlew.bat installDebug           # на подключённый телефон
```

На Mac и Linux — `./gradlew`. Номер сборки (`build-number.json`) растёт при каждой сборке APK. Готовые APK — в Releases.

**Подпись.** Без настройки берётся обычный отладочный ключ. Чтобы подписывать своим, скопируйте `keystore.properties.example`
в `keystore.properties` (в git он не попадает). APK с другим ключом не встанет поверх уже установленного приложения.

## Где что
- `CLAUDE.md` — правила и структура кода, `docs/agents/` — устройство по темам.
- `docs/checks/ACCEPTANCE.md` — что проверить руками.
- `docs/SPEC.md` — каким должен быть браузер: требования, решения, открытые вопросы.
- `THIRD_PARTY_NOTICES.md` — чужой код.
