---
name: pair-tv-device
description: Pair a physical Android TV or Google TV with this workstation using Wireless debugging, or reconnect an already paired TV for ADB diagnostics.
---

# Pair TV Device

Run in PowerShell on the same trusted local network as the TV. Use [Android wireless ADB](https://developer.android.com/tools/adb#wireless) on supported TVs.

1. Run `adb devices -l` and `adb mdns services`. Identify the intended physical TV by model and address. Exclude emulators. Confirm the choice with the user if ambiguous. For a connected TV skip to verification. For an already paired TV use the connection endpoint in step 4.
2. Guide the user to **Settings > System > About > Android TV OS build**. Press OK seven times to enable developer options. Open **Settings > System > Developer options > Wireless debugging**, enable it and approve the trusted network.
3. Select **Pair device with pairing code**. Ask for the current pairing address, port and six-digit code or a photo of this screen. Keep it open. Run `adb pair IP:PAIR_PORT` and supply the code on standard input. Never save or repeat the code in reports.
4. Check `adb devices -l` for automatic connection. For manual connection run `adb connect IP:CONNECT_PORT` using the main Wireless debugging screen or the matching `_adb-tls-connect._tcp` service. The pairing dialog uses a separate temporary port.
5. Read the current transport_id from the device row marked **device**. Set `$transport` to that number and run `adb -t $transport shell 'getprop ro.product.model; getprop ro.build.version.release'`. Report model and Android version. Transport IDs can change on reconnect.

Use [$read-tv-device-logs](../read-tv-device-logs/SKILL.md) for incident diagnosis. Pairing alone does not require installing or restarting anything.
