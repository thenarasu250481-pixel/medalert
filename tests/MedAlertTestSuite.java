import com.medalert.ai.EdgeAIEngine;
import com.medalert.db.DatabaseManager;
import com.medalert.model.Reminder;
import com.medalert.rmi.MedAlertServer;
import com.medalert.rmi.MedAlertService;
import com.medalert.rmi.MedAlertServiceImpl;
import com.medalert.serial.SerialManager;
import com.medalert.service.ReminderScheduler;
import java.net.ServerSocket;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Automated Java Test Suite for MedAlert Core Components.
 */
public class MedAlertTestSuite {
    private static int passed = 0;
    private static int failed = 0;

    private static void assertTrue(String name, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("[PASS] " + name);
        } else {
            failed++;
            System.err.println("[FAIL] " + name);
        }
    }

    public static void main(String[] args) throws Exception {
        System.out.println("=== Running MedAlert Java Test Suite ===");

        DatabaseManager db = new DatabaseManager();
        SerialManager serial = new SerialManager();
        ReminderScheduler scheduler = new ReminderScheduler(db, serial);

        // 1. PriorityQueue ordering
        LocalDateTime now = LocalDateTime.now();
        Reminder rLate = new Reminder(1, 1, "Atorvastatin", now.plusHours(4), Reminder.Status.PENDING, false);
        Reminder rEarly = new Reminder(2, 2, "Metformin", now.plusMinutes(10), Reminder.Status.PENDING, false);
        Reminder rMid = new Reminder(3, 3, "Amlodipine", now.plusHours(1), Reminder.Status.PENDING, false);
        assertTrue("Insert late reminder", scheduler.insertReminder(rLate));
        assertTrue("Insert early reminder", scheduler.insertReminder(rEarly));
        assertTrue("Insert mid reminder", scheduler.insertReminder(rMid));
        assertTrue("PriorityQueue peeks earliest reminder first",
                scheduler.peekNextReminder().getMedicineName().equals("Metformin"));

        // 2. Duplicate reminder prevention
        Reminder rDup = new Reminder(4, 2, "Metformin", now.plusMinutes(10), Reminder.Status.PENDING, false);
        assertTrue("Duplicate reminder rejected", !scheduler.insertReminder(rDup));

        // 3. Update & Remove reminder
        assertTrue("Update reminder time", scheduler.updateReminderTime(1, now.plusMinutes(5)));
        assertTrue("Updated reminder moves to head of PriorityQueue",
                scheduler.peekNextReminder().getReminderId() == 1);
        assertTrue("Remove reminder", scheduler.removeReminder(1));
        assertTrue("After removal, next is Metformin",
                scheduler.peekNextReminder().getReminderId() == 2);

        // 4. Restart recovery & overdue missed handling
        Reminder overdue = new Reminder(0, 99, "OverdueMed", now.minusMinutes(30), Reminder.Status.PENDING, false);
        db.insertReminder(overdue);
        scheduler.restorePendingReminders();
        boolean foundMissed = db.getMedicineHistory().stream()
                .anyMatch(h -> "OverdueMed".equals(h.get("medicineName")) && "MISSED".equals(h.get("takenStatus")));
        assertTrue("Restart recovery marks overdue reminder as MISSED", foundMissed);

        // 5. Edge AI insufficient data check + Weka J48 training + inference
        EdgeAIEngine ai = new EdgeAIEngine(db);
        Map<String, Object> noSynth = ai.trainModel(false);
        assertTrue("Edge AI reports INSUFFICIENT_DATA when <5 real records and synthetic=false",
                "INSUFFICIENT_DATA".equals(noSynth.get("status")));

        Map<String, Object> trainRes = ai.trainModel(true);
        assertTrue("Edge AI Weka J48 trains successfully on synthetic bootstrap",
                "TRAINED".equals(trainRes.get("status")));
        double acc = ((Number) trainRes.get("accuracyPct")).doubleValue();
        assertTrue("Edge AI Weka J48 achieves >= 70% cross-val accuracy (got " + acc + "%)", acc >= 70.0);

        Map<String, Object> pred = ai.predictRisk(1);
        String risk = String.valueOf(pred.get("predictedRisk"));
        assertTrue("Edge AI predicts valid risk class (got " + risk + ")",
                "LOW".equals(risk) || "MEDIUM".equals(risk) || "HIGH".equals(risk));

        // 6. RMI Port Conflict Resolution
        try (ServerSocket occupied = new ServerSocket(11099)) {
            int resolved = MedAlertServer.findAvailablePort(11099);
            assertTrue("RMI port conflict resolves to next free port (" + resolved + ")", resolved != 11099);
        }

        // 7. Java RMI Localhost Binding & Call
        int testRmiPort = MedAlertServer.findAvailablePort(11100);
        Registry reg = LocateRegistry.createRegistry(testRmiPort);
        MedAlertServiceImpl svcImpl = new MedAlertServiceImpl(db, serial, scheduler, ai, testRmiPort);
        reg.rebind("MedAlertService", svcImpl);
        MedAlertService clientStub = (MedAlertService) LocateRegistry.getRegistry("127.0.0.1", testRmiPort).lookup("MedAlertService");
        assertTrue("Java RMI pingServer succeeds", clientStub.pingServer().contains("MEDALERT_RMI_OK"));
        assertTrue("Java RMI getMedicines returns seeded list", !clientStub.getMedicines().isEmpty());

        // 8. SerialManager port detection & invalid port handling
        List<String> ports = serial.listAvailablePorts();
        System.out.println("[INFO] Detected COM ports: " + ports);
        String badConn = serial.connect("COM99_NONEXISTENT");
        assertTrue("SerialManager handles non-existent COM port gracefully", badConn.startsWith("ERROR:"));

        System.out.println("=== Test Summary: " + passed + " passed, " + failed + " failed ===");
        if (failed > 0) System.exit(1);
        System.exit(0);
    }
}
