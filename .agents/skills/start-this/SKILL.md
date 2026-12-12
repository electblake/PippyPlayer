---
name: start-this
description: Run the local Android TV app on StashTV and open or reconnect its live remote in the visible Codex in-app browser. Use for launch and joint TV and remote testing.
---

# Start This

From the repository root in PowerShell 7.4+, run the [launcher](scripts/Start-PippyRemote.ps1). For a fresh install, use [Build This](../build-this/SKILL.md) first if the debug APK is missing or out of date.

```powershell
./.agents/skills/start-this/scripts/Start-PippyRemote.ps1
```

The launcher reuses StashTV or boots it read-only from `ANDROID_HOME`, skips installation during playback or any active service, and records the session for [Stop This](../stop-this/SKILL.md). If it lists multiple matches, ask which to use and pass `-Serial emulator-N`.

- Use `-Reopen` to reconnect to an installed app without installing, including after a service restart.
- Use `-Visible` when launching a new emulator for direct TV interaction. See [emulator notes](../../../docs/emulator.md) for phone testing.

In cua_repl, reuse the exact loopback URL from the last line if already open in `iab`. Otherwise use `await cua.createBrowserTab("iab", url, {visible:true})`. Verify **PippyPlayer Remote** shows player tabs or the empty prompt and **Add player**. Call `await remote.markDeliverable()` on the tab. Leave the session running. Report the AVD, serial, boot status and forwarded port. Keep the URL token out of files and reports.

Only add players or play media when requested. Reuse existing tabs and add missing types with **+**. For a Stash test, follow the repository media references, enter **Server address** and **Port** separately in **Setting**, then select **Save DLNA server**. Verify the playback clock advances.
