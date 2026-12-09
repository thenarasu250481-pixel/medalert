# MedAlert Troubleshooting Guide

## 1. `PermissionError(13, 'Access is denied')` / COM Port Busy or Missing
- **Cause:** Only one application can open a Windows COM port (`COM5`, `COM6`, etc.) at a time. Common culprits: Arduino IDE Serial Monitor, another browser tab using Web Serial, or `MedAlertServer` (Mode B).
- **Fix:**
  1. Close Arduino IDE / Serial Monitor before flashing or connecting.
  2. If switching between **Mode A (Web Serial)** and **Mode B (Java RMI)**, click **Disconnect** in the active mode first.
  3. Never hardcode `COM5` or `COM6`; `SerialManager` and `scripts/upload-firmware.ps1` auto-detect CH340/CP210 ports dynamically.

## 2. ESP32 Brownout Detector Triggered (`Brownout detector was triggered`)
- **Cause:** High current draw on USB 5V (e.g., turning on the GPIO 4 white flash LED or initializing Wi-Fi/Camera on a weak USB cable/port).
- **Fix (Preserving Hardware Protection):**
  - **Never disable the brownout detector.**
  - MedAlert keeps Wi-Fi, Bluetooth, and Camera completely uninitialized, explicitly drives `GPIO 4` LOW, and uses only the low-power onboard `GPIO 33` Red LED (~2–3 mA).
  - Use a short, data-rated Micro-USB cable plugged directly into a laptop USB port (avoid unpowered USB hubs).

## 3. RMI Port `1099` Already in Use (`ExportException: Port already in use: 1099`)
- **Fix:** `MedAlertServer` automatically probes from the requested port (`1099`) upward (`1100`, `1101`, ...) via `MedAlertServer.findAvailablePort()` and binds to the first free localhost port. You can also specify `-Dmedalert.rmi.port=1199`.

## 4. `jSerialComm` Import / JPMS Module Errors in Java 21
- **Cause:** Mixing a `module-info.java` file with automatic modules when compiling in Eclipse or `javac`.
- **Fix:** Compile and run on the standard classpath (no `module-info.java`), e.g.:
  ```powershell
  javac --release 21 -cp "java-backend/lib/*" -d java-backend/out ...
  ```

## 5. GitHub Pages (`HTTPS`) Blocked from Calling Local Java API (`http://127.0.0.1:8080`)
- **Cause:** Some browsers enforce Private Network Access / Mixed Content restrictions when an `https://` page fetches `http://127.0.0.1:8080`.
- **Fix:**
  - Use **Mode A (Browser Direct)** on GitHub Pages (`Web Serial API` + `IndexedDB`), OR
  - For **Mode B (Full Java RMI + MySQL + Weka)**, open the built-in local fallback served by `LocalApiServer` at `http://127.0.0.1:8080/`.
