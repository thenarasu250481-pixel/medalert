package com.medalert.serial;

import com.fazecast.jSerialComm.SerialPort;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe USB Serial Manager using jSerialComm 2.11.4.
 * Dynamically detects available COM ports without hardcoding COM5 or COM6.
 */
public class SerialManager {
    private static final int BAUD_RATE = 115200;
    private static final int READ_TIMEOUT_MS = 2500;

    private final ReentrantLock ioLock = new ReentrantLock();
    private SerialPort activePort;
    private String lastError = "";
    private String lastAck = "";
    private long lastAckTimeMs = 0;

    public List<String> listAvailablePorts() {
        List<String> ports = new ArrayList<>();
        for (SerialPort p : SerialPort.getCommPorts()) {
            ports.add(p.getSystemPortName() + " (" + p.getDescriptivePortName() + ")");
        }
        return ports;
    }

    public String autoDetectEsp32Port() {
        SerialPort[] ports = SerialPort.getCommPorts();
        for (SerialPort p : ports) {
            String desc = (p.getDescriptivePortName() + " " + p.getPortDescription()).toLowerCase();
            if (desc.contains("ch340") || desc.contains("cp210") || desc.contains("usb-serial") || desc.contains("uart")) {
                return p.getSystemPortName();
            }
        }
        return ports.length > 0 ? ports[0].getSystemPortName() : null;
    }

    public String connect(String requestedPort) {
        ioLock.lock();
        try {
            disconnectInternal();
            String portName = (requestedPort == null || requestedPort.isBlank() || "AUTO".equalsIgnoreCase(requestedPort))
                    ? autoDetectEsp32Port()
                    : requestedPort.trim().split("\\s+")[0];

            if (portName == null) {
                lastError = "No USB serial COM ports detected. Connect ESP32-CAM-MB via USB.";
                return "ERROR: " + lastError;
            }

            SerialPort port = SerialPort.getCommPort(portName);
            port.setBaudRate(BAUD_RATE);
            port.setNumDataBits(8);
            port.setNumStopBits(SerialPort.ONE_STOP_BIT);
            port.setParity(SerialPort.NO_PARITY);
            port.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, READ_TIMEOUT_MS, 1000);

            if (!port.openPort()) {
                lastError = "Could not open " + portName + " (busy in Arduino/Browser or disconnected).";
                return "ERROR: " + lastError;
            }

            // Release CH340 DTR/RTS lines so ESP32-CAM-MB does not hold RST or IO0 low
            port.clearDTR();
            port.clearRTS();
            activePort = port;
            lastError = "";
            Thread.sleep(600);
            String pong = sendCommandInternal("PING");
            if (pong.startsWith("ERROR:")) {
                return "CONNECTED:" + portName + " (No PING reply yet: " + pong + ")";
            }
            return "CONNECTED:" + portName + " -> " + pong;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            lastError = "Connection interrupted";
            return "ERROR: " + lastError;
        } catch (Exception e) {
            lastError = e.getMessage();
            return "ERROR: " + lastError;
        } finally {
            ioLock.unlock();
        }
    }

    public String disconnect() {
        ioLock.lock();
        try {
            disconnectInternal();
            return "DISCONNECTED";
        } finally {
            ioLock.unlock();
        }
    }

    private void disconnectInternal() {
        if (activePort != null) {
            try {
                if (activePort.isOpen()) {
                    activePort.closePort();
                }
            } catch (Exception ignored) {
            }
            activePort = null;
        }
    }

    public String sendCommand(String command) {
        ioLock.lock();
        try {
            return sendCommandInternal(command);
        } finally {
            ioLock.unlock();
        }
    }

    private String sendCommandInternal(String command) {
        if (activePort == null || !activePort.isOpen()) {
            lastError = "ESP32 not connected. Click Connect Hardware first.";
            return "ERROR: NOT_CONNECTED";
        }
        try {
            // Drain any stale bytes
            while (activePort.bytesAvailable() > 0) {
                byte[] trash = new byte[activePort.bytesAvailable()];
                activePort.readBytes(trash, trash.length);
            }

            OutputStream out = activePort.getOutputStream();
            String payload = command.trim().toUpperCase() + "\n";
            out.write(payload.getBytes(StandardCharsets.UTF_8));
            out.flush();

            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(activePort.getInputStream(), StandardCharsets.UTF_8));
            String line = reader.readLine();
            if (line == null || line.isBlank()) {
                lastError = "Timeout waiting for ESP32 acknowledgment for " + command;
                return "ERROR: TIMEOUT";
            }
            lastAck = line.trim();
            lastAckTimeMs = System.currentTimeMillis();
            lastError = "";
            return lastAck;
        } catch (Exception e) {
            lastError = "Serial I/O error: " + e.getMessage();
            return "ERROR: " + e.getMessage();
        }
    }

    public boolean isConnected() {
        return activePort != null && activePort.isOpen();
    }

    public String getActivePortName() {
        return activePort != null ? activePort.getSystemPortName() : "NONE";
    }

    public Map<String, Object> getStatusMap() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("connected", isConnected());
        status.put("port", getActivePortName());
        status.put("baudRate", BAUD_RATE);
        status.put("lastAck", lastAck);
        status.put("lastAckTimeMs", lastAckTimeMs);
        status.put("lastError", lastError);
        status.put("availablePorts", listAvailablePorts());
        return status;
    }
}
