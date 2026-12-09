# MedAlert — Edge AI Smart Medication Reminder & Monitoring System

> **Disclaimer:** MedAlert is an **educational college engineering project**, not a certified medical device. Self-reported intake confirmations do not verify physical pill ingestion, and Edge AI predictions (especially models trained on synthetic bootstrap data) are **not clinically validated**.

## Project Structure

- `firmware/medalert_esp32/` — Arduino C++ firmware for AI Thinker ESP32-CAM (115200 baud USB Serial, GPIO 33 Red LED, no Wi-Fi/Camera, brownout detector enabled).
- `hardware/` — Breadboard wiring, circuit schematic, ESP32-CAM pinout, and ESP32-CAM-MB diagrams (SVG + PNG) + [Hardware Assembly Guide](hardware/HARDWARE_ASSEMBLY_GUIDE.md).
- `frontend/` — Responsive HTML/CSS/JS dashboard with Web Serial API, IndexedDB, Web Audio alerts, Canvas charts, dark/light themes, and CSV/JSON export.
- `java-backend/` — Java 21 RMI server (`MedAlertServer`), `jSerialComm` USB manager, `PriorityQueue` scheduler, JDBC `DatabaseManager`, Weka J48 `EdgeAIEngine`, and localhost HTTP API bridge (`LocalApiServer`).
- `database/` — MySQL `medalert_db` schema, seed data, and `db.properties.example`.
- `edge-ai/` — Runtime directory for Weka `.model` and `.arff` artifacts.
- `docs/` — [Architecture & Diagrams](docs/ARCHITECTURE.md) and [Troubleshooting Guide](docs/TROUBLESHOOTING.md).
- `tests/` — `MedAlertTestSuite.java` automated test suite.
- `scripts/` — Windows PowerShell scripts for build, backend startup, and firmware upload.

## Operating Modes (Important: Exclusive COM Port Ownership)

1. **Mode A — Browser Direct Mode (GitHub Pages Ready)**
   - Uses **Web Serial API** (`Chrome` / `Edge`), **IndexedDB**, and browser-side scheduling/inference.
   - Zero backend required; works directly from GitHub Pages over `HTTPS`.
2. **Mode B — Full Java Integrated Mode**
   - Uses `LocalApiServer` (`127.0.0.1:8080`) → **Java RMI** → `PriorityQueue` + **MySQL** + **Weka J48 Edge AI** + **jSerialComm**.
   - Run `.\scripts\setup-windows.ps1` then `.\scripts\start-backend.ps1`.
   - Open `http://127.0.0.1:8080/` (local fallback) or connect from the dashboard Settings tab using the printed `API Auth Token`.

> **Switching Modes:** Only one mode may own the ESP32 COM port at a time. Always click **Disconnect** in Mode A before connecting in Mode B (and vice versa).

## Quick Start (Windows)

```powershell
# 1. Build Java 21 backend & tests
.\scripts\setup-windows.ps1

# 2. Run automated tests
java -cp "java-backend\lib\*;java-backend\out" MedAlertTestSuite

# 3. Flash ESP32-CAM (close Arduino IDE Serial Monitor first)
.\scripts\upload-firmware.ps1

# 4. Start Java RMI + Local API Server (Mode B)
.\scripts\start-backend.ps1
```
