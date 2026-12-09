# Auto-detect ESP32 CH340 COM port, compile, and upload MedAlert firmware
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$sketch = Join-Path $root "firmware\medalert_esp32"
$acli = "C:\Program Files\Arduino IDE\resources\app\lib\backend\resources\arduino-cli.exe"
if (-not (Test-Path $acli)) { $acli = "arduino-cli" }

$portObj = Get-PnpDevice -Class Ports -PresentOnly | Where-Object { $_.FriendlyName -match "CH340|CP210|USB-SERIAL" } | Select-Object -First 1
if (-not $portObj -or $portObj.FriendlyName -notmatch "(COM\d+)") {
  Write-Error "No ESP32 USB-Serial COM port detected. Connect ESP32-CAM-MB via USB and retry."
}
$comPort = $Matches[1]
Write-Host "Detected ESP32 programmer on $comPort"

& $acli compile --fqbn esp32:esp32:esp32cam "$sketch"
& $acli upload -p $comPort --fqbn esp32:esp32:esp32cam "$sketch"
Write-Host "Firmware upload complete on $comPort!"
