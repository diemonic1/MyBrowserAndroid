# MyBrowser for Android

A phone browser — the companion of MyBrowser for Windows (`../MyBrowserWindows`). Kotlin, Jetpack Compose, pages are shown by the system Android WebView. Android 8.0 and newer.

It can do: tabs with thumbnails, a home screen with site buttons, history and bookmarks, downloads, search by photo and by voice, page translation, desktop site, profiles (including password-protected ones),
sync with the PC through your own S3 storage, extensions from the Chrome Web Store (checked: Steam Currency Converter, uBlock Origin Lite, AdBlock).

## Build
You need the Android SDK and any Java in `JAVA_HOME` or `PATH`. The easiest way is to install Android Studio and open the project folder in it.

From the command line: the SDK path goes in `local.properties` (`sdk.dir=C:/Users/<name>/AppData/Local/Android/Sdk`) or in the variable
`ANDROID_HOME`. Platform 36 and build-tools 36.0.0 are needed. `gradlew` downloads Gradle 8.13, JDK 17 and the libraries itself, and missing parts of the SDK too, if the
licenses are accepted (`sdkmanager --licenses` or SDK Manager in Android Studio).

```
gradlew.bat testDebugUnitTest      # JVM tests
gradlew.bat assembleDebug          # app/build/outputs/apk/debug/MyBrowser_v1.0.<build>.apk
gradlew.bat installDebug           # to the connected phone
```

`publish-release.ps1` publishes a version in Releases; the app finds it and offers to update (`docs/RELEASE.md`).

On Mac and Linux — `./gradlew`. The build number (`build-number.json`) grows with every APK build. Ready APKs are in Releases.

**Signing.** Without setup the ordinary debug key is used. To sign with your own, copy `keystore.properties.example`
to `keystore.properties` (it does not get into git). An APK with a different key will not install over an already installed app.

## What is where
- `CLAUDE.md` — rules and code structure, `docs/agents/` — how it works, by topic.
- `docs/checks/ACCEPTANCE.md` — what to check by hand.
- `docs/SPEC.md` — what the browser must be like: requirements, decisions, open questions.
- `THIRD_PARTY_NOTICES.md` — third-party code.
