# Releases and self-update

The app updates itself from the GitHub releases of `diemonic1/MyBrowserAndroid`. The PC version does the same from its own repository; the two are released and updated independently.

## Publishing
Only at the user's direct request. An ordinary change ends with tests, `assembleDebug`, commit and push.

1. Commit and push the version to be published, with its `build-number.json`.
2. In PowerShell 7: `./publish-release.ps1 -Notes "First change", "Second change"` (or `-NotesFile notes.md`). `-DryRun` builds and checks everything and publishes nothing.

The notes are optional; they are shown in the update window as plain text: write for the user, about what changed for them since the last published release. **The notes are always in English**, whatever language the user speaks: the script refuses Cyrillic. It needs the GitHub sign-in of `git push` (or a token in `GH_TOKEN`).
It builds the release APK of the committed version (`-PkeepBuildNumber`: the number does not grow) and refuses if something is not committed or pushed, if the version is not newer than the last release,
if the APK is signed with another key, or if the repository is private.

What a release looks like (the app relies on it, `updates/AppReleases.kt`):
- tag `android-v1.0.152`, name "MyBrowser for Android 1.0.152". Releases with other tags are ignored; the build number is compared;
- file `MyBrowser_android_v1.0.152.apk`. The checksum is given by GitHub, the app compares it.

**The signing key** is the same for debug and release, so they install over each other and the data stays. Lost the key: no update can be installed over the app any more. In a release build `run-as` does not work
(data commands of `tools/phone.sh`), and what is made for debug builds only is absent; for such checks install a debug build with a higher number.

## How the app updates
- `updates/Updates.kt`: a check at the start, if it is on (`Settings.checkUpdates`, per device), and by the button in the settings. A failed check at the start is silent. The window is `ui/UpdateDialog.kt`.
- The repository must be public: the request goes without signing in, a private one answers 404.
- The APK is downloaded into the cache, its checksum, package and build are checked, then Android's own installer opens. Android asks the first time whether the browser may install apps: the user allows it.
- Versions before 1.0.154 cannot update to a release (they had another `applicationId`): that one is installed by hand.

## If the app is renamed
The name people see can change freely, and so can the release title and the file name. What must stay, or installed copies stop updating or lose data:
- the tag prefix `android-v`;
- the repository address. After a rename GitHub redirects the old one, as long as nobody creates a repository with the old name; put the new address in `AppReleases.kt` and `publish-release.ps1`;
- `applicationId` (`com.diemonic.myBrowser`; before 1.0.154 it was another one) and the signing key: with another one it is a different app for Android, without the data of the old one;
- the strings of the sync protocol (`MyBrowser.Sync|1|…` takes part in the encryption key).
