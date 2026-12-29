# Stage 11 — extensions: what to check by hand

Build 1.0.63 is already on the phone, it has no extensions. Menu → "Extensions". On/off acts on the open profile; reload an open page after it.

## 1. Steam Currency Converter
1. "+" → paste `https://chromewebstore.google.com/detail/ocabaebkfcojookdnihccpcngaaigfan` → permissions → "Install". It appeared disabled.
2. Enable it and open the Steam store once: before that the currency list in its window is empty, the extension takes the rates there.
3. Menu → "Extensions" → tap the row → "Open" → choose your currency on the right.
4. Reload a game page → the price in your currency instead of the store price. Check search, bundles, cart.
5. Close the browser and open again → the currency is kept. Disable → ordinary prices.

## 2. D!EMONIC Ads Block — not yet run on the phone
Its package is not in the project folders, the agent checked a similar test extension. Sync with the PC is needed (`stage-10.md`).
1. "From other devices" → "Install", enable.
2. The extension settings are the same as on the PC. **This is the main thing:** the phone has not yet read data from the real PC.
3. Open 3–5 sites where it removes ads on the PC → on the phone it removes the same.
4. Change a setting → the page changes after a reload.
5. Exporting settings to a file from the phone does not work — known.

## 3. List
| Do | Expected |
|---|---|
| Open another profile | extensions are disabled there |
| Delete an extension | a question; after reinstalling there is no data |
| Delete your own extension on the PC | gone on the phone too |
| Publish a new version of your own on the PC | updated on the phone, settings intact |
| The update button | Steam: the new version if there is one; otherwise a message |
| uBlock Origin Lite, AdBlock | do not install yet: stage 12 |

## 4. Convenience
- Pages with enabled extensions open and scroll as without them.
- The extension window and settings open and close smoothly, "Back" closes.
- A field at the bottom of the window may be covered with the keyboard open; "Back" hides the keyboard.
- A password-protected profile: enable an extension, close the profile, open → the settings are in place.
