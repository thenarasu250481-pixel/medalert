# MedAlert Windows Setup & Build Script
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$out = Join-Path $root "java-backend\out"
$lib = Join-Path $root "java-backend\lib\*"
New-Item -ItemType Directory -Force -Path $out | Out-Null

Write-Host "Compiling MedAlert Java 21 backend..."
$sources = Get-ChildItem (Join-Path $root "java-backend\src") -Filter "*.java" -Recurse | ForEach-Object { $_.FullName }
& javac --release 21 -cp "$lib" -d "$out" $sources

Write-Host "Compiling MedAlert Test Suite..."
& javac --release 21 -cp "$lib;$out" -d "$out" (Join-Path $root "tests\MedAlertTestSuite.java")

Write-Host "Build complete! Run .\scripts\start-backend.ps1 to start the Java RMI & HTTP API server."
