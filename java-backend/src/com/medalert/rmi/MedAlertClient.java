package com.medalert.rmi;

import com.medalert.model.Medicine;
import com.medalert.model.Reminder;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.List;
import java.util.Map;

/**
 * Diagnostic Java RMI Client for verifying localhost RMI connectivity.
 */
public class MedAlertClient {
    public static void main(String[] args) throws Exception {
        int rmiPort = args.length > 0 ? Integer.parseInt(args[0])
                : Integer.parseInt(System.getProperty("medalert.rmi.port", "1099"));

        Registry registry = LocateRegistry.getRegistry("127.0.0.1", rmiPort);
        MedAlertService service = (MedAlertService) registry.lookup("MedAlertService");

        System.out.println("RMI Ping: " + service.pingServer());
        Map<String, Object> sys = service.getSystemStatus();
        System.out.println("System Status: " + sys);

        List<Medicine> meds = service.getMedicines();
        System.out.println("Medicines (" + meds.size() + "):");
        for (Medicine m : meds) {
            System.out.println("  - " + m.getMedicineName() + " (" + m.getDosage() + ") @ " + m.getScheduleTime());
        }

        List<Reminder> reminders = service.getUpcomingReminders();
        System.out.println("Upcoming PriorityQueue Reminders (" + reminders.size() + "):");
        for (Reminder r : reminders) {
            System.out.println("  - [" + r.getStatus() + "] " + r.getMedicineName() + " @ " + r.getScheduledAt());
        }
    }
}
