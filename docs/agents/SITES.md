# What a site asks of the user and the phone

- **A page's question** — `Questions.ask(Question(page, kind) { answer })`, windows — `ui/PageQuestions.kt`. Only the page on screen can ask;
  it left the screen — the answer is "no". The answer comes exactly once: the engine waits for it and freezes without it.
- **Camera, microphone, location, protected video** (`SiteRequests`): our question → Android permission (protected video has none). The answer is remembered for the site (`site-access.json`, key `https://site:port`),
  remove it in the settings. A third-party frame asks every time and is not remembered. MIDI — refusal. The phone's geolocation is off — refusal at once,
  otherwise the site waits forever.
- **A file for a site** (`FileChooser`): the menu "photo / gallery / file". For pictures Android replaces `GET_CONTENT` with the gallery, hence `OPEN_DOCUMENT`.
  Only `content://` of other apps are accepted: otherwise an app could slip in our own files. The `null` answer is mandatory — without it the next chooser will not open.
- **System windows** — only through `SystemAsk` (one at a time, survives Activity recreation).
- **alert/confirm/prompt:** a second window in a row (1.5 s) has the "Don’t show again" button, until the next page.
- **Server login:** only if the opened site itself asks; a picture from another one — refusal. We do not store passwords, the engine remembers them until restart.
- **Links into apps** (`AppLinks`): always a question; `component`, `selector`, flags and permissions from `intent:` are cut out, our own package is forbidden.
  Without a tap — only the main page and once per document. No app → `browser_fallback_url`.
- **Links to us:** `MainActivity.open` → `openFromOutside`. Default browser — `DefaultBrowser`, only the user changes it in the Android window.
- **Fullscreen video:** `Page.fullScreen` → `ui/FullScreenView.kt`. The video width is not known at once (`findOutWide`); in a third-party frame we consider it wide.

## Password managers
- WebView itself gives the fields to the autofill service together with the site address (`webDomain`); nothing needs enabling, passwords do not pass through us.
- We do not give our own Compose fields to the service: `ComposeUiFlags.isSemanticAutofillEnabled = false` (`BrowserApp`).
- The engine remembers the Activity it was created in: in another Activity its autofill does not work, so `Browser.attach` loads pages anew.
- Bitwarden (open code `bitwarden/android`, 23.12.2026): takes the address from the field's `webDomain`, no list of "known browsers" is needed for this.
  `URL_BARS` in `AutofillParserImpl` is a fallback for browsers that do not give the address to fields.
