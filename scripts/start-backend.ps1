# Start MedAlert Java 21 RMI Server & Local HTTP API Bridge
param(
  [int]$RmiPort = 1099,
  [int]$HttpPort = 8080
)
$root = Split-Path -Parent $PSScriptRoot
$cp = (Join-Path $root "java-backend\lib\*") + ";" + (Join-Path $root "java-backend\out")
Push-Location $root
& java "-Dmedalert.rmi.port=$RmiPort" "-Dmedalert.http.port=$HttpPort" -cp "$cp" com.medalert.rmi.MedAlertServer
Pop-Location
