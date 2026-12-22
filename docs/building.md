# Build

Requirements: JDK 21, Android SDK platform 37, build tools 36.0.0, platform tools, accepted SDK licences, and PowerShell 7.4+. Set `JAVA_HOME` and `ANDROID_HOME` to those installations.

```powershell
pwsh -NoProfile -File ./scripts/Build-PippyPlayer.ps1
pwsh -NoProfile -File ./scripts/Install-PippyPlayer.ps1 -Serial emulator-5554
```

The build runs unit tests and Android lint, then writes `dist/pippyplayer.apk` and its SHA-256 checksum. This is a development-signed build. Retain the same signing key for updates. For public distribution, use a dedicated release signing key kept outside source control.

## Builds without the self-updater

The default build and `-PselfUpdater=true` include GitHub updates. The usual debug and release APK scripts keep their existing outputs. For a local build without update checks, APK downloads or installer access, run the following from the repository root.

```powershell
./gradlew.bat -PselfUpdater=false :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:testReleaseUnitTest :app:lintRelease :app:bundleRelease
```

The debug APK is at `build/without-updater/app/outputs/apk/debug/app-debug.apk`. The unsigned release bundle is at `build/without-updater/app/outputs/bundle/release/app-release.aab`. Both configurations use the same app ID, version and playback code. Switching configurations requires no clean. Install the chosen debug APK directly when testing, since the normal install script uses the default APK from `dist/`.

## Controller regression tests

With Node.js and Microsoft Edge installed, install the browser test dependency and run the controller regression checks:

```powershell
npm install --no-save --package-lock=false playwright@1.62.1
npx --no-install playwright test tests/controller-errors.spec.cjs --workers=1 --reporter=line --output=artifacts/controller-error-tests
```

These tests exercise the bundled controller against controlled HTTP/state responses. The Android suite covers persisted-setting upgrades, independent player runtimes, source cancellation, large playlists, and actual Ktor HTTP routes under Robolectric. Neither replaces testing playback on an Android TV.
