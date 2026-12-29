# Third-party code

| What | License | Where used |
|---|---|---|
| AndroidX (`compose`, `material3`, `activity`, `webkit` 1.18.0) | Apache-2.0 | the whole app |
| Kotlin, kotlinx.coroutines | Apache-2.0 | the whole app |
| DuckDuckGo for Android (`github.com/duckduckgo/Android`), module `user-agent-impl` | Apache-2.0 | the way of presenting ourselves to sites: `web/BrowserIdentity.kt` |
| VideoPlayer_Android (own project) | — | theme, menus, windows, storage |
| Lucide 1.70.0 | ISC | icons: `ui/Lucide.kt` |
| DM Sans, DM Mono | OFL-1.1 (`licenses/`) | fonts |
| Special Sans Digits, only digits and the colon | the file states no license; the user provided the file | clock: `res/font/clock_digits.ttf`; at the user's request, for personal use |
| Open-Meteo.com, weather data | CC BY 4.0, API — for non-commercial use | `web/OpenMeteo.kt`; the link is in the "Weather" settings |
| GeoNames, list of cities (through Open-Meteo) | CC BY 4.0 | city search |
| JUnit 4, org.json | EPL-1.0, Public Domain | tests only |
