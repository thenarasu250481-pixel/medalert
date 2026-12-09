/**
 * MedAlert - ESP32-CAM Firmware (USB Serial Mode)
 * Board: AI Thinker ESP32-CAM + ESP32-CAM-MB
 *
 * Pin Assignments (Boot-Strap & Brownout Safe):
 * - GPIO 33 : Onboard Red Status LED (Active LOW: LOW = ON, HIGH = OFF)
 * - GPIO 14 : External LED via 220-330 ohm resistor to GND (Active HIGH)
 * - GPIO 13 : Low-current 3.3V Active Buzzer (+) to GND (-) (Active HIGH, <12mA)
 * - GPIO 4  : High-current White Flash LED (Explicitly kept OFF / LOW)
 *
 * Design Constraints:
 * - No Wi-Fi, no Bluetooth, no Camera initialization (low-power, brownout-safe).
 * - Brownout detector remains ENABLED (hardware protection preserved).
 * - Non-blocking LED & buzzer pulsing via millis() so STOP interrupts immediately.
 */

#include <Arduino.h>

// Hardware pin definitions for AI Thinker ESP32-CAM
constexpr uint8_t LED_STATUS_PIN = 33; // Onboard Red LED (Active LOW)
constexpr uint8_t EXT_LED_PIN    = 14; // External LED + 220-330 ohm resistor (Active HIGH)
constexpr uint8_t BUZZER_PIN     = 13; // 3.3V low-current active buzzer (Active HIGH)
constexpr uint8_t FLASH_LED_PIN  = 4;  // High-current White Flash LED (Keep OFF)

constexpr unsigned long SERIAL_BAUD       = 115200;
constexpr unsigned long ALERT_DURATION_MS = 20000; // 20s alert cycle unless stopped
constexpr unsigned long ALERT_BLINK_MS    = 250;   // Fast blink/beep cadence during active alert
constexpr unsigned long TEST_DURATION_MS  = 3000;  // 3s self-test cycle
constexpr unsigned long TEST_BLINK_MS     = 200;
constexpr size_t MAX_CMD_LEN              = 64;

enum class AlertState {
  IDLE,
  ALERTING,
  TESTING
};

AlertState currentState = AlertState::IDLE;
bool alertOutputOn = false;
unsigned long stateStartMs = 0;
unsigned long lastBlinkToggleMs = 0;
unsigned long activeDurationMs = 0;
unsigned long activeBlinkIntervalMs = ALERT_BLINK_MS;

char cmdBuffer[MAX_CMD_LEN];
size_t cmdIndex = 0;

void setAlertOutputs(bool on) {
  alertOutputOn = on;
  // GPIO 33 is Active LOW on AI Thinker ESP32-CAM
  digitalWrite(LED_STATUS_PIN, on ? LOW : HIGH);
  // External LED (GPIO 14) and Buzzer (GPIO 13) are Active HIGH
  digitalWrite(EXT_LED_PIN, on ? HIGH : LOW);
  digitalWrite(BUZZER_PIN, on ? HIGH : LOW);
}

void stopAlertImmediate(const char* ackMessage) {
  currentState = AlertState::IDLE;
  setAlertOutputs(false);
  Serial.println(ackMessage);
}

void startBlinkCycle(AlertState newState, unsigned long durationMs, unsigned long blinkMs, const char* ackMessage) {
  currentState = newState;
  stateStartMs = millis();
  lastBlinkToggleMs = stateStartMs;
  activeDurationMs = durationMs;
  activeBlinkIntervalMs = blinkMs;
  setAlertOutputs(true);
  Serial.println(ackMessage);
}

void handleCommand(const char* rawCmd) {
  String cmd(rawCmd);
  cmd.trim();
  cmd.toUpperCase();

  if (cmd.length() == 0) {
    return;
  }

  if (cmd == "PING") {
    Serial.println("PONG");
  } else if (cmd == "ALERT" || cmd.startsWith("ALERT ")) {
    startBlinkCycle(AlertState::ALERTING, ALERT_DURATION_MS, ALERT_BLINK_MS, "ALERT_STARTED");
  } else if (cmd == "STOP") {
    stopAlertImmediate("ALERT_STOPPED");
  } else if (cmd == "TEST") {
    startBlinkCycle(AlertState::TESTING, TEST_DURATION_MS, TEST_BLINK_MS, "TEST_STARTED");
  } else if (cmd == "RESET_ALERT") {
    stopAlertImmediate("ALERT_RESET");
  } else if (cmd == "STATUS") {
    unsigned long now = millis();
    const char* stateStr = (currentState == AlertState::ALERTING) ? "ALERTING"
                         : (currentState == AlertState::TESTING)  ? "TESTING"
                                                                  : "IDLE";
    unsigned long remaining = 0;
    if (currentState != AlertState::IDLE && (now - stateStartMs) < activeDurationMs) {
      remaining = activeDurationMs - (now - stateStartMs);
    }
    Serial.print("STATUS:");
    Serial.print(stateStr);
    Serial.print("|LED=");
    Serial.print(alertOutputOn ? "ON" : "OFF");
    Serial.print("|BUZZER=");
    Serial.print(alertOutputOn ? "ON" : "OFF");
    Serial.print("|REMAINING_MS=");
    Serial.print(remaining);
    Serial.print("|UPTIME_MS=");
    Serial.println(now);
  } else {
    Serial.print("ERROR_INVALID_COMMAND:");
    Serial.println(cmd);
  }
}

void pollSerialCommands() {
  while (Serial.available() > 0) {
    char c = static_cast<char>(Serial.read());
    if (c == '\r') {
      continue;
    }
    if (c == '\n') {
      cmdBuffer[cmdIndex] = '\0';
      handleCommand(cmdBuffer);
      cmdIndex = 0;
    } else if (cmdIndex < MAX_CMD_LEN - 1) {
      cmdBuffer[cmdIndex++] = c;
    } else {
      cmdIndex = 0;
      Serial.println("ERROR_COMMAND_TOO_LONG");
    }
  }
}

void updateAlertStateMachine() {
  if (currentState == AlertState::IDLE) {
    return;
  }

  unsigned long now = millis();
  if (now - stateStartMs >= activeDurationMs) {
    AlertState finishedState = currentState;
    currentState = AlertState::IDLE;
    setAlertOutputs(false);
    if (finishedState == AlertState::TESTING) {
      Serial.println("TEST_COMPLETED");
    } else {
      Serial.println("ALERT_COMPLETED");
    }
    return;
  }

  if (now - lastBlinkToggleMs >= activeBlinkIntervalMs) {
    lastBlinkToggleMs = now;
    setAlertOutputs(!alertOutputOn);
  }
}

void setup() {
  // Explicitly keep high-power Flash LED off
  pinMode(FLASH_LED_PIN, OUTPUT);
  digitalWrite(FLASH_LED_PIN, LOW);

  // Configure Onboard LED (Active LOW), External LED (GPIO 14), and Buzzer (GPIO 13)
  pinMode(LED_STATUS_PIN, OUTPUT);
  pinMode(EXT_LED_PIN, OUTPUT);
  pinMode(BUZZER_PIN, OUTPUT);
  setAlertOutputs(false);

  Serial.begin(SERIAL_BAUD);
  delay(250);

  // Quick boot indicator (GPIO 33 + GPIO 14 + brief chirp)
  setAlertOutputs(true);
  delay(120);
  setAlertOutputs(false);

  Serial.println("MEDALERT_READY");
}

void loop() {
  pollSerialCommands();
  updateAlertStateMachine();
  delay(5);
}
