package com.medalert.model;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Objects;

public class Reminder implements Serializable, Comparable<Reminder> {
    private static final long serialVersionUID = 1L;

    public enum Status {
        PENDING, TRIGGERED, TAKEN, MISSED, CANCELLED
    }

    private long reminderId;
    private int medicineId;
    private String medicineName;
    private LocalDateTime scheduledAt;
    private Status status;
    private boolean aiRecommended;
    private LocalDateTime triggeredAt;
    private String hardwareAck;

    public Reminder() {
        this.status = Status.PENDING;
    }

    public Reminder(long reminderId, int medicineId, String medicineName,
                    LocalDateTime scheduledAt, Status status, boolean aiRecommended) {
        this.reminderId = reminderId;
        this.medicineId = medicineId;
        this.medicineName = medicineName;
        this.scheduledAt = scheduledAt;
        this.status = status != null ? status : Status.PENDING;
        this.aiRecommended = aiRecommended;
    }

    /**
     * Natural ordering for Java PriorityQueue: earliest scheduled execution time first.
     */
    @Override
    public int compareTo(Reminder other) {
        int timeCmp = this.scheduledAt.compareTo(other.scheduledAt);
        if (timeCmp != 0) {
            return timeCmp;
        }
        return Long.compare(this.reminderId, other.reminderId);
    }

    public String deduplicationKey() {
        return medicineId + "@" + scheduledAt.withSecond(0).withNano(0);
    }

    public long getReminderId() { return reminderId; }
    public void setReminderId(long reminderId) { this.reminderId = reminderId; }

    public int getMedicineId() { return medicineId; }
    public void setMedicineId(int medicineId) { this.medicineId = medicineId; }

    public String getMedicineName() { return medicineName; }
    public void setMedicineName(String medicineName) { this.medicineName = medicineName; }

    public LocalDateTime getScheduledAt() { return scheduledAt; }
    public void setScheduledAt(LocalDateTime scheduledAt) { this.scheduledAt = scheduledAt; }

    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }

    public boolean isAiRecommended() { return aiRecommended; }
    public void setAiRecommended(boolean aiRecommended) { this.aiRecommended = aiRecommended; }

    public LocalDateTime getTriggeredAt() { return triggeredAt; }
    public void setTriggeredAt(LocalDateTime triggeredAt) { this.triggeredAt = triggeredAt; }

    public String getHardwareAck() { return hardwareAck; }
    public void setHardwareAck(String hardwareAck) { this.hardwareAck = hardwareAck; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Reminder that)) return false;
        return reminderId == that.reminderId;
    }

    @Override
    public int hashCode() {
        return Objects.hash(reminderId);
    }
}
