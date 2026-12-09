package com.medalert.service;

import com.medalert.db.DatabaseManager;
import com.medalert.model.Medicine;
import com.medalert.model.Reminder;
import com.medalert.serial.SerialManager;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe PriorityQueue-based medication reminder scheduler.
 * - O(log n) insertion and poll
 * - O(1) peek at earliest due reminder
 * - Duplicate prevention via deduplication keys
 * - Restores pending reminders on startup & handles overdue/missed grace period
 */
public class ReminderScheduler {
    private final PriorityQueue<Reminder> queue = new PriorityQueue<>();
    private final Set<String> activeKeys = new HashSet<>();
    private final ReentrantLock lock = new ReentrantLock();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();

    private final DatabaseManager db;
    private final SerialManager serial;
    private int gracePeriodMinutes = 15;

    public ReminderScheduler(DatabaseManager db, SerialManager serial) {
        this.db = db;
        this.serial = serial;
    }

    public void start() {
        restorePendingReminders();
        seedTodayFromMedicines();
        executor.scheduleAtFixedRate(this::tick, 1, 5, TimeUnit.SECONDS);
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    public void setGracePeriodMinutes(int minutes) {
        this.gracePeriodMinutes = Math.max(1, minutes);
    }

    public int getGracePeriodMinutes() {
        return gracePeriodMinutes;
    }

    public boolean insertReminder(Reminder reminder) {
        lock.lock();
        try {
            String key = reminder.deduplicationKey();
            if (activeKeys.contains(key)) {
                return false;
            }
            if (reminder.getReminderId() <= 0) {
                db.insertReminder(reminder);
            }
            queue.offer(reminder);
            activeKeys.add(key);
            return true;
        } finally {
            lock.unlock();
        }
    }

    public boolean removeReminder(long reminderId) {
        lock.lock();
        try {
            Reminder target = null;
            for (Reminder r : queue) {
                if (r.getReminderId() == reminderId) {
                    target = r;
                    break;
                }
            }
            if (target == null) return false;
            queue.remove(target);
            activeKeys.remove(target.deduplicationKey());
            target.setStatus(Reminder.Status.CANCELLED);
            db.updateReminderStatus(target);
            return true;
        } finally {
            lock.unlock();
        }
    }

    public boolean updateReminderTime(long reminderId, LocalDateTime newTime) {
        lock.lock();
        try {
            Reminder target = null;
            for (Reminder r : queue) {
                if (r.getReminderId() == reminderId) {
                    target = r;
                    break;
                }
            }
            if (target == null) return false;
            queue.remove(target);
            activeKeys.remove(target.deduplicationKey());
            target.setScheduledAt(newTime);
            if (activeKeys.contains(target.deduplicationKey())) {
                return false;
            }
            queue.offer(target);
            activeKeys.add(target.deduplicationKey());
            return true;
        } finally {
            lock.unlock();
        }
    }

    public Reminder peekNextReminder() {
        lock.lock();
        try {
            return queue.peek();
        } finally {
            lock.unlock();
        }
    }

    public List<Reminder> getUpcomingReminders() {
        lock.lock();
        try {
            List<Reminder> sorted = new ArrayList<>(queue);
            sorted.sort(Reminder::compareTo);
            return sorted;
        } finally {
            lock.unlock();
        }
    }

    public void restorePendingReminders() {
        List<Reminder> saved = db.loadPendingReminders();
        LocalDateTime now = LocalDateTime.now();
        for (Reminder r : saved) {
            if (r.getScheduledAt().plusMinutes(gracePeriodMinutes).isBefore(now)) {
                r.setStatus(Reminder.Status.MISSED);
                db.updateReminderStatus(r);
                db.recordHistory(r, "MISSED", null);
            } else {
                insertReminder(r);
            }
        }
    }

    public void seedTodayFromMedicines() {
        LocalDate today = LocalDate.now();
        LocalDateTime now = LocalDateTime.now();
        for (Medicine m : db.getAllMedicines()) {
            LocalDateTime sched = LocalDateTime.of(today, m.getScheduleTime());
            if (sched.isBefore(now.minusMinutes(1))) {
                sched = sched.plusDays(1);
            }
            Reminder r = new Reminder(0, m.getMedicineId(), m.getMedicineName(), sched, Reminder.Status.PENDING, false);
            insertReminder(r);
        }
    }

    public void tick() {
        LocalDateTime now = LocalDateTime.now();
        List<Reminder> toTrigger = new ArrayList<>();
        List<Reminder> toMiss = new ArrayList<>();

        lock.lock();
        try {
            while (!queue.isEmpty()) {
                Reminder head = queue.peek();
                if (head.getStatus() == Reminder.Status.PENDING && !head.getScheduledAt().isAfter(now)) {
                    head.setStatus(Reminder.Status.TRIGGERED);
                    head.setTriggeredAt(now);
                    toTrigger.add(head);
                    // Re-order or keep in queue until confirmed/missed
                    queue.poll();
                    queue.offer(head);
                    break; // Process one due trigger per tick to avoid blocking
                } else if (head.getStatus() == Reminder.Status.TRIGGERED &&
                        head.getScheduledAt().plusMinutes(gracePeriodMinutes).isBefore(now)) {
                    queue.poll();
                    activeKeys.remove(head.deduplicationKey());
                    head.setStatus(Reminder.Status.MISSED);
                    toMiss.add(head);
                } else {
                    break;
                }
            }
        } finally {
            lock.unlock();
        }

        for (Reminder r : toTrigger) {
            String ack = serial.isConnected() ? serial.sendCommand("ALERT") : "HARDWARE_OFFLINE_UI_ONLY";
            r.setHardwareAck(ack);
            db.updateReminderStatus(r);
            db.logHardwareEvent(serial.getActivePortName(), "ALERT", ack, ack.startsWith("ERROR") ? "ERROR" : "OK");
        }

        for (Reminder r : toMiss) {
            if (serial.isConnected()) {
                serial.sendCommand("STOP");
            }
            db.updateReminderStatus(r);
            db.recordHistory(r, "MISSED", null);
        }
    }

    public boolean confirmTaken(long reminderId) {
        lock.lock();
        Reminder target = null;
        try {
            for (Reminder r : queue) {
                if (r.getReminderId() == reminderId) {
                    target = r;
                    break;
                }
            }
            if (target == null) return false;
            queue.remove(target);
            activeKeys.remove(target.deduplicationKey());
            target.setStatus(Reminder.Status.TAKEN);
        } finally {
            lock.unlock();
        }

        if (serial.isConnected()) {
            String ack = serial.sendCommand("STOP");
            db.logHardwareEvent(serial.getActivePortName(), "STOP", ack, ack.startsWith("ERROR") ? "ERROR" : "OK");
        }
        LocalDateTime ref = target.getTriggeredAt() != null ? target.getTriggeredAt() : target.getScheduledAt();
        int delaySec = (int) Math.max(0, Duration.between(ref, LocalDateTime.now()).getSeconds());
        db.updateReminderStatus(target);
        db.recordHistory(target, "USER_CONFIRMED_TAKEN", delaySec);
        return true;
    }
}
