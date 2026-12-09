-- MedAlert Database Schema (MySQL 8.x)
-- Educational Medication Reminder & Monitoring System (Not a certified medical device)

CREATE DATABASE IF NOT EXISTS medalert_db
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE medalert_db;

-- 1. Patients Table
CREATE TABLE IF NOT EXISTS patients (
  patient_id INT AUTO_INCREMENT PRIMARY KEY,
  full_name VARCHAR(120) NOT NULL,
  age INT NULL,
  notes VARCHAR(500) NULL,
  preferred_grace_minutes INT NOT NULL DEFAULT 15,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB;

-- 2. Medicines Table
CREATE TABLE IF NOT EXISTS medicines (
  medicine_id INT AUTO_INCREMENT PRIMARY KEY,
  patient_id INT NOT NULL,
  medicine_name VARCHAR(150) NOT NULL,
  dosage VARCHAR(80) NOT NULL,
  schedule_time TIME NOT NULL,
  frequency VARCHAR(60) NOT NULL DEFAULT 'DAILY',
  instructions VARCHAR(255) NULL,
  is_active TINYINT(1) NOT NULL DEFAULT 1,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_medicines_patient
    FOREIGN KEY (patient_id) REFERENCES patients(patient_id)
    ON DELETE CASCADE
) ENGINE=InnoDB;

-- 3. Reminders Table (Synced with Java PriorityQueue)
CREATE TABLE IF NOT EXISTS reminders (
  reminder_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  medicine_id INT NOT NULL,
  medicine_name VARCHAR(150) NOT NULL,
  scheduled_at DATETIME NOT NULL,
  status ENUM('PENDING', 'TRIGGERED', 'TAKEN', 'MISSED', 'CANCELLED') NOT NULL DEFAULT 'PENDING',
  is_ai_recommended TINYINT(1) NOT NULL DEFAULT 0,
  triggered_at DATETIME NULL,
  hardware_ack VARCHAR(120) NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uq_medicine_scheduled (medicine_id, scheduled_at),
  INDEX idx_reminders_status_time (status, scheduled_at),
  CONSTRAINT fk_reminders_medicine
    FOREIGN KEY (medicine_id) REFERENCES medicines(medicine_id)
    ON DELETE CASCADE
) ENGINE=InnoDB;

-- 4. Medicine History Table
-- Note: Taken status reflects SELF-REPORTED user confirmation, NOT physical pill ingestion verification.
CREATE TABLE IF NOT EXISTS medicine_history (
  history_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  reminder_id BIGINT NULL,
  medicine_id INT NOT NULL,
  medicine_name VARCHAR(150) NOT NULL,
  prescribed_schedule TIME NOT NULL,
  reminder_trigger_time DATETIME NOT NULL,
  hardware_ack VARCHAR(120) NULL,
  user_confirmation_time DATETIME NULL,
  taken_status ENUM('USER_CONFIRMED_TAKEN', 'MISSED', 'SKIPPED') NOT NULL,
  response_delay_seconds INT NULL,
  confirmation_note VARCHAR(255) DEFAULT 'Self-reported via MedAlert UI (not clinically verified)',
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_history_med_time (medicine_id, reminder_trigger_time),
  CONSTRAINT fk_history_reminder
    FOREIGN KEY (reminder_id) REFERENCES reminders(reminder_id)
    ON DELETE SET NULL,
  CONSTRAINT fk_history_medicine
    FOREIGN KEY (medicine_id) REFERENCES medicines(medicine_id)
    ON DELETE CASCADE
) ENGINE=InnoDB;

-- 5. Edge AI Predictions Table
CREATE TABLE IF NOT EXISTS ai_predictions (
  prediction_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  medicine_id INT NOT NULL,
  hour_of_day TINYINT NOT NULL,
  day_of_week TINYINT NOT NULL,
  prior_missed_count INT NOT NULL,
  avg_delay_seconds DOUBLE NOT NULL,
  recent_adherence_rate DOUBLE NOT NULL,
  prior_reminder_freq INT NOT NULL,
  predicted_risk ENUM('LOW', 'MEDIUM', 'HIGH', 'INSUFFICIENT_DATA') NOT NULL,
  confidence_score DOUBLE NOT NULL DEFAULT 0.0,
  recommend_extra_reminder TINYINT(1) NOT NULL DEFAULT 0,
  model_version VARCHAR(64) NOT NULL,
  is_synthetic_training TINYINT(1) NOT NULL DEFAULT 1,
  predicted_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_ai_medicine
    FOREIGN KEY (medicine_id) REFERENCES medicines(medicine_id)
    ON DELETE CASCADE
) ENGINE=InnoDB;

-- 6. Hardware Logs Table
CREATE TABLE IF NOT EXISTS hardware_logs (
  log_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  com_port VARCHAR(32) NOT NULL,
  command_sent VARCHAR(120) NOT NULL,
  response_received VARCHAR(200) NULL,
  status ENUM('OK', 'TIMEOUT', 'ERROR', 'DISCONNECTED') NOT NULL,
  logged_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;
