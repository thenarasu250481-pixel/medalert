package com.medalert.model;

import java.io.Serializable;
import java.time.LocalTime;

public class Medicine implements Serializable {
    private static final long serialVersionUID = 1L;

    private int medicineId;
    private int patientId;
    private String medicineName;
    private String dosage;
    private LocalTime scheduleTime;
    private String frequency;
    private String instructions;
    private boolean active;

    public Medicine() {}

    public Medicine(int medicineId, int patientId, String medicineName, String dosage,
                    LocalTime scheduleTime, String frequency, String instructions, boolean active) {
        this.medicineId = medicineId;
        this.patientId = patientId;
        this.medicineName = medicineName;
        this.dosage = dosage;
        this.scheduleTime = scheduleTime;
        this.frequency = frequency;
        this.instructions = instructions;
        this.active = active;
    }

    public int getMedicineId() { return medicineId; }
    public void setMedicineId(int medicineId) { this.medicineId = medicineId; }

    public int getPatientId() { return patientId; }
    public void setPatientId(int patientId) { this.patientId = patientId; }

    public String getMedicineName() { return medicineName; }
    public void setMedicineName(String medicineName) { this.medicineName = medicineName; }

    public String getDosage() { return dosage; }
    public void setDosage(String dosage) { this.dosage = dosage; }

    public LocalTime getScheduleTime() { return scheduleTime; }
    public void setScheduleTime(LocalTime scheduleTime) { this.scheduleTime = scheduleTime; }

    public String getFrequency() { return frequency; }
    public void setFrequency(String frequency) { this.frequency = frequency; }

    public String getInstructions() { return instructions; }
    public void setInstructions(String instructions) { this.instructions = instructions; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
