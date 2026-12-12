---
name: stop-this
description: Close the live remote, stop PippyPlayer and shut down the selected StashTV Android emulator, including reused instances. Use to end a local test session.
---

# Stop This

See [Start This](../start-this/SKILL.md) for launch instructions. Never run the launch helper during shutdown because it starts the service.

## Identify the session

Use PowerShell 7.4+. Set `$serial` from the connected emulator list and match it to the startup report when available. Confirm the AVD name is StashTV. If several sessions match, ask which one to close before changing anything.

```powershell
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$adb = "$env:ANDROID_HOME/platform-tools/adb.exe"
& $adb devices -l
& $adb -s $serial emu avd name
& $adb forward --list
& $adb -s $serial shell dumpsys activity services app.pippyplayer.tv
```

If the app and remote are already stopped, go straight to emulator shutdown without reopening the app.

Bring the running app's controls to the front. Match the displayed remote's device port to the third column of the selected serial's forward. Set `$local` to the second column, including `tcp:`. Keep the URL token out of files and reports.

```powershell
& $adb -s $serial shell am start -W -n app.pippyplayer.tv/.MainActivity
$dump = & $adb -s $serial exec-out uiautomator dump /dev/tty
$screen = [xml]($dump -replace 'UI hierchary dumped to:.*', '')
$address = [uri]$screen.SelectSingleNode('//node[starts-with(@text,"http://")]').text
$address.Port
```

In cua_repl use `await cua.getState()` to find the PippyPlayer Remote tab in the in-app browser. Close only the tab matching the forwarded loopback port and the displayed path and query. Verify it is gone. Leave other tabs open.

## End playback and close the app

Tap **Stop PippyPlayer** so PlayerService releases the players and remote server.

```powershell
$stop = $screen.SelectSingleNode('//node[@text="Stop PippyPlayer" and @enabled="true"]')
$left, $top, $right, $bottom = [regex]::Matches($stop.bounds, '\d+').Value
$x = ([int]$left + [int]$right) -shr 1
$y = ([int]$top + [int]$bottom) -shr 1
& $adb -s $serial shell input tap $x $y
& $adb -s $serial shell dumpsys activity services app.pippyplayer.tv
```

Confirm PlayerService is gone before closing the remaining app process and removing the matched forward.

```powershell
& $adb -s $serial shell am force-stop app.pippyplayer.tv
& $adb -s $serial forward --remove $local
& $adb forward --list
& $adb -s $serial shell ps -A | Select-String 'app\.pippyplayer\.tv'
```

Verify the mapping and process are absent. Leave app data and the shared ADB server intact.

## Shut down the Android TV emulator

Shut down the verified StashTV emulator by default, including when reused or its launch history is unknown. Leave it running only if the user requests that. Leave other devices alone.

```powershell
& $adb -s $serial emu kill
& $adb devices -l
```

Wait until the serial disappears from the device list. An offline entry is still disconnecting. Confirm the matching emulator process has exited and report the result.
