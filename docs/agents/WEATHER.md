# Weather

At the user's request (24.12.2026): under the date on the home screen — temperature and icon, a chosen city, °C or °F, a color or single-color icon. Off by default.

- **Source** — Open-Meteo (`web/OpenMeteo.kt`): no key, up to 10,000 requests a day, non-commercial use only. Asks for CC BY 4.0: a link to itself and to the license next
  to the data and a note on changes (rounding). All this is at the bottom of the "Weather" page; there is no link on the home screen itself, the user decided so.
- **City search** — `geocoding-api.open-meteo.com`, GeoNames data (CC BY). One letter is not searched, two — only the exact name, from three — by the start of the name. Nothing found — the answer has no `results`.
  There are no colloquial names: "Питер" (colloquial for St. Petersburg) gives villages, so the country and region are written under the name.
- **When we ask** — `WeatherNow.keep` works only while the weather is visible (`KeepWeather`: the home screen or the settings page): every 30 minutes, after a failure in a minute. The rules are `WeatherRhythm`.
  The last answer lies in `weather.json` to be shown at once after launch; older than 3 hours is not shown.
- **Settings** — `Weather*` in `settings.json`, the same for all profiles. All seven are synced between phones (the user's decision, 29.12.2026) as `ui/Weather…` records, details in `SYNC.md`; the PC only keeps and passes them on, its tablo has its own weather settings.
  What was received (`weather.json`) is not synced: each phone asks for itself. The name during search and the city coordinates to hundredths go out, the phone's addresses and location do not.
- **The first launch not in Russian** — the Weather.com site (`Settings.first`), written at once and only where the program was not yet: changing the language later changes nothing.
- **Size** — `WeatherSize`, 50–150 %; 100 % is slightly larger than the date. Written when the finger releases the slider.
- **A tap** opens a new tab with the address from `weatherPage`: Yandex Weather (default, straight at the chosen city — `?lat=&lon=`), Gismeteo (the user's link, always St. Petersburg), Weather.com (by coordinates) or an own address; a bad one — Yandex.
  Taps are caught by the button layer, it lies over the clock: the weather's place is `HomeState.weather`.
- **PC** — the same on the tablo: `MyBrowserWindows`, `src/Assets/tablo/tablo.js`, section "WEATHER". Change texts, icons and rules in both versions.
- **Icons** — `ui/WeatherIcon.kt`: single-color ones are Lucide, in the clock's color; color ones are drawn by ourselves on a 24×24 field. All at once, on three backgrounds: `TestViewsActivity --es view weather`.
- A clock with weather takes more room: the digit color (`ClockFace.isDark`) is computed over this area.
