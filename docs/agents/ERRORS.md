# Error reports (BugSnag)

Requirements — `docs/SPEC.md`, 11. A port of `../MyBrowserWindows/src/Core/ErrorReports.cs`: the same project and key, mark `app.type = "android"`.
The ready BugSnag SDK is deliberately not used: it adds data about the phone by itself.

- `errors/ErrorText.kt` — text cleaning, `ErrorEvent.kt` — what exactly is sent, `ErrorQueue.kt` — the queue and sending
  (all checked on the JVM), `ErrorReports.kt` — catching errors and the link with Android, `ErrorConsentText.kt` — consent texts.
- Without consent nothing accumulates; a refusal deletes the queue. Closed the question without answering — we ask at the next launch.
- No more than 20 per launch, identical ones (type + place) once. No network or 408/429/5xx — sent at the next launch.
- Crashes outside Kotlin and "app not responding" are found at the next launch (`ApplicationExitInfo`, Android 11+).
- A password-protected profile is open → `ErrorReports.paused = true` (set by `ProfileManager`; a mark in a file survives a crash): nothing is sent, nor is a crash during this time.
- **A new field in a report — first check against `ErrorConsentText.WHAT`.** Do not put addresses, paths, names into a report.
- Report an expected error with `ErrorReports.report(e, unhandled = false)`.

A trial error (only in a debug build and only with reports enabled; send with the user's consent):
`adb shell am start -n com.diemonic.myBrowser/com.lokal.browser.TestErrorActivity` (`--ez crash true` — a real crash).
