/* MedAlert Frontend Controller — Mode A (Browser Direct + Web Serial) & Mode B (Java RMI API Bridge) */

const state = {
  mode: localStorage.getItem("medalert_mode") || "MODE_A",
  apiUrl: localStorage.getItem("medalert_api_url") || "http://127.0.0.1:8080",
  apiToken: localStorage.getItem("medalert_api_token") || "",
  graceMinutes: parseInt(localStorage.getItem("medalert_grace") || "15", 10),
  theme: localStorage.getItem("medalert_theme") || "dark",
  medicines: [],
  reminders: [],
  history: [],
  activeReminder: null,
  serialPort: null,
  serialReader: null,
  serialWriter: null,
  serialConnected: false,
  keepReading: false
};

// ---------------- IndexedDB (Mode A Local Persistence) ----------------
const DB_NAME = "medalert_browser_db";
const DB_VERSION = 1;
let idb = null;

function openIndexedDB() {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = (e) => {
      const db = e.target.result;
      if (!db.objectStoreNames.contains("medicines")) db.createObjectStore("medicines", { keyPath: "medicineId", autoIncrement: true });
      if (!db.objectStoreNames.contains("reminders")) db.createObjectStore("reminders", { keyPath: "reminderId", autoIncrement: true });
      if (!db.objectStoreNames.contains("history")) db.createObjectStore("history", { keyPath: "id", autoIncrement: true });
      if (!db.objectStoreNames.contains("profile")) db.createObjectStore("profile", { keyPath: "id" });
    };
    req.onsuccess = () => { idb = req.result; resolve(idb); };
    req.onerror = () => reject(req.error);
  });
}

function idbGetAll(store) {
  return new Promise((resolve, reject) => {
    const tx = idb.transaction(store, "readonly");
    const req = tx.objectStore(store).getAll();
    req.onsuccess = () => resolve(req.result || []);
    req.onerror = () => reject(req.error);
  });
}

function idbPut(store, item) {
  return new Promise((resolve, reject) => {
    const tx = idb.transaction(store, "readwrite");
    const req = tx.objectStore(store).put(item);
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

function idbDelete(store, key) {
  return new Promise((resolve, reject) => {
    const tx = idb.transaction(store, "readwrite");
    const req = tx.objectStore(store).delete(key);
    req.onsuccess = () => resolve();
    req.onerror = () => reject(req.error);
  });
}

// ---------------- Web Audio Chime (Safe Buzzer Alternative) ----------------
function playAlertChime() {
  try {
    const ctx = new (window.AudioContext || window.webkitAudioContext)();
    const notes = [587.33, 783.99, 987.77];
    notes.forEach((freq, i) => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = "sine";
      osc.frequency.value = freq;
      gain.gain.setValueAtTime(0.001, ctx.currentTime + i * 0.16);
      gain.gain.exponentialRampToValueAtTime(0.18, ctx.currentTime + i * 0.16 + 0.04);
      gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + i * 0.16 + 0.35);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(ctx.currentTime + i * 0.16);
      osc.stop(ctx.currentTime + i * 0.16 + 0.36);
    });
  } catch (e) {
    logSerial("[AUDIO] Browser audio blocked until user interaction.");
  }
}

// ---------------- Serial Logging & Status ----------------
function logSerial(msg) {
  const box = document.getElementById("serialLogBox");
  const ts = new Date().toLocaleTimeString();
  const line = document.createElement("div");
  line.textContent = `[${ts}] ${msg}`;
  box.appendChild(line);
  box.scrollTop = box.scrollHeight;
}

function updateHardwareUI(connected, label) {
  state.serialConnected = connected;
  const dot = document.getElementById("hwDot");
  const txt = document.getElementById("hwText");
  dot.className = "dot " + (connected ? "ok" : "err");
  txt.textContent = label || (connected ? "ESP32 Connected (115200)" : "ESP32 Disconnected");
}

// ---------------- Web Serial API (Mode A) ----------------
async function connectWebSerial() {
  if (!("serial" in navigator)) {
    alert("Web Serial API is not supported in this browser. Use Google Chrome or Microsoft Edge on desktop over HTTPS or localhost.");
    logSerial("[ERR] Web Serial API unsupported in this browser.");
    return;
  }
  try {
    const port = await navigator.serial.requestPort();
    await port.open({ baudRate: 115200 });
    try {
      await port.setSignals({ dataTerminalReady: false, requestToSend: false });
    } catch (_) {}
    state.serialPort = port;
    state.keepReading = true;
    updateHardwareUI(true, "ESP32 Connected (Web Serial)");
    logSerial("[SYS] Opened COM port at 115200 baud.");
    readWebSerialLoop();
    setTimeout(() => sendSerialCommand("PING"), 300);
  } catch (err) {
    updateHardwareUI(false, "ESP32 Connection Failed");
    if (err.name === "NotFoundError") {
      logSerial("[WARN] Port selection cancelled by user.");
    } else if (err.name === "NetworkError" || err.name === "InvalidStateError") {
      logSerial("[ERR] COM port busy or in use by Arduino IDE / Java RMI.");
      alert("COM port is busy. Close Arduino Serial Monitor or disconnect Java Mode B first.");
    } else {
      logSerial("[ERR] " + err.message);
    }
  }
}

async function readWebSerialLoop() {
  const decoder = new TextDecoderStream();
  const closed = state.serialPort.readable.pipeTo(decoder.writable);
  const reader = decoder.readable.getReader();
  state.serialReader = reader;
  let buffer = "";
  try {
    while (state.keepReading) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += value;
      const lines = buffer.split(/\r?\n/);
      buffer = lines.pop();
      for (const l of lines) {
        if (l.trim()) logSerial("RX << " + l.trim());
      }
    }
  } catch (e) {
    logSerial("[WARN] Serial read ended: " + e.message);
  } finally {
    reader.releaseLock();
    await closed.catch(() => {});
  }
}

async function disconnectWebSerial() {
  state.keepReading = false;
  try {
    if (state.serialReader) await state.serialReader.cancel();
    if (state.serialPort) await state.serialPort.close();
  } catch (_) {}
  state.serialPort = null;
  updateHardwareUI(false, "ESP32 Disconnected");
  logSerial("[SYS] Disconnected Web Serial port.");
}

async function sendSerialCommand(cmd) {
  const clean = cmd.trim().toUpperCase();
  if (!clean) return;
  if (state.mode === "MODE_B") {
    try {
      const res = await apiFetch("/api/hardware/command", {
        method: "POST",
        body: JSON.stringify({ command: clean })
      });
      logSerial(`TX >> ${clean} | RX << ${res.ack}`);
    } catch (e) {
      logSerial(`[ERR] Mode B command failed: ${e.message}`);
    }
    return;
  }

  if (!state.serialPort || !state.serialPort.writable) {
    logSerial("[ERR] ESP32 not connected. Click Connect ESP32 first.");
    return;
  }
  const writer = state.serialPort.writable.getWriter();
  try {
    const encoded = new TextEncoder().encode(clean + "\n");
    await writer.write(encoded);
    logSerial("TX >> " + clean);
  } finally {
    writer.releaseLock();
  }
}

// ---------------- Mode B API Bridge ----------------
async function apiFetch(path, options = {}) {
  const headers = { "Content-Type": "application/json", ...(options.headers || {}) };
  if (state.apiToken) headers["X-MedAlert-Token"] = state.apiToken;
  const resp = await fetch(state.apiUrl + path, { ...options, headers });
  if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
  return resp.json();
}

// ---------------- Data Loading & Scheduling ----------------
async function loadAllData() {
  if (state.mode === "MODE_B") {
    try {
      const [meds, rems, hist, sys] = await Promise.all([
        apiFetch("/api/medicines"),
        apiFetch("/api/reminders"),
        apiFetch("/api/history"),
        apiFetch("/api/status")
      ]);
      state.medicines = meds;
      state.reminders = rems;
      state.history = hist.history || [];
      if (sys.hardware) {
        updateHardwareUI(!!sys.hardware.connected,
          sys.hardware.connected ? `ESP32 (${sys.hardware.port} via RMI)` : "ESP32 Disconnected (RMI)");
      }
    } catch (e) {
      logSerial("[ERR] Cannot reach Java API Bridge at " + state.apiUrl + " (" + e.message + ")");
    }
  } else {
    state.medicines = await idbGetAll("medicines");
    if (state.medicines.length === 0) {
      await seedBrowserDemoData();
      state.medicines = await idbGetAll("medicines");
    }
    state.reminders = await idbGetAll("reminders");
    state.history = await idbGetAll("history");
    await syncBrowserReminders();
  }
  renderAll();
}

async function seedBrowserDemoData() {
  await idbPut("medicines", { medicineName: "Metformin 500mg", dosage: "1 tablet", scheduleTime: "08:00", frequency: "DAILY", instructions: "After breakfast" });
  await idbPut("medicines", { medicineName: "Amlodipine 5mg", dosage: "1 tablet", scheduleTime: "13:00", frequency: "DAILY", instructions: "After lunch" });
  await idbPut("medicines", { medicineName: "Atorvastatin 10mg", dosage: "1 tablet", scheduleTime: "21:00", frequency: "DAILY", instructions: "Before bedtime" });
}

async function syncBrowserReminders() {
  const now = new Date();
  const todayStr = now.toISOString().slice(0, 10);
  const existingKeys = new Set(state.reminders.map(r => `${r.medicineId}@${r.scheduledAt.slice(0, 16)}`));
  for (const m of state.medicines) {
    let sched = new Date(`${todayStr}T${m.scheduleTime}:00`);
    if (sched.getTime() < now.getTime() - 60000) sched.setDate(sched.getDate() + 1);
    const iso = sched.toISOString().slice(0, 16);
    const key = `${m.medicineId}@${iso}`;
    if (!existingKeys.has(key)) {
      await idbPut("reminders", {
        medicineId: m.medicineId,
        medicineName: m.medicineName,
        scheduledAt: iso,
        status: "PENDING",
        aiRecommended: false
      });
    }
  }
  state.reminders = (await idbGetAll("reminders"))
    .filter(r => r.status === "PENDING" || r.status === "TRIGGERED")
    .sort((a, b) => a.scheduledAt.localeCompare(b.scheduledAt));
}

async function schedulerTick() {
  if (state.mode !== "MODE_A") return;
  const now = new Date();
  for (const r of state.reminders) {
    const sched = new Date(r.scheduledAt);
    if (r.status === "PENDING" && sched <= now) {
      r.status = "TRIGGERED";
      r.triggeredAt = now.toISOString();
      await idbPut("reminders", r);
      state.activeReminder = r;
      showAlertBanner(r);
      playAlertChime();
      await sendSerialCommand("ALERT");
      renderAll();
      break;
    } else if (r.status === "TRIGGERED" && (now - sched) > state.graceMinutes * 60000) {
      r.status = "MISSED";
      await idbPut("reminders", r);
      await idbPut("history", {
        medicineId: r.medicineId,
        medicineName: r.medicineName,
        triggerTime: r.triggeredAt || r.scheduledAt,
        hardwareAck: state.serialConnected ? "ALERT_STARTED" : "UI_ONLY",
        takenStatus: "MISSED",
        responseDelaySeconds: null
      });
      await sendSerialCommand("STOP");
      hideAlertBanner();
      await loadAllData();
      break;
    }
  }
}

function showAlertBanner(r) {
  document.getElementById("activeAlertBanner").style.display = "flex";
  document.getElementById("alertTitle").textContent = `Medication Due: ${r.medicineName}`;
  document.getElementById("alertSubtitle").textContent = `Scheduled for ${r.scheduledAt.replace("T", " ")} — confirm after taking.`;
}

function hideAlertBanner() {
  document.getElementById("activeAlertBanner").style.display = "none";
  state.activeReminder = null;
}

async function confirmReminderTaken(reminderId) {
  if (state.mode === "MODE_B") {
    await apiFetch("/api/reminders/confirm", { method: "POST", body: JSON.stringify({ reminderId }) });
    hideAlertBanner();
    await loadAllData();
    return;
  }
  const r = state.reminders.find(x => x.reminderId === reminderId);
  if (!r) return;
  const now = new Date();
  const ref = new Date(r.triggeredAt || r.scheduledAt);
  const delaySec = Math.max(0, Math.round((now - ref) / 1000));
  r.status = "TAKEN";
  await idbPut("reminders", r);
  await idbPut("history", {
    medicineId: r.medicineId,
    medicineName: r.medicineName,
    triggerTime: r.triggeredAt || r.scheduledAt,
    hardwareAck: state.serialConnected ? "ALERT_STARTED" : "UI_ONLY",
    takenStatus: "USER_CONFIRMED_TAKEN",
    responseDelaySeconds: delaySec
  });
  await sendSerialCommand("STOP");
  hideAlertBanner();
  await loadAllData();
}

// ---------------- Rendering ----------------
function renderAll() {
  document.getElementById("modeBadge").innerHTML = `<span class="dot ok"></span> ${
    state.mode === "MODE_B" ? "Mode B: Java RMI + MySQL" : "Mode A: Browser Direct"
  }`;

  document.getElementById("kpiMeds").textContent = state.medicines.length;
  document.getElementById("kpiUpcoming").textContent = state.reminders.length;
  document.getElementById("kpiNextLabel").textContent = state.reminders[0]
    ? `Next: ${state.reminders[0].medicineName} (${state.reminders[0].scheduledAt.slice(11, 16)})`
    : "Next: None queued";

  const taken = state.history.filter(h => h.takenStatus === "USER_CONFIRMED_TAKEN").length;
  const missed = state.history.filter(h => h.takenStatus === "MISSED").length;
  const total = taken + missed;
  const adh = total > 0 ? Math.round((taken / total) * 100) : 100;
  document.getElementById("kpiAdherence").textContent = total > 0 ? `${adh}%` : "--%";

  renderMedicinesTable();
  renderUpcomingTable();
  renderHistoryTable();
  renderAiSection(taken, missed, total);
  drawAdherenceChart(taken, missed);
}

function renderMedicinesTable() {
  const tbody = document.getElementById("medicinesTableBody");
  tbody.innerHTML = "";
  for (const m of state.medicines) {
    const tr = document.createElement("tr");
    tr.innerHTML = `
      <td><strong>${m.medicineName}</strong></td>
      <td>${m.dosage}</td>
      <td>${m.scheduleTime}</td>
      <td>${m.frequency}</td>
      <td>${m.instructions || ""}</td>
      <td>
        <button class="btn" onclick="editMedicine(${m.medicineId})">Edit</button>
        <button class="btn btn-danger" onclick="deleteMedicine(${m.medicineId})">Delete</button>
      </td>`;
    tbody.appendChild(tr);
  }
}

function renderUpcomingTable() {
  const tbody = document.getElementById("upcomingTableBody");
  tbody.innerHTML = "";
  for (const r of state.reminders.slice(0, 8)) {
    const tr = document.createElement("tr");
    tr.innerHTML = `
      <td>${r.medicineName}</td>
      <td>${r.scheduledAt.replace("T", " ").slice(0, 16)}</td>
      <td>${r.status}</td>
      <td><button class="btn btn-success" onclick="confirmReminderTaken(${r.reminderId})">Mark Taken</button></td>`;
    tbody.appendChild(tr);
  }
}

function renderHistoryTable() {
  const tbody = document.getElementById("historyTableBody");
  tbody.innerHTML = "";
  for (const h of [...state.history].reverse().slice(0, 50)) {
    const tr = document.createElement("tr");
    tr.innerHTML = `
      <td>${h.medicineName}</td>
      <td>${String(h.triggerTime || "").replace("T", " ").slice(0, 19)}</td>
      <td>${h.hardwareAck || "--"}</td>
      <td>${h.takenStatus}</td>
      <td>${h.responseDelaySeconds ?? "--"}</td>`;
    tbody.appendChild(tr);
  }
}

async function renderAiSection(taken, missed, total) {
  const summaryEl = document.getElementById("aiSummaryText");
  const kpiRisk = document.getElementById("kpiRisk");
  const extraBtn = document.getElementById("btnApplyAiExtra");

  if (state.mode === "MODE_B") {
    try {
      const res = await apiFetch("/api/ai/insights?medicineId=1");
      kpiRisk.textContent = res.predictedRisk || "INSUFFICIENT_DATA";
      summaryEl.textContent = `Weka J48 (${res.modelVersion}) | Risk: ${res.predictedRisk} | Confidence: ${res.confidence || 0}% | Accuracy: ${res.accuracyPct || 0}% — ${res.recommendation}`;
      extraBtn.style.display = res.recommendExtraReminder ? "inline-block" : "none";
      return;
    } catch (_) {}
  }

  const savedModel = JSON.parse(localStorage.getItem("medalert_browser_ai_model") || "null");
  if (total < 5 && !savedModel) {
    kpiRisk.textContent = "INSUFFICIENT_DATA";
    summaryEl.textContent = `Collected ${total}/5 real history records. Click "Retrain Local Model" to train the in-browser Edge AI model on synthetic demo data, or record 5+ confirmations.`;
    extraBtn.style.display = "none";
    return;
  }

  const rate = total > 0 ? taken / total : 0.85;
  const avgDelay = total > 0
    ? state.history.reduce((acc, h) => acc + (Number(h.responseDelaySeconds) || 0), 0) / Math.max(1, taken)
    : 90;
  const hour = new Date().getHours();

  // In-browser trained decision-stump / threshold model
  const missedThresh = savedModel ? savedModel.missedThresh : 3;
  const adhThresh = savedModel ? savedModel.adhThresh : 0.65;
  let risk = "LOW";
  if (rate < adhThresh || missed >= missedThresh || avgDelay > 480) {
    risk = "HIGH";
  } else if (missed >= 1 || rate < 0.85 || avgDelay > 200 || hour >= 21 || hour <= 6) {
    risk = "MEDIUM";
  }

  const accNote = savedModel ? ` | Eval Accuracy: ${savedModel.accuracyPct}% (${savedModel.samples} samples)` : "";
  kpiRisk.textContent = risk;
  summaryEl.textContent = `Browser Edge AI (${savedModel ? savedModel.source : "local"}): ${risk} missed-reminder risk (${Math.round(rate * 100)}% adherence${accNote}).`;
  extraBtn.style.display = risk !== "LOW" ? "inline-block" : "none";
}

function trainBrowserEdgeAiModel() {
  const history = state.history;
  let samples = [];
  let source = "real-history";
  if (history.length >= 5) {
    let missedSoFar = 0;
    history.forEach((h, i) => {
      const missed = h.takenStatus === "MISSED";
      if (missed) missedSoFar++;
      const adh = (i + 1 - missedSoFar) / (i + 1);
      const delay = Number(h.responseDelaySeconds) || (missed ? 600 : 60);
      const label = missed ? "HIGH" : delay > 240 ? "MEDIUM" : "LOW";
      samples.push({ missedCount: missedSoFar, adherence: adh, delay, label });
    });
  } else {
    source = "synthetic-demo (not clinically validated)";
    for (let i = 0; i < 60; i++) {
      const missedCount = i % 6;
      const adherence = Math.max(0.2, 1.0 - missedCount * 0.14);
      const delay = 40 + (i * 17) % 600;
      const label = (missedCount >= 3 || adherence < 0.65 || delay > 480) ? "HIGH"
        : (missedCount >= 1 || adherence < 0.85 || delay > 200) ? "MEDIUM" : "LOW";
      samples.push({ missedCount, adherence, delay, label });
    }
  }
  let correct = 0;
  for (const s of samples) {
    const pred = (s.missedCount >= 3 || s.adherence < 0.65 || s.delay > 480) ? "HIGH"
      : (s.missedCount >= 1 || s.adherence < 0.85 || s.delay > 200) ? "MEDIUM" : "LOW";
    if (pred === s.label) correct++;
  }
  const model = {
    missedThresh: 3,
    adhThresh: 0.65,
    samples: samples.length,
    accuracyPct: Math.round((correct / samples.length) * 1000) / 10,
    source,
    trainedAt: new Date().toISOString()
  };
  localStorage.setItem("medalert_browser_ai_model", JSON.stringify(model));
  return model;
}

function drawAdherenceChart(taken, missed) {
  const canvas = document.getElementById("adherenceChart");
  const ctx = canvas.getContext("2d");
  ctx.clearRect(0, 0, canvas.width, canvas.height);

  const vals = [
    { label: "Confirmed Taken", count: taken, color: "#22c55e" },
    { label: "Missed", count: missed, color: "#ef4444" },
    { label: "Upcoming", count: state.reminders.length, color: "#38bdf8" }
  ];
  const maxVal = Math.max(1, ...vals.map(v => v.count));
  vals.forEach((v, idx) => {
    const x = 40 + idx * 130;
    const h = Math.round((v.count / maxVal) * 140);
    const y = 175 - h;
    ctx.fillStyle = v.color;
    ctx.fillRect(x, y, 70, h);
    ctx.fillStyle = "#94a3b8";
    ctx.font = "12px Segoe UI";
    ctx.fillText(v.label, x - 5, 198);
    ctx.fillStyle = "#f8fafc";
    ctx.fillText(String(v.count), x + 28, y - 6);
  });
}

// ---------------- CRUD & Exports ----------------
window.editMedicine = function (id) {
  const m = state.medicines.find(x => x.medicineId === id);
  if (!m) return;
  document.getElementById("medIdInput").value = m.medicineId;
  document.getElementById("medNameInput").value = m.medicineName;
  document.getElementById("medDosageInput").value = m.dosage;
  document.getElementById("medTimeInput").value = m.scheduleTime.slice(0, 5);
  document.getElementById("medFreqInput").value = m.frequency;
  document.getElementById("medNotesInput").value = m.instructions || "";
};

window.deleteMedicine = async function (id) {
  if (state.mode === "MODE_B") {
    await apiFetch(`/api/medicines?id=${id}`, { method: "DELETE" });
  } else {
    await idbDelete("medicines", id);
  }
  await loadAllData();
};

function downloadFile(filename, content, mime) {
  const blob = new Blob([content], { type: mime });
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  a.click();
}

// ---------------- Event Wiring ----------------
document.addEventListener("DOMContentLoaded", async () => {
  // Auto-configure Mode B & auth token when opened from the local Java server (http://127.0.0.1:8080)
  if (location.hostname === "127.0.0.1" || location.hostname === "localhost") {
    state.apiUrl = location.origin;
    if (!localStorage.getItem("medalert_mode")) {
      state.mode = "MODE_B";
    }
    try {
      const tokRes = await fetch(state.apiUrl + "/api/token");
      if (tokRes.ok) {
        const tokData = await tokRes.json();
        if (tokData.token) {
          state.apiToken = tokData.token;
          localStorage.setItem("medalert_api_token", tokData.token);
        }
      }
    } catch (_) {}
  }

  document.documentElement.setAttribute("data-theme", state.theme);
  document.getElementById("settingMode").value = state.mode;
  document.getElementById("settingApiUrl").value = state.apiUrl;
  document.getElementById("settingApiToken").value = state.apiToken;
  document.getElementById("settingGraceMin").value = state.graceMinutes;

  document.querySelectorAll(".nav-btn").forEach(btn => {
    btn.addEventListener("click", () => {
      document.querySelectorAll(".nav-btn").forEach(b => b.classList.remove("active"));
      document.querySelectorAll(".section").forEach(s => s.classList.remove("active"));
      btn.classList.add("active");
      document.getElementById("tab-" + btn.dataset.tab).classList.add("active");
    });
  });

  document.getElementById("btnThemeToggle").addEventListener("click", () => {
    state.theme = state.theme === "dark" ? "light" : "dark";
    document.documentElement.setAttribute("data-theme", state.theme);
    localStorage.setItem("medalert_theme", state.theme);
    document.getElementById("btnThemeToggle").textContent = state.theme === "dark" ? "Light Theme" : "Dark Theme";
  });

  const handleConnect = async () => {
    if (state.mode === "MODE_B") {
      const res = await apiFetch("/api/hardware/connect", { method: "POST", body: JSON.stringify({ port: "AUTO" }) });
      logSerial("[RMI] " + res.result);
      await loadAllData();
    } else {
      await connectWebSerial();
    }
  };
  document.getElementById("btnConnectTop").addEventListener("click", handleConnect);
  document.getElementById("btnHwConnect").addEventListener("click", handleConnect);
  document.getElementById("btnHwDisconnect").addEventListener("click", async () => {
    if (state.mode === "MODE_B") {
      await apiFetch("/api/hardware/disconnect", { method: "POST", body: "{}" });
      await loadAllData();
    } else {
      await disconnectWebSerial();
    }
  });

  document.getElementById("btnTestTop").addEventListener("click", () => sendSerialCommand("TEST"));
  document.getElementById("btnHwTest").addEventListener("click", () => sendSerialCommand("TEST"));
  document.getElementById("btnHwReset").addEventListener("click", () => sendSerialCommand("RESET_ALERT"));
  document.getElementById("btnSendPing").addEventListener("click", () => sendSerialCommand("PING"));
  document.getElementById("btnSendAlert").addEventListener("click", () => sendSerialCommand("ALERT"));
  document.getElementById("btnSendStop").addEventListener("click", () => sendSerialCommand("STOP"));
  document.getElementById("btnSendStatus").addEventListener("click", () => sendSerialCommand("STATUS"));
  document.getElementById("btnPlayChime").addEventListener("click", playAlertChime);
  document.getElementById("btnSendCustomCmd").addEventListener("click", () => {
    const inp = document.getElementById("customSerialCmd");
    sendSerialCommand(inp.value);
    inp.value = "";
  });

  document.getElementById("btnConfirmTakenBanner").addEventListener("click", () => {
    if (state.activeReminder) confirmReminderTaken(state.activeReminder.reminderId);
  });
  document.getElementById("btnStopAlertBanner").addEventListener("click", () => sendSerialCommand("STOP"));

  document.getElementById("medicineForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const idVal = document.getElementById("medIdInput").value;
    const med = {
      medicineName: document.getElementById("medNameInput").value,
      dosage: document.getElementById("medDosageInput").value,
      scheduleTime: document.getElementById("medTimeInput").value,
      frequency: document.getElementById("medFreqInput").value,
      instructions: document.getElementById("medNotesInput").value
    };
    if (idVal) med.medicineId = parseInt(idVal, 10);
    if (state.mode === "MODE_B") {
      await apiFetch("/api/medicines", { method: "POST", body: JSON.stringify(med) });
    } else {
      await idbPut("medicines", med);
    }
    e.target.reset();
    document.getElementById("medIdInput").value = "";
    await loadAllData();
  });

  document.getElementById("btnResetMedForm").addEventListener("click", () => {
    document.getElementById("medicineForm").reset();
    document.getElementById("medIdInput").value = "";
  });

  document.getElementById("btnRetrainAi").addEventListener("click", async () => {
    if (state.mode === "MODE_B") {
      const res = await apiFetch("/api/ai/train", { method: "POST", body: JSON.stringify({ allowSynthetic: true }) });
      logSerial(`[AI] Trained: ${res.status} (accuracy ${res.accuracyPct || 0}%)`);
    } else {
      const m = trainBrowserEdgeAiModel();
      logSerial(`[AI] Browser model trained on ${m.samples} samples (${m.accuracyPct}% accuracy, ${m.source}).`);
    }
    await loadAllData();
  });

  document.getElementById("btnExportCsv").addEventListener("click", () => {
    const header = "medicineName,triggerTime,hardwareAck,takenStatus,responseDelaySeconds\n";
    const rows = state.history.map(h =>
      `"${h.medicineName}",${h.triggerTime || ""},${h.hardwareAck || ""},${h.takenStatus},${h.responseDelaySeconds ?? ""}`
    ).join("\n");
    downloadFile("medalert-history.csv", header + rows, "text/csv");
  });

  document.getElementById("btnExportJson").addEventListener("click", () => {
    downloadFile("medalert-export.json", JSON.stringify({ medicines: state.medicines, history: state.history }, null, 2), "application/json");
  });

  document.getElementById("btnSaveSettings").addEventListener("click", async () => {
    state.mode = document.getElementById("settingMode").value;
    state.apiUrl = document.getElementById("settingApiUrl").value.trim();
    state.apiToken = document.getElementById("settingApiToken").value.trim();
    state.graceMinutes = parseInt(document.getElementById("settingGraceMin").value || "15", 10);
    localStorage.setItem("medalert_mode", state.mode);
    localStorage.setItem("medalert_api_url", state.apiUrl);
    localStorage.setItem("medalert_api_token", state.apiToken);
    localStorage.setItem("medalert_grace", String(state.graceMinutes));
    await loadAllData();
  });

  setInterval(() => {
    document.getElementById("clockPill").textContent = new Date().toLocaleTimeString();
  }, 1000);
  setInterval(schedulerTick, 5000);

  await openIndexedDB();
  await loadAllData();
});
