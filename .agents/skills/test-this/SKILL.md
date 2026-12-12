---
name: test-this
description: Run local Android and web remote tests, reproduce regressions, and verify playback on Android TV. Use for test requests, regression passes, and verification of fixes.
---

# Test This

Run from the repository root in PowerShell 7.4+. Identify the revision, working tree changes and behavior under test. Respect a focused request. For a general test run, run both automated suites and exercise the affected live journeys below. For release preparation or a published regression, follow [Release Regressions](../release-regressions/SKILL.md). Keep routine tests local.

## Automated checks

Use the prerequisites in [Building](../../../docs/building.md). Run the [project build](../../../scripts/Build-PippyPlayer.ps1) once for debug assembly, Android unit and Robolectric tests, and lint. Run the complete [controller suite](../../../tests/controller-errors.spec.cjs) in Edge with one worker.

```powershell
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
pwsh -NoProfile -File ./scripts/Build-PippyPlayer.ps1
node node_modules/playwright/cli.js test tests/controller-errors.spec.cjs --workers=1 --reporter=line --output=artifacts/controller-error-tests
```

Read the current run's totals in `app/build/test-results/testDebugUnitTest/TEST-*.xml`, lint findings in `app/build/reports/lint-results-debug.txt`, and the Playwright summary. Report cached or up-to-date tasks accurately. Only use the APK from a successful build.

For a focused reproduction, select the relevant [Android test](../../../app/src/test/java/app/pippyplayer/tv) or Playwright title. For example, the scrubber spans real HTTP routes in Robolectric and simulated state responses in the browser.

```powershell
./gradlew.bat :app:testDebugUnitTest --tests 'app.pippyplayer.tv.PlayerServiceTest' --console=plain
node node_modules/playwright/cli.js test tests/controller-errors.spec.cjs -g 'skips and scrubs' --workers=1 --reporter=line --output=artifacts/controller-error-tests
```

## Live regression checks

Use [Start This](../start-this/SKILL.md) for the StashTV emulator, candidate install and live remote. Reconnect after a service restart. Use dedicated test players and local test media for requested playback checks. Preserve existing players and data. Use [Stop This](../stop-this/SKILL.md) when ending the session.

- **Remote controls** — At phone width (390 px), check all six skip buttons, tap the seek bar and hold a drag through a poll. Verify the resulting playback position. Check a second remote receives changes while an unsaved URL survives. Stop or replace a pending source and verify late responses cannot restore stale loading or errors.
- **Playback and overlays** — Follow the [playback comparison](../release-regressions/references/playback-comparison.md) on the same device with identical media, settings and sample interval. Verify a visible moving frame and advancing clock on one player, then three over the TV home screen. Compare rendered and dropped frame deltas for the three active IDs only. Check independent volume, resize, crop, offsets, pause, resume and source switching.
- **Persistence and upgrades** — Record player IDs, types, names, history, layout and settings before restart or a supported in-place upgrade. Reopen the remote and compare. Check position reservations are released on move or deletion. Never clear app data to make an upgrade pass.
- **Source changes** — Read the [media server index](../../../docs/media-server-reference.md) and the applicable references required by [AGENTS.md](../../../AGENTS.md) first. Check history sharing within each type and isolation between types. Use mock servers for automated checks. For requested live server tests, verify playback advances beyond queue loading. Keep credentials, session URLs and private records out of reports and fixtures.

## Establish the result

Compare a suspected regression with the last known-good revision under the same conditions. A failure on both builds does not establish a new regression. For a requested fix, demonstrate the failure on the broken build, add a distinguishing automated test where feasible, then verify the correction and run both suites.

Report revisions, test totals, lint errors and warnings, device/API and observed results. Separate automated, emulator and physical TV coverage. Identify skipped checks and blockers. For failures include the exact command or reproduction steps, expected and observed behavior, and relevant diagnostics.
