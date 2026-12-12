#requires -Version 7.4
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
Set-StrictMode -Version Latest
$adb = "$env:ANDROID_HOME/platform-tools/adb.exe"
$root = (Resolve-Path "$PSScriptRoot/../../../..").Path
$records = Join-Path $root 'artifacts/android-tv'

function Get-TvSerial {
    param([string]$Selected)
    foreach ($line in (& $adb devices -l)) {
        if ($line -match '^(emulator-\d+)\s+device\s') {
            $device = $Matches[1]
            if ($Selected -and $device -ne $Selected) { continue }
            if ((& $adb -s $device emu avd name)[0] -ceq 'StashTV') { $device }
        }
    }
}

function Get-PlayerService {
    & $adb -s $Serial shell dumpsys activity services app.pippyplayer.tv |
        Select-String 'ServiceRecord\{\w+ u\d+ app\.pippyplayer\.tv/\.PlayerService\b' |
        ForEach-Object { $_.Matches[0].Value }
}

function Get-TvProcessId {
    $port = $Serial.Substring('emulator-'.Length)
    Get-NetTCPConnection -State Listen -LocalPort $port |
        Select-Object -ExpandProperty OwningProcess -Unique
}

function Read-PippyScreen {
    $dump = & $adb -s $Serial exec-out uiautomator dump /dev/tty
    [xml]($dump -replace 'UI hierchary dumped to:.*', '')
}

function Get-ButtonCenter {
    param([System.Xml.XmlElement]$Button)
    $left, $top, $right, $bottom = [regex]::Matches($Button.bounds, '\d+').Value
    ([int]$left + [int]$right) -shr 1
    ([int]$top + [int]$bottom) -shr 1
}

function Get-RemoteForward {
    param([string]$Target)
    & $adb forward --list | Where-Object {
        $device, $local, $remote = $_ -split '\s+'
        $device -eq $Serial -and $remote -eq $Target -and $local -like 'tcp:*'
    } | Select-Object -First 1
}

function Get-RemoteHash {
    param([uri]$Address)
    $bytes = [Text.Encoding]::UTF8.GetBytes($Address.PathAndQuery)
    [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))
}
