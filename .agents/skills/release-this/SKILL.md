---
name: release-this
description: Prepare and publish the next stable PippyPlayer APK on GitHub. Use for PippyPlayer release requests, including versioning, changelog updates and release verification.
---

# Release PippyPlayer

Run from the repository root in PowerShell. Use only `gh release` for GitHub releases. If `gh` fails, stop and report the failure.

1. Load [$pippyplayer-release-regressions](../pippyplayer-release-regressions/SKILL.md). Compare `gh release view --json tagName`, the Git diff since that tag, and [Unreleased](../../../CHANGELOG.md). Use the requested version or infer the next SemVer from the changes. For pre-1.0 releases, bump minor for features and patch for fixes.
2. Use `$keepachangelog` to reconcile Unreleased with the changes and move its entries under `## [X.Y.Z] - YYYY-MM-DD` dated today. Leave Unreleased first. Set `versionName` to `X.Y.Z` and increment `versionCode` beyond every published build in [app/build.gradle.kts](../../../app/build.gradle.kts).
3. For a new build, follow [$build-this](../build-this/SKILL.md) with `pwsh -NoProfile -File ./scripts/Build-PippyPlayer.ps1`. Run the regression skill's pre-publication checks. Verify the exact APK and checksum, matching the previous signing certificate and application ID and the new version values. See [DEPLOY.md](../../../DEPLOY.md).
4. For publication, commit only the tested changes. Save the new changelog section to `build/release-notes.md` and set `$tag` to `vX.Y.Z`. Publish the verified pair from `dist/`:

   ```powershell
   $ErrorActionPreference = 'Stop'
   $PSNativeCommandUseErrorActionPreference = $true
   git tag -a $tag -m "PippyPlayer $tag"
   git push origin HEAD "refs/tags/$tag"
   gh release create $tag dist/pippyplayer.apk dist/pippyplayer.apk.sha256 --repo electblake/PippyPlayer --verify-tag --latest --title "PippyPlayer $tag" --notes-file build/release-notes.md
   ```

5. Complete the regression skill's post-publication checks in the same task, including downloading both assets, comparing bytes and testing the upgrade, controller and playback. Follow its patch procedure for confirmed regressions. Report the release URL and actual results.
