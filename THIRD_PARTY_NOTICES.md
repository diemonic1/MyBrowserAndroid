# Сторонний код

| Что | Лицензия | Где используется |
|---|---|---|
| AndroidX (`compose`, `material3`, `activity`, `webkit` 1.18.0) | Apache-2.0 | всё приложение |
| Kotlin, kotlinx.coroutines | Apache-2.0 | всё приложение |
| DuckDuckGo for Android (`github.com/duckduckgo/Android`), модуль `user-agent-impl` | Apache-2.0 | способ представляться сайтам: `web/BrowserIdentity.kt` |
| VideoPlayer_Android (свой проект) | — | тема, меню, окна, хранилище |
| Lucide 1.70.0 | ISC | значки: `ui/Lucide.kt` |
| DM Sans, DM Mono | OFL-1.1 (`licenses/`) | шрифты |
| Special Sans (Commercial Type), только цифры | **коммерческая**: в файле указано «только для веб-страниц» | часы: `res/font/clock_digits.ttf`; по просьбе пользователя, для личного использования |
| Open-Meteo.com, данные о погоде | CC BY 4.0, API — для некоммерческого использования | `web/OpenMeteo.kt`; ссылка — в настройках «Погода» |
| GeoNames, список городов (через Open-Meteo) | CC BY 4.0 | поиск города |
| JUnit 4, org.json | EPL-1.0, Public Domain | только тесты |
