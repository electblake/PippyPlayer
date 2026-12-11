---
name: build-this
description: Build PippyPlayer's Android debug APK with its bundled web remote, run unit tests and lint, and fix project build or compilation failures. Use for local PippyPlayer builds and build troubleshooting.
---

# Build PippyPlayer

Run from the repository root on Windows with PowerShell 7.4+, JDK 21 and the Android SDK described in [DEPLOY.md](../../../DEPLOY.md).

The remote is a self-contained asset at `app/src/main/assets/controller.html`. Gradle packages it directly as `assets/controller.html` in the APK. No separate frontend build is needed.

```powershell
pwsh -NoProfile -File ./scripts/Build-PippyPlayer.ps1
```

The script runs `:app:assembleDebug`, `:app:testDebugUnitTest` and `:app:lintDebug` through the Gradle wrapper. If the remote changed, also run its browser tests with Node, Playwright and Edge installed.

```powershell
node node_modules/playwright/cli.js test tests/controller-errors.spec.cjs --reporter=line --output=build/remote-results
```

Use the first failing task and its diagnostics to locate the cause. Fix project defects at the source, keeping tests and lint enabled. After a correction, verify the affected check and run the full build script again. If a prerequisite is missing, report the failed command and exact blocker.

Only report `dist/pippyplayer.apk` and `dist/pippyplayer.apk.sha256` from a successful script run. Previous outputs can survive a failed build. Summarize fixes and checks. Keep the build local unless deployment or publication is requested.
