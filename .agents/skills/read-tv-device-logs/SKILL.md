---
name: read-tv-device-logs
description: Read a paired physical Android TV's ADB logs to diagnose playback failures, server disconnects, freezes, ANRs and native crashes.
---

# Read TV Device Logs

Run from the repository root in PowerShell. Preserve evidence before any restart. Do not clear logcat, install an APK, stop the app or change settings during collection.

1. Run `adb devices -l`. Identify the paired physical TV and assign its current numeric transport_id to `$transport`. Exclude emulators. Use [$pair-tv-device](../pair-tv-device/SKILL.md) when disconnected.
2. Capture the device clock, build, process and historical exits. Match the incident time to the remote log in UTC. A later force-stop can belong to another PID.

```powershell
$package = 'app.pippyplayer.tv'
adb -t $transport shell 'date; date -u; getprop ro.product.model; getprop ro.build.version.release'
adb -t $transport shell dumpsys package $package | Select-String 'versionName|versionCode'
adb -t $transport shell pidof $package
adb -t $transport shell dumpsys activity exit-info $package
adb -t $transport logcat -b events -d -v epoch | Select-String -SimpleMatch $package
```

3. For a crash, find the matching PID and time in the crash buffer. A native dump's DEBUG writer PID differs from the crashed PID. Isolate the matching writer and time range. Inspect the signal, fault address, library build ID and first application frames. Use the TV's local date and second for the Android DropBox tombstone.

```powershell
$crashes = adb -t $transport logcat -b crash -d -v threadtime
$crashes | Select-String -SimpleMatch $package -Context 2,8
adb -t $transport shell dumpsys dropbox | Select-String 'SYSTEM_TOMBSTONE|data_app_native_crash|data_app_anr'
adb -t $transport shell dumpsys dropbox --print SYSTEM_TOMBSTONE $localDate $localTime
```

4. For a live freeze, record service state, memory and recent process logs. Assign the current app PID to `$appProcess`. Check for ANR records, decoder failures and process restarts. On a debuggable build read the bounded diagnostic files with the app identity.

```powershell
adb -t $transport shell dumpsys activity services $package
adb -t $transport shell dumpsys meminfo $package
adb -t $transport logcat -d --pid=$appProcess -t 300
adb -t $transport shell run-as $package ls files
adb -t $transport shell run-as $package tail -n 200 files/diagnostic-current.txt
```

Keep only incident-specific, redacted excerpts in ignored `artifacts/`. Exclude unrelated apps, credentials, URLs, media names and raw memory. Report the UTC timeline, version, device, observed failure and relevant source locations. Separate observed evidence from suspected causes.
