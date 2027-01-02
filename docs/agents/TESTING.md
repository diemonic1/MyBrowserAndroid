# Checking on the phone

The phone is personal, sync is connected to the user's real cloud. The rules about it are in `CLAUDE.md`.

## Order
1. `gradlew.bat testDebugUnitTest`, `gradlew.bat assembleDebug`. Both tasks in one command may not fit into two minutes and break off on the tests: look at the number and time of the results.
2. What can be — in the probe app (`-Pprobe`), without the user's data.
3. In the real one only through `. tools/phone.sh`: `save_data` before the checks, `restore_data` after. It lets taps and screenshots through only while our browser is on screen.
4. The crash log (`crashes`) is empty. Call unchecked things unchecked.

## What not to do
- Do not touch other apps, files and settings, do not capture the gallery and the launcher. Do not delete our app and profile folders, even after `save_data`.
- Do not run cookie clearing: there are real logins there, including Google; pictures and requests during checks are visible in their account.
- Do not cause real crashes: error reports are enabled and will go to BugSnag.

## Traps
- The phone is sometimes seen by adb twice (USB and Wi-Fi), USB drops off. `phone.sh` picks Wi-Fi itself; for `gradlew installDebug` set `ANDROID_SERIAL`, otherwise it installs twice. Disappeared mid-check — `adb connect <address>:5555`.
- `tools/screenshots` shows an app over the lock screen; without the internet permission any request throws `SecurityException` and the demo version crashes: whatever a new screen asks for must be in `DemoData`.
- After `uiautomator dump` the first tap may be lost: check with a screenshot. The first file download opens the system notification request, `phone.sh` stops on it; to return — `start`.
- `restore_data` before a restart loses the mark of a deleted profile, and its folder stays in WebView. After deleting a profile restart the app first; forgot — `TestSiteDataActivity --ez delete true --es name p-<id>`.
- Own pages: a server on the PC and `adb reverse tcp:8765 tcp:8765`. For `https` — a self-signed certificate and "Open anyway".
- Extension pages and background are visible through DevTools: `adb forward tcp:9333 localabstract:webview_devtools_remote_<pid>`.
- In JVM tests `org.json` is compiled against the Android stub (no `keySet()`), and `com.sun.*` is unavailable.

## For comparison
SM-S9210, debug builds 1.0.25–1.0.68, 23.12.2026: cold start (`am start -W`) 488–527 ms; one simple page without extensions 233 MB PSS and about 130 MB in the page process;
100 tabs with snapshots 356 MB; slow frames when scrolling tabs 4.5 %, bookmarks 1.9 %, history 5.5 %.
