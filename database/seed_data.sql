-- MedAlert Demonstration Seed Data
-- Clearly labeled for educational demonstration; NOT clinical data.

USE medalert_db;

INSERT INTO patients (patient_id, full_name, age, notes, preferred_grace_minutes)
VALUES (1, 'Demo Patient (Arjun Mehta)', 58, 'Educational demo profile - non-clinical sample', 15)
ON DUPLICATE KEY UPDATE full_name = VALUES(full_name);

INSERT INTO medicines (medicine_id, patient_id, medicine_name, dosage, schedule_time, frequency, instructions, is_active)
VALUES
  (1, 1, 'Metformin 500mg', '1 tablet', '08:00:00', 'DAILY', 'After breakfast with water', 1),
  (2, 1, 'Amlodipine 5mg', '1 tablet', '13:00:00', 'DAILY', 'After lunch', 1),
  (3, 1, 'Atorvastatin 10mg', '1 tablet', '21:00:00', 'DAILY', 'Before bedtime', 1)
ON DUPLICATE KEY UPDATE medicine_name = VALUES(medicine_name);

INSERT INTO medicine_history
  (medicine_id, medicine_name, prescribed_schedule, reminder_trigger_time, hardware_ack, user_confirmation_time, taken_status, response_delay_seconds, confirmation_note)
VALUES
  (1, 'Metformin 500mg', '08:00:00', DATE_SUB(NOW(), INTERVAL 3 DAY), 'ALERT_STARTED', DATE_ADD(DATE_SUB(NOW(), INTERVAL 3 DAY), INTERVAL 120 SECOND), 'USER_CONFIRMED_TAKEN', 120, 'Demo self-reported intake'),
  (2, 'Amlodipine 5mg', '13:00:00', DATE_SUB(NOW(), INTERVAL 3 DAY), 'ALERT_STARTED', NULL, 'MISSED', NULL, 'Demo missed after grace period'),
  (3, 'Atorvastatin 10mg', '21:00:00', DATE_SUB(NOW(), INTERVAL 2 DAY), 'ALERT_STARTED', DATE_ADD(DATE_SUB(NOW(), INTERVAL 2 DAY), INTERVAL 95 SECOND), 'USER_CONFIRMED_TAKEN', 95, 'Demo self-reported intake'),
  (1, 'Metformin 500mg', '08:00:00', DATE_SUB(NOW(), INTERVAL 1 DAY), 'ALERT_STARTED', DATE_ADD(DATE_SUB(NOW(), INTERVAL 1 DAY), INTERVAL 60 SECOND), 'USER_CONFIRMED_TAKEN', 60, 'Demo self-reported intake'),
  (2, 'Amlodipine 5mg', '13:00:00', DATE_SUB(NOW(), INTERVAL 1 DAY), 'ALERT_STARTED', NULL, 'MISSED', NULL, 'Demo missed after grace period');
