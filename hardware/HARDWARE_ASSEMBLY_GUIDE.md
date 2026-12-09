# MedAlert Hardware Assembly Guide

> **Safety Notice:** MedAlert is an educational medication reminder system, **not a certified medical device**. Always follow electrical safety practices when working with USB-powered microcontrollers.

## 1. Available Components & Safety Assessment

| Component | Status in MedAlert | Safety & Electrical Notes |
|---|---|---|
| **AI Thinker ESP32-CAM** | **Required (Core)** | Powered via 5V USB through the MB board. Camera and Wi-Fi are **disabled in firmware** to keep peak current < 80 mA and prevent brownouts. |
| **ESP32-CAM-MB Programmer** | **Required (Core)** | Provides CH340G USB-to-UART bridge, 5V power routing, and auto-reset (`IO0`/`RST`) circuitry. |
| **Onboard Red LED (GPIO 33)** | **Active Visual Alert** | Active **LOW** (`LOW` = ON, `HIGH` = OFF) with an onboard ~1 kΩ series resistor. Safe, low-power (~2–3 mA). |
| **External LED (GPIO 14)** | **Active Visual Alert** | **MUST use a 220 Ω–330 Ω current-limiting resistor in series** (`GPIO 14 → Resistor → LED Anode (+) → LED Cathode (-) → GND`). Active **HIGH**. |
| **Active Buzzer (GPIO 13)** | **Active Audio Alert (Verify Specs)** | Connect directly to `GPIO 13 (+)` and `GND (-)` **only if it is a 3.3V active piezo buzzer drawing < 12 mA**. If 5V/high-current/magnetic, use an NPN transistor driver (e.g., 2N2222 + 1 kΩ base resistor + flyback diode) or rely on browser Web Audio chimes. |
| **Onboard Flash LED (GPIO 4)** | **Disabled (Do Not Use)** | High-current white LED that causes voltage dips and triggers the ESP32 brownout detector over USB. |
| **Breadboard & Jumper Wires** | **Required for External LED/Buzzer** | Connects `GPIO 14`, `GPIO 13`, and `GND` cleanly without short circuits. |
| **Micro-USB Cable & Windows Laptop** | **Required (Core)** | Supplies 5V power and 115200-baud serial communication. Use a data-capable Micro-USB cable. |

---

## 2. Diagrams

- **USB Programmer Connection:** ![ESP32-CAM-MB Connection](esp32-cam-mb-connection.png) ([SVG](esp32-cam-mb-connection.svg))
- **ESP32-CAM Pinout & Safety Map:** ![ESP32-CAM Pinout](esp32-cam-pinout.png) ([SVG](esp32-cam-pinout.svg))
- **Breadboard & Component Placement:** ![Breadboard Wiring](breadboard-wiring.png) ([SVG](breadboard-wiring.svg))
- **Circuit Schematic:** ![Circuit Schematic](circuit-schematic.png) ([SVG](circuit-schematic.svg))

---

## 3. Pin-to-Pin Connection Table

| ESP32-CAM Pin | Connected To | Function | Notes |
|---|---|---|---|
| `5V` / `GND` / `U0T` / `U0R` / `IO0` | `ESP32-CAM-MB` Socket | Power & 115200-baud USB Serial | Seated directly on the MB programmer board. |
| `GPIO 33` | *Onboard Red LED* | Secondary Status LED | Active **LOW**. |
| `GPIO 14` | `220 Ω–330 Ω Resistor` → `External LED (+)` | Primary External Visual Alert | Active **HIGH**; LED Cathode (`-`, flat side) connects to `GND` rail. |
| `GPIO 13` | `3.3V Active Buzzer (+)` | Audio Alert | Active **HIGH**; Buzzer `(-)` connects to `GND` rail (< 12 mA only). |
| `GND` | Breadboard Blue `(-)` Rail | Common Ground | Shared return path for External LED and Buzzer. |

### Pins Explicitly Avoided
- `GPIO 4`: High-current white flash LED — causes USB brownout resets.
- `GPIO 0`, `GPIO 2`, `GPIO 12`, `GPIO 15`: ESP32 boot-strapping pins — external loads can prevent booting.
- `GPIO 16`: PSRAM / UART2 on AI Thinker ESP32-CAM.

---

## 4. Step-by-Step Assembly Instructions

1. **Seat ESP32-CAM onto ESP32-CAM-MB:** Align `5V`, `GND`, `U0T`, and `U0R` pins with the MB socket (Micro-USB facing away from camera).
2. **Establish Common Ground:** Run a black jumper wire from an ESP32 `GND` pin to the breadboard's blue `(-)` rail.
3. **Wire External LED (with Resistor):**
   - Run a green jumper wire from `GPIO 14` to an empty breadboard row.
   - Insert a **220 Ω–330 Ω resistor** from that row to the next row.
   - Insert the LED's **long leg (Anode `+`)** into the resistor's output row, and the **short leg / flat side (Cathode `-`)** into the blue `GND (-)` rail.
4. **Wire Active Buzzer (After Verifying 3.3V / <12 mA & Polarity):**
   - Run a blue jumper wire from `GPIO 13` to the buzzer's **positive (`+`)** pin.
   - Connect the buzzer's **negative (`-`)** pin to the blue `GND (-)` rail.
5. **Connect USB & Verify:** Plug the Micro-USB cable into your Windows laptop and confirm `USB-SERIAL CH340 (COMx)` in Device Manager.
