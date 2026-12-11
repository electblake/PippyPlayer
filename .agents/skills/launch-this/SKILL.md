---
name: launch-this
description: Launch PippyPlayer on the local Android TV emulator and open its live remote in the visible Codex in-app browser. Use for running the app, reopening the remote, or testing the TV and remote together.
---

# Launch This

Run PowerShell 7.4+ from the repository root. Use the emulator under ANDROID_HOME. The build SDK in local.properties can be different.

## Select the test emulator

```powershell
$adb = "$env:ANDROID_HOME/platform-tools/adb.exe"
& $adb devices -l
& "$env:ANDROID_HOME/emulator/emulator.exe" -list-avds
```

Reuse the project's running StashTV emulator. Check its identity with `& $adb -s $serial emu avd name`. For a new temporary session on free port 5554, use the following commands. Match the serial to the actual port.

```powershell
$serial = 'emulator-5554'
Start-Process -FilePath "$env:ANDROID_HOME/emulator/emulator.exe" -ArgumentList '-avd StashTV -port 5554 -gpu host -no-snapshot -read-only' -WindowStyle Hidden
& $adb -s $serial wait-for-device
& $adb -s $serial shell getprop sys.boot_completed
```

Wait for boot completion to report 1 before installation. Read-only sessions discard changes on exit. Use a visible emulator window if the user wants to interact with the TV itself.

## Start the app

For the current checkout, follow [build-this](../build-this/SKILL.md) to produce the debug APK if needed. Install it with the project script. Skip installation when reopening an existing session, since replacing the APK interrupts playback and rotates the session URL. Never uninstall or clear app data to launch.

```powershell
pwsh -NoProfile -File ./scripts/Install-PippyPlayer.ps1 -Serial $serial
& $adb -s $serial shell appops set app.pippyplayer.tv SYSTEM_ALERT_WINDOW allow
```

Grant the overlay permission only on the development emulator. Run the [launch helper](scripts/Start-PippyRemote.ps1) for both new and existing sessions.

```powershell
pwsh -NoProfile -File ./.agents/skills/launch-this/scripts/Start-PippyRemote.ps1 -Serial $serial
```

The helper opens MainActivity, taps Start PippyPlayer when enabled, reads the displayed URL and reuses or creates a local ADB forward. Use the final loopback URL exactly as printed. Run the helper again after a service restart. Keep session tokens out of project files. See [emulator notes](../../../docs/emulator.md) for phone testing only.

## Open the live remote

Use cua_repl with the exact URL from the helper. Reuse the matching in-app tab if open. For a new tab, substitute the URL in this first call.

```javascript
let remote = await cua.createBrowserTab("iab", "<live loopback URL>", {visible:true})
```

Verify PippyPlayer Remote loads with the player tabs or the empty player prompt and Add player. Call `await remote.markDeliverable()` and leave the emulator and service running. Report any failed step and its diagnostic.

Only add players or play media when requested. For both types, reuse existing tabs and add missing types with **+**. For a requested Stash test, follow the repository media references, enter the supplied **Server address** and **Port** separately in **Setting**, then select **Save DLNA server**. Verify the playback clock advances. A populated queue alone confirms only source loading.
