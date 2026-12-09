# MedAlert System Architecture & Design

## 1. Dual-Mode System Architecture

```mermaid
flowchart LR
  subgraph Browser["Web Frontend (GitHub Pages / Local Fallback)"]
    UI["MedAlert Dashboard (HTML/CSS/JS)"]
    WS["Web Serial API (Mode A)"]
    IDB["IndexedDB Storage (Mode A)"]
  end

  subgraph JavaBackend["Local Java 21 Backend (Mode B)"]
    API["LocalApiServer (127.0.0.1:8080)"]
    RMI["MedAlertServer / Java RMI (127.0.0.1:1099)"]
    PQ["ReminderScheduler (PriorityQueue)"]
    AI["EdgeAIEngine (Weka J48)"]
    DB["DatabaseManager (JDBC)"]
    SER["SerialManager (jSerialComm)"]
  end

  subgraph DataAndHW["Local Database & ESP32 Hardware"]
    MYSQL[("MySQL medalert_db")]
    ESP["AI Thinker ESP32-CAM + MB (115200 baud)"]
  end

  UI -->|Mode A Direct| WS
  WS -->|USB COM Port| ESP
  UI <-->|Mode A| IDB

  UI -->|Mode B HTTP + Token| API
  API -->|Java RMI| RMI
  RMI --> PQ
  RMI --> AI
  RMI --> DB
  RMI --> SER
  DB <--> MYSQL
  SER -->|USB COM Port| ESP
```

## 2. UML Class Diagram

```mermaid
classDiagram
  class MedAlertService {
    <<interface>>
    +pingServer() String
    +getMedicines() List~Medicine~
    +getUpcomingReminders() List~Reminder~
    +confirmMedicineTaken(long id) boolean
    +sendHardwareCommand(String cmd) String
    +getAiInsights(int medId) Map
  }
  class MedAlertServiceImpl {
    -DatabaseManager db
    -SerialManager serial
    -ReminderScheduler scheduler
    -EdgeAIEngine ai
  }
  class ReminderScheduler {
    -PriorityQueue~Reminder~ queue
    -Set~String~ activeKeys
    +insertReminder(Reminder r) boolean
    +peekNextReminder() Reminder
    +confirmTaken(long id) boolean
  }
  class EdgeAIEngine {
    -Classifier classifier
    +trainModel(boolean synth) Map
    +predictRisk(int medId) Map
  }
  class SerialManager {
    -SerialPort activePort
    +autoDetectEsp32Port() String
    +sendCommand(String cmd) String
  }
  class DatabaseManager {
    +getAllMedicines() List~Medicine~
    +recordHistory(Reminder r, String status, Integer delay) void
  }

  MedAlertService <|.. MedAlertServiceImpl
  MedAlertServiceImpl --> ReminderScheduler
  MedAlertServiceImpl --> EdgeAIEngine
  MedAlertServiceImpl --> SerialManager
  MedAlertServiceImpl --> DatabaseManager
```

## 3. Database ER Diagram (`medalert_db`)

```mermaid
erDiagram
  PATIENTS ||--o{ MEDICINES : has
  MEDICINES ||--o{ REMINDERS : schedules
  MEDICINES ||--o{ MEDICINE_HISTORY : logs
  REMINDERS ||--o{ MEDICINE_HISTORY : records
  MEDICINES ||--o{ AI_PREDICTIONS : evaluates

  PATIENTS {
    int patient_id PK
    varchar full_name
    int age
    int preferred_grace_minutes
  }
  MEDICINES {
    int medicine_id PK
    int patient_id FK
    varchar medicine_name
    varchar dosage
    time schedule_time
  }
  REMINDERS {
    bigint reminder_id PK
    int medicine_id FK
    datetime scheduled_at
    enum status
    tinyint is_ai_recommended
  }
  MEDICINE_HISTORY {
    bigint history_id PK
    bigint reminder_id FK
    int medicine_id FK
    enum taken_status
    int response_delay_seconds
  }
  AI_PREDICTIONS {
    bigint prediction_id PK
    int medicine_id FK
    enum predicted_risk
    double confidence_score
  }
  HARDWARE_LOGS {
    bigint log_id PK
    varchar com_port
    varchar command_sent
    varchar response_received
  }
```

## 4. Reminder Execution Workflow

```mermaid
flowchart TD
  A["User adds medicine & schedule"] --> B["Stored in MySQL / IndexedDB"]
  B --> C["Inserted into PriorityQueue (sorted by scheduledAt)"]
  C --> D["Scheduler tick detects due reminder"]
  D --> E["Send ALERT over USB Serial (115200 baud)"]
  E --> F["ESP32 blinks GPIO 33 Red LED + Browser plays chime"]
  F --> G{"User confirms within grace period?"}
  G -->|Yes| H["Send STOP, record USER_CONFIRMED_TAKEN + delay"]
  G -->|No| I["Send STOP, record MISSED"]
  H --> J["Edge AI (Weka J48) evaluates adherence risk"]
  I --> J
  J --> K["Recommend optional +10m extra reminder if MEDIUM/HIGH"]
```

## 5. PriorityQueue Data Structure & Complexity

`ReminderScheduler` uses a binary min-heap (`java.util.PriorityQueue<Reminder>`) guarded by a `ReentrantLock`, paired with a `HashSet<String>` (`medicineId@yyyy-MM-ddTHH:mm`) to prevent duplicate reminders.

| Operation | Time Complexity | Notes |
|---|---|---|
| Peek next due reminder (`peekNextReminder`) | `O(1)` | Root of min-heap is always the earliest `scheduledAt`. |
| Insert reminder (`insertReminder`) | `O(log n)` | `HashSet` duplicate check is `O(1)` amortized; heap sift-up is `O(log n)`. |
| Execute due reminder (`poll` + re-insert) | `O(log n)` | Pops earliest reminder and updates state. |
| Remove / Update reminder | `O(n)` | Linear scan by `reminderId` followed by `O(log n)` heapify. |
| Restart recovery (`restorePendingReminders`) | `O(k log k)` | Loads `k` pending reminders from DB; marks overdue ones `MISSED`. |
