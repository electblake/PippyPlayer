---
name: start-this
description: Launch PippyPlayer on the local Android TV emulator and open its live remote in the visible Codex in-app browser. Use for running the app, reopening the remote, or testing the TV and remote together.
---

# Start This

Run PowerShell 7.4+ from the repository root. Use the emulator under ANDROID_HOME. The build SDK in local.properties can be different.

## Identify and boot the Android TV emulator

Use the local [Android TV configuration](../../../docs/emulator.md) for the StashTV AVD. Check the installed AVDs and connected devices on each launch.

```powershell
$adb = "$env:ANDROID_HOME/platform-tools/adb.exe"
& $adb devices -l
& "$env:ANDROID_HOME/emulator/emulator.exe" -list-avds
```

For each connected emulator, set `$serial` from the device list and check `& $adb -s $serial emu avd name`. Reuse StashTV when running. If several match, ask which to use. Never target a physical device or another AVD.

When StashTV is stopped, start it on a free even console port. The example uses 5554. Set the serial from the chosen port.

```powershell
$port = 5554
$serial = "emulator-$port"
Start-Process -FilePath "$env:ANDROID_HOME/emulator/emulator.exe" -ArgumentList "-avd StashTV -port $port -gpu host -no-snapshot -read-only" -WindowStyle Hidden
```

For both new and reused sessions, confirm the selected serial reports StashTV and wait for Android to finish booting before any app commands.

```powershell
& $adb -s $serial wait-for-device
& $adb -s $serial emu avd name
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
pwsh -NoProfile -File ./.agents/skills/start-this/scripts/Start-PippyRemote.ps1 -Serial $serial
```

The helper opens MainActivity, taps Start PippyPlayer when enabled, reads the displayed URL and reuses or creates a local ADB forward. Use the final loopback URL exactly as printed. Run the helper again after a service restart. Keep session tokens out of project files. See [emulator notes](../../../docs/emulator.md) for phone testing only.

## Open the live remote

Use cua_repl with the exact URL from the helper. Reuse the matching in-app tab if open. For a new tab, substitute the URL in this first call.

```javascript
let remote = await cua.createBrowserTab("iab", "<live loopback URL>", {visible:true})
```

Verify PippyPlayer Remote loads with the player tabs or the empty player prompt and Add player. Call `await remote.markDeliverable()` and leave the emulator and service running. Report any failed step and its diagnostic.

Report the verified AVD name, serial, boot status and local forwarded port. [Stop This](../stop-this/SKILL.md) shuts down that emulator by default, including a reused instance.

Only add players or play media when requested. For both types, reuse existing tabs and add missing types with **+**. For a requested Stash test, follow the repository media references, enter the supplied **Server address** and **Port** separately in **Setting**, then select **Save DLNA server**. Verify the playback clock advances. A populated queue alone confirms only source loading.
