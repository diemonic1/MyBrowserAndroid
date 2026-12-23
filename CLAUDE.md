# MyBrowser для Android — правила для агентов

Android-версия браузера с ПК (`../MyBrowserWindows`, WinUI 3 + WebView2): Kotlin + Jetpack Compose + системный
Android WebView. С пользователем общаться **по-русски**.

## Состояние
Пока только каркас: приложение открывает страницу Google в WebView; пробы WebView сделаны (`docs/agents/WEBVIEW.md`). Дальше — по этапам, контекст между ними очищается:

1. `PROGRESS.md` — какой этап следующий, заметки и проблемы.
2. `docs/PLAN.md` — разделы 0–2 и свой этап. Делать один этап, записать итог в `PROGRESS.md`, остановиться.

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
app/src/main/java/com/lokal/browser/MainActivity.kt   единственный экран: WebView, «Назад» по истории
app/src/main/java/com/lokal/browser/web/BrowserIdentity.kt  как браузер представляется сайтам (план, 1.14)
docs/agents/WEBVIEW.md                                что умеет WebView, числа и обходы — читать перед работой со страницами
docs/SOURCES_NOTES.md                                 где в образцах лежит нужное каждому этапу
tools/make_icon.py                                    иконка приложения из ../MyBrowserWindows/Assets/app.ico
```
