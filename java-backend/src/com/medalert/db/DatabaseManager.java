package com.medalert.db;

import com.medalert.model.Medicine;
import com.medalert.model.Reminder;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Time;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * JDBC DatabaseManager for MySQL medalert_db using PreparedStatements.
 * Includes a safe local in-memory fallback when MySQL Server is not yet running.
 */
public class DatabaseManager {
    private String jdbcUrl;
    private String dbUser;
    private String dbPassword;
    private boolean mysqlAvailable = false;
    private String connectionNote = "Not initialized";

    // Fallback storage when MySQL is offline (for demo & unit testing)
    private final List<Medicine> fallbackMedicines = new CopyOnWriteArrayList<>();
    private final List<Reminder> fallbackReminders = new CopyOnWriteArrayList<>();
    private final List<Map<String, Object>> fallbackHistory = new CopyOnWriteArrayList<>();
    private final AtomicInteger medSeq = new AtomicInteger(100);
    private final AtomicLong remSeq = new AtomicLong(1000);

    public DatabaseManager() {
        loadConfig();
        testConnection();
        if (!mysqlAvailable) {
            seedFallbackDemoData();
        }
    }

    private void loadConfig() {
        Properties props = new Properties();
        Path propFile = Path.of("database", "db.properties");
        if (Files.exists(propFile)) {
            try (FileInputStream fis = new FileInputStream(propFile.toFile())) {
                props.load(fis);
            } catch (Exception ignored) {}
        }
        this.jdbcUrl = System.getenv().getOrDefault("MEDALERT_DB_URL",
                props.getProperty("db.url", "jdbc:mysql://localhost:3306/medalert_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"));
        this.dbUser = System.getenv().getOrDefault("MEDALERT_DB_USER",
                props.getProperty("db.user", "root"));
        this.dbPassword = System.getenv().getOrDefault("MEDALERT_DB_PASSWORD",
                props.getProperty("db.password", ""));
    }

    public final boolean testConnection() {
        Path propFile = Path.of("database", "db.properties");
        if (!Files.exists(propFile) && System.getenv("MEDALERT_DB_URL") == null) {
            mysqlAvailable = false;
            connectionNote = "Local Demo Mode (MySQL optional — no setup needed)";
            return false;
        }
        try (Connection conn = getConnection()) {
            mysqlAvailable = (conn != null && !conn.isClosed());
            connectionNote = "Connected to MySQL medalert_db";
        } catch (SQLException e) {
            mysqlAvailable = false;
            connectionNote = "Local Demo Mode (MySQL offline: " + e.getMessage() + ")";
        }
        return mysqlAvailable;
    }

    private Connection getConnection() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, dbUser, dbPassword);
    }

    private void seedFallbackDemoData() {
        fallbackMedicines.add(new Medicine(1, 1, "Metformin 500mg", "1 tablet", LocalTime.of(8, 0), "DAILY", "After breakfast", true));
        fallbackMedicines.add(new Medicine(2, 1, "Amlodipine 5mg", "1 tablet", LocalTime.of(13, 0), "DAILY", "After lunch", true));
        fallbackMedicines.add(new Medicine(3, 1, "Atorvastatin 10mg", "1 tablet", LocalTime.of(21, 0), "DAILY", "Before bedtime", true));
    }

    public boolean isMysqlAvailable() { return mysqlAvailable; }
    public String getConnectionNote() { return connectionNote; }

    public List<Medicine> getAllMedicines() {
        if (!mysqlAvailable) {
            return new ArrayList<>(fallbackMedicines);
        }
        List<Medicine> list = new ArrayList<>();
        String sql = "SELECT medicine_id, patient_id, medicine_name, dosage, schedule_time, frequency, instructions, is_active FROM medicines WHERE is_active = 1 ORDER BY schedule_time";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(new Medicine(
                        rs.getInt("medicine_id"),
                        rs.getInt("patient_id"),
                        rs.getString("medicine_name"),
                        rs.getString("dosage"),
                        rs.getTime("schedule_time").toLocalTime(),
                        rs.getString("frequency"),
                        rs.getString("instructions"),
                        rs.getBoolean("is_active")));
            }
        } catch (SQLException e) {
            return new ArrayList<>(fallbackMedicines);
        }
        return list;
    }

    public Medicine insertMedicine(Medicine med) {
        if (!mysqlAvailable) {
            med.setMedicineId(medSeq.incrementAndGet());
            if (med.getPatientId() <= 0) med.setPatientId(1);
            med.setActive(true);
            fallbackMedicines.add(med);
            return med;
        }
        String sql = "INSERT INTO medicines (patient_id, medicine_name, dosage, schedule_time, frequency, instructions, is_active) VALUES (?, ?, ?, ?, ?, ?, 1)";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, med.getPatientId() > 0 ? med.getPatientId() : 1);
            ps.setString(2, med.getMedicineName());
            ps.setString(3, med.getDosage());
            ps.setTime(4, Time.valueOf(med.getScheduleTime()));
            ps.setString(5, med.getFrequency() != null ? med.getFrequency() : "DAILY");
            ps.setString(6, med.getInstructions());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) med.setMedicineId(keys.getInt(1));
            }
            med.setActive(true);
            return med;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to insert medicine: " + e.getMessage(), e);
        }
    }

    public boolean updateMedicine(Medicine med) {
        if (!mysqlAvailable) {
            for (int i = 0; i < fallbackMedicines.size(); i++) {
                if (fallbackMedicines.get(i).getMedicineId() == med.getMedicineId()) {
                    fallbackMedicines.set(i, med);
                    return true;
                }
            }
            return false;
        }
        String sql = "UPDATE medicines SET medicine_name=?, dosage=?, schedule_time=?, frequency=?, instructions=? WHERE medicine_id=?";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, med.getMedicineName());
            ps.setString(2, med.getDosage());
            ps.setTime(3, Time.valueOf(med.getScheduleTime()));
            ps.setString(4, med.getFrequency());
            ps.setString(5, med.getInstructions());
            ps.setInt(6, med.getMedicineId());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            return false;
        }
    }

    public boolean deleteMedicine(int medicineId) {
        if (!mysqlAvailable) {
            return fallbackMedicines.removeIf(m -> m.getMedicineId() == medicineId);
        }
        String sql = "UPDATE medicines SET is_active = 0 WHERE medicine_id = ?";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, medicineId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            return false;
        }
    }

    public Reminder insertReminder(Reminder r) {
        if (!mysqlAvailable) {
            r.setReminderId(remSeq.incrementAndGet());
            fallbackReminders.add(r);
            return r;
        }
        String sql = "INSERT IGNORE INTO reminders (medicine_id, medicine_name, scheduled_at, status, is_ai_recommended) VALUES (?, ?, ?, ?, ?)";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, r.getMedicineId());
            ps.setString(2, r.getMedicineName());
            ps.setTimestamp(3, Timestamp.valueOf(r.getScheduledAt()));
            ps.setString(4, r.getStatus().name());
            ps.setBoolean(5, r.isAiRecommended());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) r.setReminderId(keys.getLong(1));
            }
            return r;
        } catch (SQLException e) {
            r.setReminderId(remSeq.incrementAndGet());
            return r;
        }
    }

    public void updateReminderStatus(Reminder r) {
        if (!mysqlAvailable) {
            return;
        }
        String sql = "UPDATE reminders SET status=?, triggered_at=?, hardware_ack=? WHERE reminder_id=?";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, r.getStatus().name());
            ps.setTimestamp(2, r.getTriggeredAt() != null ? Timestamp.valueOf(r.getTriggeredAt()) : null);
            ps.setString(3, r.getHardwareAck());
            ps.setLong(4, r.getReminderId());
            ps.executeUpdate();
        } catch (SQLException ignored) {}
    }

    public List<Reminder> loadPendingReminders() {
        if (!mysqlAvailable) {
            List<Reminder> pending = new ArrayList<>();
            for (Reminder r : fallbackReminders) {
                if (r.getStatus() == Reminder.Status.PENDING || r.getStatus() == Reminder.Status.TRIGGERED) {
                    pending.add(r);
                }
            }
            return pending;
        }
        List<Reminder> list = new ArrayList<>();
        String sql = "SELECT reminder_id, medicine_id, medicine_name, scheduled_at, status, is_ai_recommended FROM reminders WHERE status IN ('PENDING', 'TRIGGERED') ORDER BY scheduled_at ASC";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Reminder r = new Reminder(
                        rs.getLong("reminder_id"),
                        rs.getInt("medicine_id"),
                        rs.getString("medicine_name"),
                        rs.getTimestamp("scheduled_at").toLocalDateTime(),
                        Reminder.Status.valueOf(rs.getString("status")),
                        rs.getBoolean("is_ai_recommended"));
                list.add(r);
            }
        } catch (SQLException ignored) {}
        return list;
    }

    public void recordHistory(Reminder r, String takenStatus, Integer delaySeconds) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("reminderId", r.getReminderId());
        row.put("medicineId", r.getMedicineId());
        row.put("medicineName", r.getMedicineName());
        row.put("triggerTime", r.getTriggeredAt() != null ? r.getTriggeredAt().toString() : r.getScheduledAt().toString());
        row.put("hardwareAck", r.getHardwareAck());
        row.put("takenStatus", takenStatus);
        row.put("responseDelaySeconds", delaySeconds);
        row.put("confirmationNote", "Self-reported via MedAlert UI (not clinically verified)");
        fallbackHistory.add(row);

        if (!mysqlAvailable) return;
        String sql = "INSERT INTO medicine_history (reminder_id, medicine_id, medicine_name, prescribed_schedule, reminder_trigger_time, hardware_ack, user_confirmation_time, taken_status, response_delay_seconds) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, r.getReminderId());
            ps.setInt(2, r.getMedicineId());
            ps.setString(3, r.getMedicineName());
            ps.setTime(4, Time.valueOf(r.getScheduledAt().toLocalTime()));
            ps.setTimestamp(5, Timestamp.valueOf(r.getTriggeredAt() != null ? r.getTriggeredAt() : r.getScheduledAt()));
            ps.setString(6, r.getHardwareAck());
            ps.setTimestamp(7, "USER_CONFIRMED_TAKEN".equals(takenStatus) ? Timestamp.valueOf(LocalDateTime.now()) : null);
            ps.setString(8, takenStatus);
            if (delaySeconds != null) ps.setInt(9, delaySeconds);
            else ps.setNull(9, java.sql.Types.INTEGER);
            ps.executeUpdate();
        } catch (SQLException ignored) {}
    }

    public List<Map<String, Object>> getMedicineHistory() {
        if (!mysqlAvailable) {
            return new ArrayList<>(fallbackHistory);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT history_id, reminder_id, medicine_id, medicine_name, prescribed_schedule, reminder_trigger_time, hardware_ack, user_confirmation_time, taken_status, response_delay_seconds, confirmation_note FROM medicine_history ORDER BY reminder_trigger_time DESC LIMIT 200";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("historyId", rs.getLong("history_id"));
                row.put("reminderId", rs.getLong("reminder_id"));
                row.put("medicineId", rs.getInt("medicine_id"));
                row.put("medicineName", rs.getString("medicine_name"));
                row.put("triggerTime", rs.getTimestamp("reminder_trigger_time").toString());
                row.put("hardwareAck", rs.getString("hardware_ack"));
                row.put("takenStatus", rs.getString("taken_status"));
                row.put("responseDelaySeconds", rs.getObject("response_delay_seconds"));
                row.put("confirmationNote", rs.getString("confirmation_note"));
                rows.add(row);
            }
        } catch (SQLException e) {
            return new ArrayList<>(fallbackHistory);
        }
        return rows;
    }

    public void logHardwareEvent(String port, String command, String response, String status) {
        if (!mysqlAvailable) return;
        String sql = "INSERT INTO hardware_logs (com_port, command_sent, response_received, status) VALUES (?, ?, ?, ?)";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, port != null ? port : "UNKNOWN");
            ps.setString(2, command);
            ps.setString(3, response);
            ps.setString(4, status);
            ps.executeUpdate();
        } catch (SQLException ignored) {}
    }

    public Path exportHistoryCsv(Path destination) throws Exception {
        List<Map<String, Object>> rows = getMedicineHistory();
        try (PrintWriter pw = new PrintWriter(new FileWriter(destination.toFile(), false))) {
            pw.println("medicineId,medicineName,triggerTime,hardwareAck,takenStatus,responseDelaySeconds,confirmationNote");
            for (Map<String, Object> r : rows) {
                pw.printf("%s,\"%s\",%s,\"%s\",%s,%s,\"%s\"%n",
                        r.getOrDefault("medicineId", ""),
                        String.valueOf(r.getOrDefault("medicineName", "")).replace("\"", "\"\""),
                        r.getOrDefault("triggerTime", ""),
                        String.valueOf(r.getOrDefault("hardwareAck", "")).replace("\"", "\"\""),
                        r.getOrDefault("takenStatus", ""),
                        r.getOrDefault("responseDelaySeconds", ""),
                        String.valueOf(r.getOrDefault("confirmationNote", "")).replace("\"", "\"\""));
            }
        }
        return destination;
    }
}
