# Power saving mode (`web/Eco.kt`)

One switch for battery and memory, the same idea as on the PC (the user's decision, 02.01.2027). Turned on in the settings ("Power saving mode") and in the "☰" menu;
the leaf is green while it is on and like the other icons otherwise, the settings row also says on or off (`ecoTint`). `Settings.ecoMode`, each phone has its own, not synced.

| What | Where |
|---|---|
| 60 frames a second: `preferredRefreshRate`, and from Android 15 without the boost on touch | `Eco.applyTo`, called from `MainActivity` |
| Two live pages instead of six | `Browser.maxLive` |
| An ordinary sync pass every 10 minutes, own edits at once | `SyncRhythm.EVERY_ECO` |
| The weather every 2 hours; must stay less than `WeatherRhythm.FIT` | `WeatherRhythm.FRESH_ECO` |
| No animations: `snap()` instead of `tween` | `Motion` |
| No blur under the panel | `Glass` |
| Muted videos do not start by themselves (the engine already stops those with sound) | `PageEco.QUIET` |

- Everything is asked from `Eco.isOn` at the moment it is needed and is Compose state; what must change at once is called from `Eco.set`.
- The video script gets only into documents opened after switching on. It gives up on a video after the third pause: a site that insists would otherwise start it endlessly.
- **Dark pages** (`Settings.darkPages`) is a separate switch and works without the mode: `setAlgorithmicDarkeningAllowed`. Sites with their own dark look use it, others are darkened by the engine.
- The mode does not turn itself on at low battery: the user asked for a plain switch.
- Not checked on the phone as of 02.01.2027: the real refresh rate, the saved battery and memory, how sites behave with the video script and the dark look.
