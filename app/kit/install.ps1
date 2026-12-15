[CmdletBinding()]
param(
    [string]$Apk = (Join-Path $PSScriptRoot 'RehearseCam.apk'),
    [string]$Model,
    [string]$Serial,
    [string]$Adb = 'adb'
)
$ErrorActionPreference = 'Stop'
$target = if ($Serial) { @('-s', $Serial) } else { @() }
function Invoke-Adb([string[]]$Arguments) {
    & $Adb @target @Arguments
    if ($LASTEXITCODE -ne 0) { throw "adb failed ($LASTEXITCODE)" }
}
if (!(Test-Path -LiteralPath $Apk -PathType Leaf)) { throw "APK missing: $Apk" }
if ($Model -and (Get-FileHash -LiteralPath $Model -Algorithm SHA256).Hash -ne '3BBD6AF6E175FEC302CF1A0EBBBF13A0DD15A446215E20ABEC980042D9F27415') {
    throw 'Gemma E2B checksum mismatch.'
}
Invoke-Adb @('get-state')
Invoke-Adb @('install','-r',$Apk)
if ($Model) {
    $directory = '/sdcard/Android/data/com.rehearsecam.app/files'
    Invoke-Adb @('shell','mkdir','-p',$directory)
    Invoke-Adb @('push',$Model,"$directory/director.partial")
    Invoke-Adb @('shell','mv',"$directory/director.partial","$directory/director.litertlm")
    Invoke-Adb @('shell','am','force-stop','com.rehearsecam.app')
}
Invoke-Adb @('shell','am','start','-n','com.rehearsecam.app/.MainActivity')
