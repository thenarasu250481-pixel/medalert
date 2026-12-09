package com.medalert.rmi;

import com.medalert.model.Medicine;
import com.medalert.model.Reminder;
import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;
import java.util.Map;

/**
 * Remote interface for MedAlert Java RMI Server (localhost only).
 */
public interface MedAlertService extends Remote {
    String pingServer() throws RemoteException;

    List<Medicine> getMedicines() throws RemoteException;
    Medicine addMedicine(Medicine medicine) throws RemoteException;
    boolean updateMedicine(Medicine medicine) throws RemoteException;
    boolean deleteMedicine(int medicineId) throws RemoteException;

    List<Reminder> getUpcomingReminders() throws RemoteException;
    Reminder getNextReminder() throws RemoteException;
    Reminder scheduleReminder(int medicineId, String scheduledIsoDateTime, boolean aiRecommended) throws RemoteException;
    boolean confirmMedicineTaken(long reminderId) throws RemoteException;
    boolean stopActiveAlert() throws RemoteException;

    Map<String, Object> getHardwareStatus() throws RemoteException;
    String connectHardware(String portName) throws RemoteException;
    String disconnectHardware() throws RemoteException;
    String sendHardwareCommand(String command) throws RemoteException;
    List<String> listAvailableComPorts() throws RemoteException;

    Map<String, Object> getAiInsights(int medicineId) throws RemoteException;
    Map<String, Object> retrainAiModel(boolean allowSyntheticBootstrap) throws RemoteException;
    List<Map<String, Object>> getMedicineHistory() throws RemoteException;
    Map<String, Object> getSystemStatus() throws RemoteException;
}
