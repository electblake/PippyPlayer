#requires -Version 7.4
[CmdletBinding()]
param(
    [string]$Serial,
    [switch]$KeepEmulator,
    [switch]$InspectScreen
)

. "$PSScriptRoot/../../start-this/scripts/AndroidTv.ps1"
$devices = @(Get-TvSerial -Selected $Serial)
if ($devices.Count -eq 0) { 'No matching connected StashTV'; return }
if ($devices.Count -gt 1) { $devices; return }
$Serial = $devices[0]
$file = "$records/$Serial.json"
$session = if (Test-Path -LiteralPath $file) {
    Get-Content -Raw -LiteralPath $file | ConvertFrom-Json
}
$service = Get-PlayerService
$recorded = $null -ne $session -and $session.Serial -eq $Serial -and
    $session.BootId -eq (& $adb -s $Serial shell cat /proc/sys/kernel/random/boot_id) -and
    (-not $service -or $service -eq $session.Service)

if (-not $KeepEmulator) {
    $emulatorPid = if ($recorded) { $session.EmulatorPid } else { Get-TvProcessId }
    $process = Get-Process -Id $emulatorPid
}

$forward = $null
if ($service) {
    & $adb -s $Serial shell am start -W -n app.pippyplayer.tv/.MainActivity | Write-Verbose
    # Android reports a hot launch before the TV Home transition accepts taps.
    Start-Sleep -Milliseconds 500
}
if ($recorded -and -not ($InspectScreen -and $service)) {
    $point = $session.StopPoint
    $hash = $session.PathHash
    $forward = & $adb forward --list | Where-Object { $_ -eq "$Serial $($session.Local) $($session.Target)" }
} elseif ($service) {
    $screen = Read-PippyScreen
    $address = [uri]$screen.SelectSingleNode('//node[starts-with(@text,"http://")]').text
    $point = Get-ButtonCenter $screen.SelectSingleNode('//node[@text="Stop PippyPlayer" and @enabled="true"]')
    $hash = Get-RemoteHash $address
    $forward = Get-RemoteForward "tcp:$($address.Port)"
}

if ($service) {
    & $adb -s $Serial shell input tap @point
    $deadline = [Threading.CancellationTokenSource]::new(10000)
    while (Get-PlayerService) {
        $deadline.Token.ThrowIfCancellationRequested()
        Start-Sleep -Milliseconds 100
    }
    $deadline.Dispose()
}
& $adb -s $Serial shell am force-stop app.pippyplayer.tv
if ($forward) {
    $local = ($forward -split '\s+')[1]
    & $adb -s $Serial forward --remove $local
    & $adb forward --list | Select-String -SimpleMatch $forward
    [ordered]@{ origin = "http://127.0.0.1:$($local.Substring(4))"; hash = $hash } | ConvertTo-Json -Compress
}
& $adb -s $Serial shell ps -A | Select-String 'app\.pippyplayer\.tv'
if (-not $KeepEmulator) {
    & $adb -s $Serial emu kill
    $process | Wait-Process
    while ((& $adb devices -l) -match "^$Serial\s") { Start-Sleep -Milliseconds 200 }
    "StashTV $Serial exited"
} else {
    "StashTV $Serial kept running"
}
if ($session) { Remove-Item -LiteralPath $file }
