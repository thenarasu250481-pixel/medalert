package com.medalert.rmi;

import com.medalert.ai.EdgeAIEngine;
import com.medalert.db.DatabaseManager;
import com.medalert.model.Medicine;
import com.medalert.model.Reminder;
import com.medalert.serial.SerialManager;
import com.medalert.service.ReminderScheduler;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MedAlertServiceImpl extends UnicastRemoteObject implements MedAlertService {
    private static final long serialVersionUID = 1L;

    private final DatabaseManager db;
    private final SerialManager serial;
    private final ReminderScheduler scheduler;
    private final EdgeAIEngine ai;
    private final int rmiPort;

    public MedAlertServiceImpl(DatabaseManager db, SerialManager serial,
                               ReminderScheduler scheduler, EdgeAIEngine ai, int rmiPort) throws RemoteException {
        super();
        this.db = db;
        this.serial = serial;
        this.scheduler = scheduler;
        this.ai = ai;
        this.rmiPort = rmiPort;
    }

    @Override
    public String pingServer() throws RemoteException {
        return "MEDALERT_RMI_OK (port=" + rmiPort + ")";
    }

    @Override
    public List<Medicine> getMedicines() throws RemoteException {
        return db.getAllMedicines();
    }

    @Override
    public Medicine addMedicine(Medicine medicine) throws RemoteException {
        Medicine saved = db.insertMedicine(medicine);
        scheduler.seedTodayFromMedicines();
        return saved;
    }

    @Override
    public boolean updateMedicine(Medicine medicine) throws RemoteException {
        return db.updateMedicine(medicine);
    }

    @Override
    public boolean deleteMedicine(int medicineId) throws RemoteException {
        return db.deleteMedicine(medicineId);
    }

    @Override
    public List<Reminder> getUpcomingReminders() throws RemoteException {
        return scheduler.getUpcomingReminders();
    }

    @Override
    public Reminder getNextReminder() throws RemoteException {
        return scheduler.peekNextReminder();
    }

    @Override
    public Reminder scheduleReminder(int medicineId, String scheduledIsoDateTime, boolean aiRecommended) throws RemoteException {
        String medName = "Medicine #" + medicineId;
        for (Medicine m : db.getAllMedicines()) {
            if (m.getMedicineId() == medicineId) {
                medName = m.getMedicineName();
                break;
            }
        }
        LocalDateTime dt = LocalDateTime.parse(scheduledIsoDateTime);
        Reminder r = new Reminder(0, medicineId, medName, dt, Reminder.Status.PENDING, aiRecommended);
        scheduler.insertReminder(r);
        return r;
    }

    @Override
    public boolean confirmMedicineTaken(long reminderId) throws RemoteException {
        return scheduler.confirmTaken(reminderId);
    }

    @Override
    public boolean stopActiveAlert() throws RemoteException {
        if (serial.isConnected()) {
            String ack = serial.sendCommand("STOP");
            db.logHardwareEvent(serial.getActivePortName(), "STOP", ack, ack.startsWith("ERROR") ? "ERROR" : "OK");
            return !ack.startsWith("ERROR");
        }
        return true;
    }

    @Override
    public Map<String, Object> getHardwareStatus() throws RemoteException {
        return serial.getStatusMap();
    }

    @Override
    public String connectHardware(String portName) throws RemoteException {
        String res = serial.connect(portName);
        db.logHardwareEvent(serial.getActivePortName(), "CONNECT", res, res.startsWith("ERROR") ? "ERROR" : "OK");
        return res;
    }

    @Override
    public String disconnectHardware() throws RemoteException {
        return serial.disconnect();
    }

    @Override
    public String sendHardwareCommand(String command) throws RemoteException {
        String ack = serial.sendCommand(command);
        db.logHardwareEvent(serial.getActivePortName(), command, ack, ack.startsWith("ERROR") ? "ERROR" : "OK");
        return ack;
    }

    @Override
    public List<String> listAvailableComPorts() throws RemoteException {
        return serial.listAvailablePorts();
    }

    @Override
    public Map<String, Object> getAiInsights(int medicineId) throws RemoteException {
        return ai.predictRisk(medicineId);
    }

    @Override
    public Map<String, Object> retrainAiModel(boolean allowSyntheticBootstrap) throws RemoteException {
        return ai.trainModel(allowSyntheticBootstrap);
    }

    @Override
    public List<Map<String, Object>> getMedicineHistory() throws RemoteException {
        return db.getMedicineHistory();
    }

    @Override
    public Map<String, Object> getSystemStatus() throws RemoteException {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("rmiPort", rmiPort);
        status.put("mysqlAvailable", db.isMysqlAvailable());
        status.put("databaseNote", db.getConnectionNote());
        status.put("hardware", serial.getStatusMap());
        status.put("upcomingCount", scheduler.getUpcomingReminders().size());
        status.put("gracePeriodMinutes", scheduler.getGracePeriodMinutes());
        return status;
    }
}
