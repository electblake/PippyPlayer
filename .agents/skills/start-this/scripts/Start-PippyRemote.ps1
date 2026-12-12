#requires -Version 7.4
param([Parameter(Mandatory)][string]$Serial)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
Set-StrictMode -Version Latest
$adb = "$env:ANDROID_HOME/platform-tools/adb.exe"

function Read-PippyScreen {
    $dump = & $adb -s $Serial exec-out uiautomator dump /dev/tty
    [xml]($dump -replace 'UI hierchary dumped to:.*', '')
}

& $adb -s $Serial shell am start -W -n app.pippyplayer.tv/.MainActivity | Out-Host
$screen = Read-PippyScreen
$start = $screen.SelectSingleNode('//node[@text="Start PippyPlayer"]')
if ($start.enabled -eq 'true') {
    $left, $top, $right, $bottom = [regex]::Matches($start.bounds, '\d+').Value
    $x = ([int]$left + [int]$right) -shr 1
    $y = ([int]$top + [int]$bottom) -shr 1
    & $adb -s $Serial shell input tap $x $y
    $screen = Read-PippyScreen
}

$address = [uri]$screen.SelectSingleNode('//node[starts-with(@text,"http://")]').text
$target = "tcp:$($address.Port)"
$forward = & $adb forward --list | Where-Object {
    $device, $local, $remote = $_ -split '\s+'
    $device -eq $Serial -and $remote -eq $target -and $local -like 'tcp:*'
} | Select-Object -First 1
if ($forward) {
    $port = ($forward -split '\s+')[1].Substring(4)
} else {
    $port = & $adb -s $Serial forward tcp:0 $target
}
"http://127.0.0.1:$port$($address.PathAndQuery)"
