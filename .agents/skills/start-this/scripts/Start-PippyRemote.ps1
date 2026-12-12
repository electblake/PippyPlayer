#requires -Version 7.4
[CmdletBinding()]
param(
    [string]$Serial,
    [switch]$Visible,
    [switch]$Reopen
)

. "$PSScriptRoot/AndroidTv.ps1"
$emulator = "$env:ANDROID_HOME/emulator/emulator.exe"
$installed = & $emulator -list-avds
$devices = @(Get-TvSerial -Selected $Serial)
if ($devices.Count -gt 1) { $devices; return }
if ($devices.Count -eq 1) {
    $Serial = $devices[0]
} elseif ($Serial -or $Reopen -or $installed -cnotcontains 'StashTV') {
    Write-Output "No matching connected StashTV. Installed AVDs: $installed"
    return
} else {
    $busy = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port
    $port = 5554..5682 | Where-Object {
        $_ % 2 -eq 0 -and $_ -notin $busy -and ($_ + 1) -notin $busy
    } | Select-Object -First 1
    $Serial = "emulator-$port"
    $style = if ($Visible) { 'Normal' } else { 'Hidden' }
    Start-Process -FilePath $emulator -ArgumentList "-avd StashTV -port $port -gpu host -no-snapshot -read-only" -WindowStyle $style
}

& $adb -s $Serial wait-for-device
if ((& $adb -s $Serial emu avd name)[0] -cne 'StashTV') { return }
while ((& $adb -s $Serial shell getprop sys.boot_completed) -ne '1') {
    Start-Sleep -Milliseconds 500
}
if (-not $Reopen -and -not (Get-PlayerService)) {
    & "$root/scripts/Install-PippyPlayer.ps1" -Serial $Serial | Out-Host
}
& $adb -s $Serial shell appops set app.pippyplayer.tv SYSTEM_ALERT_WINDOW allow
& $adb -s $Serial shell am start -W -n app.pippyplayer.tv/.MainActivity | Out-Host
$screen = Read-PippyScreen
$start = $screen.SelectSingleNode('//node[@text="Start PippyPlayer"]')
if ($start.enabled -eq 'true') {
    $point = Get-ButtonCenter $start
    & $adb -s $Serial shell input tap @point
    $screen = Read-PippyScreen
}

$address = [uri]$screen.SelectSingleNode('//node[starts-with(@text,"http://")]').text
$target = "tcp:$($address.Port)"
$forward = Get-RemoteForward $target
$local = if ($forward) { ($forward -split '\s+')[1] } else {
    "tcp:$(& $adb -s $Serial forward tcp:0 $target)"
}
$stop = $screen.SelectSingleNode('//node[@text="Stop PippyPlayer" and @enabled="true"]')
$session = [pscustomobject]@{
    Serial = $Serial
    EmulatorPid = Get-TvProcessId
    BootId = & $adb -s $Serial shell cat /proc/sys/kernel/random/boot_id
    Service = Get-PlayerService
    Local = $local
    Target = $target
    PathHash = Get-RemoteHash $address
    StopPoint = Get-ButtonCenter $stop
}
New-Item -ItemType Directory -Path $records -Force | Out-Null
$session | ConvertTo-Json | Set-Content -LiteralPath "$records/$Serial.json"
Write-Host "StashTV $Serial booted, $local -> $target"
"http://127.0.0.1:$($local.Substring(4))$($address.PathAndQuery)"
