/*
 * BuildX Smart Guard — ESP32-C3 Super Mini firmware
 * BuildX HUE — Horus University, Egypt · https://buildxhue.com
 *
 * Local safety functions (sensing, TFT, LEDs, buzzer, saved configuration) run in loop() and never wait
 * on the network. BLE runs in the NimBLE host task, cloud I/O in its own FreeRTOS task.
 *
 * EDUCATIONAL PROTOTYPE — NOT a certified fire alarm, gas detector or life-safety device.
 *
 * Board: "ESP32C3 Dev Module" (arduino-esp32 core 3.x), USB CDC On Boot: Enabled, Flash 4MB,
 * Partition scheme: "Huge APP (3MB No OTA/1MB SPIFFS)" (BLE + Wi-Fi + TLS need the space).
 * Libraries: see firmware/README.md (Adafruit GFX, Adafruit ST7735 and ST7789, DHT sensor library for ESPx,
 * NimBLE-Arduino 2.x, ArduinoJson 7.x).
 */
#include "HWCDC.h"
#include <esp_attr.h>
#include <esp_system.h>
HWCDC USBSerial;  // proven USB diagnostic method on this board — keep

#include "sg_config.h"
#include "sg_logic.h"
#include "sg_state.h"
#include "sg_storage.h"
#include "sg_io.h"
#include "sg_display.h"
#include "sg_json.h"
#include "sg_ble.h"
#include "sg_dashboard.h"
#include "sg_wifi.h"
#include "sg_cloud.h"

// ------------------------------------------------------------------ shared state definitions
portMUX_TYPE stateMux = portMUX_INITIALIZER_UNLOCKED;
Snapshot g_snap;
NetStatus g_net;
sg::Config g_cfg;
char g_deviceId[20];
QueueHandle_t g_cmdQueue, g_cloudAckQueue, g_alertQueue;
volatile bool g_publishNow = false;
volatile bool g_configChanged = true;  // report actual config once after boot
BleEvents g_bleEvents;
SgBle g_ble;

static Identity g_id;
static Sensors sensors;
static Outputs outputs;
static Display display;
static SgWifi wifi;
static SgCloud cloud;
static sg::AlarmEngine alarmEngine;
static sg::EventDetector events;
static sg::CommandGuard guard;

static uint32_t lastPacketMs = 0, lastDisplayMs = 0, lastLogMs = 0, lastHeapMs = 0, lastEvalMs = 0;
static uint32_t pairingShownAt = 0;
// Retained across a warm reset; a failed BLE startup gets one local-only recovery boot.
RTC_NOINIT_ATTR static uint32_t bleStartupMarker;
static constexpr uint32_t BLE_STARTUP_MAGIC = 0x5347424cUL;
static uint16_t seq = 0;
static sg::Severity lastOverall = sg::NORMAL;
static bool lastSensorError = false;

// Calibration (non-blocking, explicit user request over authenticated BLE only)
struct Calib { bool active; char step[16]; char id[24]; uint16_t conn; uint32_t start, lastSample; uint32_t sum; uint16_t n; };
static Calib calib = {};

// ------------------------------------------------------------------ helpers
static void makeDeviceId() {
  uint64_t mac = ESP.getEfuseMac();
  snprintf(g_deviceId, sizeof g_deviceId, "sg-%02x%02x%02x%02x%02x%02x",
           (uint8_t)(mac), (uint8_t)(mac >> 8), (uint8_t)(mac >> 16), (uint8_t)(mac >> 24), (uint8_t)(mac >> 32), (uint8_t)(mac >> 40));
}

static void routeAck(CommandAck& a) {
  a.atMs = epochMsNow();
  LOGF("CMD", "%s %s -> %s %s", a.type, a.id, a.status[0] ? a.status : "(dup)", a.reason);
  if (a.source == SRC_CLOUD) {
    xQueueSend(g_cloudAckQueue, &a, 0);
  } else if (a.source == SRC_BLE) {
    JsonDocument d; d["id"] = a.id; d["type"] = a.type; d["status"] = a.status; d["reason"] = a.reason; d["revision"] = a.revision;
    char buf[200]; serializeJson(d, buf, sizeof buf);
    g_ble.sendAck(a.bleConn, buf);
  }
}

static bool commitConfig(const sg::Config& next) {
  if (!store::saveConfig(next)) return false;   // keep the last valid configuration on write failure
  portENTER_CRITICAL(&stateMux); g_cfg = next; portEXIT_CRITICAL(&stateMux);
  g_configChanged = true;
  return true;
}

static void executeCommand(PendingCommand& pc, uint32_t now) {
  CommandAck ack; memset(&ack, 0, sizeof ack);
  strncpy(ack.id, pc.id, sizeof(ack.id) - 1); strncpy(ack.type, pc.type, sizeof(ack.type) - 1);
  ack.source = pc.source; ack.bleConn = pc.bleConn;
  sg::Config cfg = configCopy();
  ack.revision = cfg.revision;

  sg::CommandMeta m = {pc.id, pc.deviceId[0] ? pc.deviceId : nullptr, pc.createdAt, pc.expiresAt};
  sg::CmdResult r = guard.check(m, g_deviceId, epochMsNow(), now, pc.source == SRC_CLOUD);
  if (r == sg::CMD_DUPLICATE) { ack.status[0] = 0; routeAck(ack); return; }  // already answered: only clean up
  if (r != sg::CMD_OK) {
    strcpy(ack.status, "rejected"); strncpy(ack.reason, sg::cmdResultName(r), sizeof(ack.reason) - 1);
    if (r != sg::CMD_RATE_LIMITED && r != sg::CMD_CLOCK_UNSYNCED) { guard.remember(m, now); store::saveGuard(guard); }
    routeAck(ack); return;
  }
  guard.remember(m, now);
  store::saveGuard(guard);

  auto reject = [&](const char* why) { strcpy(ack.status, "rejected"); strncpy(ack.reason, why, sizeof(ack.reason) - 1); routeAck(ack); };
  auto applied = [&](const char* note) { strcpy(ack.status, "applied"); strncpy(ack.reason, note, sizeof(ack.reason) - 1); ack.revision = configCopy().revision; routeAck(ack); };
  const char* t = pc.type;

  if (!strcmp(t, "config_set")) {
    if (pc.hasBaseRevision && pc.baseRevision != cfg.revision) return reject("revision_conflict");
    sg::FieldUpdate ups[16];
    for (int i = 0; i < pc.nFields; i++) { ups[i].name = pc.fieldName[i]; ups[i].value = pc.fieldVal[i]; }
    sg::Config next = cfg; const char* bad = nullptr;
    sg::ConfigError e = sg::applyUpdates(next, ups, pc.nFields, pc.localAuth, &bad);
    if (e != sg::CFG_OK) {
      char why[48]; snprintf(why, sizeof why, "%s%s%s", sg::configErrorName(e), bad ? ":" : "", bad ? bad : "");
      return reject(why);
    }
    if (!commitConfig(next)) return reject("persist_failed");
    LOGF("CFG", "configuration rev %lu applied (%u fields) via %s", (unsigned long)next.revision, pc.nFields, pc.source == SRC_BLE ? "BLE" : "cloud");
    return applied("");
  }
  if (!strcmp(t, "config_defaults")) {
    sg::Config d = sg::defaultConfig();
    d.waterDryRaw = cfg.waterDryRaw; d.waterWetRaw = cfg.waterWetRaw; d.smokeBaselineRaw = cfg.smokeBaselineRaw; d.apAlwaysOn = cfg.apAlwaysOn;
    d.revision = cfg.revision + 1;
    if (sg::validateConfig(d) != sg::CFG_OK) { d.waterDryRaw = 150; d.waterWetRaw = 2600; }
    if (!commitConfig(d)) return reject("persist_failed");
    return applied("defaults_restored");
  }
  if (!strcmp(t, "mute")) {
    if (!alarmEngine.requestMute(now, cfg)) return reject("only_warning_level_can_be_muted");
    return applied("muted");
  }
  if (!strcmp(t, "unmute")) { alarmEngine.unmute(); return applied("unmuted"); }
  if (!strcmp(t, "led_test") || !strcmp(t, "buzzer_test")) {
    if (!outputs.startTest(!strcmp(t, "led_test") ? 1 : 2, now, snapshotCopy())) return reject("alarm_active");
    return applied("test_running");
  }
  if (!strcmp(t, "calibrate")) {
    if (pc.source != SRC_BLE || !pc.localAuth) return reject("requires_authenticated_nearby_access");
    if (!pc.confirm) return reject("confirmation_required");
    if (strcmp(pc.step, "water_dry") && strcmp(pc.step, "water_wet") && strcmp(pc.step, "smoke_baseline")) return reject("unknown_step");
    if (calib.active) return reject("calibration_busy");
    calib = {}; calib.active = true; strncpy(calib.step, pc.step, 15); strncpy(calib.id, pc.id, 23);
    calib.conn = pc.bleConn; calib.start = now;
    strcpy(ack.status, "pending"); strcpy(ack.reason, "sampling_3s"); routeAck(ack);
    return;
  }
  if (!strcmp(t, "wifi_forget")) {
    if (pc.source != SRC_BLE || !pc.localAuth) return reject("requires_authenticated_nearby_access");
    wifi.forget();
    return applied("wifi_forgotten");
  }
  reject("unknown_type");
}

static void finishCalibration(uint32_t now) {
  CommandAck ack; memset(&ack, 0, sizeof ack);
  strncpy(ack.id, calib.id, 23); strcpy(ack.type, "calibrate"); ack.source = SRC_BLE; ack.bleConn = calib.conn;
  calib.active = false;
  uint16_t v = calib.n ? calib.sum / calib.n : 0;
  sg::Config cfg = configCopy(), next = cfg;
  Snapshot s = snapshotCopy();
  sg::FieldUpdate up;
  if (!strcmp(calib.step, "smoke_baseline")) {
    // Never adopt a hazardous or implausible reading as "clean air". Informational only: thresholds are not shifted.
    if (s.alarm.warmup) { strcpy(ack.status, "rejected"); strcpy(ack.reason, "sensor_warming_up"); routeAck(ack); return; }
    if (s.alarm.overall != sg::NORMAL || v + 100 >= cfg.smokeWarn || v < 100) {
      strcpy(ack.status, "rejected"); strcpy(ack.reason, "reading_not_clean_air"); routeAck(ack); return;
    }
    up = {"smokeBaselineRaw", v};
  } else if (!strcmp(calib.step, "water_dry")) up = {"waterDryRaw", v};
  else up = {"waterWetRaw", v};
  const char* bad = nullptr;
  sg::ConfigError e = sg::applyUpdates(next, &up, 1, true, &bad);
  if (e != sg::CFG_OK) { strcpy(ack.status, "rejected"); snprintf(ack.reason, sizeof ack.reason, "%s", sg::configErrorName(e)); routeAck(ack); return; }
  if (!commitConfig(next)) { strcpy(ack.status, "rejected"); strcpy(ack.reason, "persist_failed"); routeAck(ack); return; }
  strcpy(ack.status, "applied"); snprintf(ack.reason, sizeof ack.reason, "%s=%u", up.name, v); ack.revision = next.revision;
  routeAck(ack);
}

static bool localMuteToggle(bool& mutedNow, const char*& reason) {
  if (alarmEngine.muted()) { alarmEngine.unmute(); mutedNow = false; reason = "unmuted"; return true; }
  if (alarmEngine.requestMute(millis(), configCopy())) { mutedNow = true; reason = "muted"; return true; }
  mutedNow = false; reason = "only_warning_level_can_be_muted"; return false;
}

// ------------------------------------------------------------------ USB serial console
static char lineBuf[768]; static size_t lineLen = 0;

static void handleLine(char* line) {
  if (!strncmp(line, "SGPROV ", 7)) {
    JsonDocument d;
    if (deserializeJson(d, line + 7)) { LOGF("CFG", "SGPROV: invalid JSON"); return; }
    const char* apiKey = d["apiKey"] | ""; const char* dbUrl = d["dbUrl"] | "";
    const char* email = d["email"] | ""; const char* pw = d["password"] | "";
    if (strlen(apiKey) < 20 || strlen(apiKey) >= sizeof(g_id.apiKey) || strncmp(dbUrl, "https://", 8) || strlen(dbUrl) >= sizeof(g_id.dbUrl) ||
        !strchr(email, '@') || strlen(email) >= sizeof(g_id.email) || strlen(pw) < 16 || strlen(pw) >= sizeof(g_id.password)) {
      LOGF("CFG", "SGPROV: rejected (missing or invalid fields)"); return;
    }
    strcpy(g_id.apiKey, apiKey); strcpy(g_id.dbUrl, dbUrl);
    size_t L = strlen(g_id.dbUrl); while (L && g_id.dbUrl[L - 1] == '/') g_id.dbUrl[--L] = 0;
    strcpy(g_id.email, email); strcpy(g_id.password, pw);
    g_id.cloudProvisioned = 1; g_id.claimPushed = 0;
    store::saveIdentity(g_id);
    memset(line, 0, strlen(line));  // scrub the secret from the buffer
    portENTER_CRITICAL(&stateMux); g_net.cloudProvisioned = true; portEXIT_CRITICAL(&stateMux);
    LOGF("CFG", "cloud credentials stored (not displayed). Device ID %s", g_deviceId);
  } else if (!strcmp(line, "SGWIPE CONFIRM")) {
    store::wipeAll(); g_ble.clearBonds();
    LOGF("CFG", "rebooting after factory wipe"); delay(300); ESP.restart();
  } else if (!strcmp(line, "SGBLE CLEARBONDS")) {
    g_ble.clearBonds(); LOGF("BLE", "all bonds cleared");
  } else if (!strcmp(line, "id")) {
    LOGF("ID", "device id %s, fw %s, cloud provisioned: %s", g_deviceId, SG_FW_VERSION, g_id.cloudProvisioned ? "yes" : "no");
  } else if (!strcmp(line, "status")) {
    Snapshot s = snapshotCopy();
    LOGF("SYS", "state=%s sev=%d smoke=%u water=%u%% T=%.1f H=%.1f dht=%d wifi=%d cloud=%d(%s) ble=%u heap=%u",
         stateName(s), s.alarm.overall, s.smokeFiltered, s.waterPct, s.temperatureC, s.humidityPct, s.dhtValid,
         g_net.wifi, g_net.cloud, g_net.cloudError, g_net.bleClients, ESP.getFreeHeap());
  } else if (!strcmp(line, "config")) {
    JsonDocument d; sgjson::config(d, configCopy()); String o; serializeJson(d, o); LOGF("CFG", "%s", o.c_str());
  } else if (line[0]) {
    LOGF("SYS", "commands: id | status | config | SGPROV {json} | SGBLE CLEARBONDS | SGWIPE CONFIRM");
  }
}

static void serialConsole() {
  while (USBSerial.available()) {
    char c = USBSerial.read();
    if (c == '\r') continue;
    if (c == '\n') { lineBuf[lineLen] = 0; handleLine(lineBuf); lineLen = 0; continue; }
    if (lineLen < sizeof(lineBuf) - 1) lineBuf[lineLen++] = c;
  }
}

// ------------------------------------------------------------------ setup / loop
void setup() {
  outputs.begin();  // first: put GPIO 8 (strapping, active-LOW LED) and the buzzer in a safe state
  USBSerial.begin(115200);
  delay(300);
  makeDeviceId();
  LOGF("SYS", "BuildX Smart Guard fw %s — device id %s", SG_FW_VERSION, g_deviceId);
  LOGF("SYS", "educational prototype — not a certified safety device");

  g_cfg = store::loadConfig();
  g_id = store::loadIdentity();
  store::loadGuard(guard);
  memset(&g_net, 0, sizeof g_net);
  g_net.cloudProvisioned = g_id.cloudProvisioned;
  memset(&g_snap, 0, sizeof g_snap);

  g_cmdQueue = xQueueCreate(4, sizeof(PendingCommand));
  g_cloudAckQueue = xQueueCreate(6, sizeof(CommandAck));
  g_alertQueue = xQueueCreate(12, sizeof(AlertMsg));  // bounded offline event buffer

  sensors.begin();
  display.begin();
  alarmEngine.restartWarmup(millis());
  LOGF("SENSOR", "MQ-2 startup warmup %lus (this is NOT the 24-48 h burn-in a new sensor needs)", sg::WARMUP_MS / 1000);

  const bool recoverBle = bleStartupMarker == BLE_STARTUP_MAGIC && esp_reset_reason() != ESP_RST_POWERON;
  bleStartupMarker = 0;
  if (recoverBle) {
    LOGF("BLE", "previous BLE startup reset; skipping BLE on this boot. Power-cycle to retry.");
  } else {
    bleStartupMarker = BLE_STARTUP_MAGIC;
    LOGF("SYS", "starting BLE");
    g_ble.begin();
    bleStartupMarker = 0;
    LOGF("SYS", "BLE startup complete: %s", g_ble.ready() ? "ready" : "unavailable");
  }
  LOGF("SYS", "starting Wi-Fi");
  wifi.onMuteToggle = localMuteToggle;
  wifi.begin(g_id);
  LOGF("SYS", "starting cloud task");
  cloud.begin(&g_id);
  LOGF("SYS", "startup complete");
  enableLoopWDT();  // loop() must never block for seconds
  delay(1200);
  display.clearOverlay();
}

void loop() {
  uint32_t now = millis();
  serialConsole();
  sg::Config cfg = configCopy();
  sensors.poll(now, cfg);

  // ---- alarm evaluation (every 100 ms) ----
  if (now - lastEvalMs >= 100) {
    lastEvalMs = now;
    sg::Inputs in;
    in.nowMs = now;
    in.smokeValid = sensors.smokeReady(); in.smokeFiltered = sensors.smokeFiltered;
    in.waterValid = sensors.waterReady; in.waterPct = sensors.waterPct;
    in.dhtValid = sensors.dht.valid(now, cfg.dhtSampleMs); in.temperatureC = sensors.dht.t; in.humidityPct = sensors.dht.h;
    sg::AlarmOutput o = alarmEngine.evaluate(in, cfg);
    bool suspect = sensors.smokeHealth.suspect(sensors.smokeFiltered, o.warmup, now);
    bool sensorError = !in.dhtValid || suspect;

    portENTER_CRITICAL(&stateMux);
    g_snap.alarm = o; g_snap.smokeRaw = sensors.smokeRaw; g_snap.smokeFiltered = sensors.smokeFiltered;
    g_snap.waterRaw = sensors.waterFiltered; g_snap.waterPct = sensors.waterPct;
    g_snap.dhtValid = in.dhtValid; g_snap.temperatureC = in.temperatureC; g_snap.humidityPct = in.humidityPct;
    g_snap.smokeSuspect = suspect; g_snap.sensorError = sensorError;
    g_snap.uptimeS = now / 1000; g_snap.epochMs = epochMsNow();
    portEXIT_CRITICAL(&stateMux);

    // Transitions -> cloud events (edge-triggered, bounded queue) + immediate publish
    sg::EventType ev[6]; sg::Severity sv[6];
    int n = events.step(o, sensorError, ev, sv, 6);
    for (int i = 0; i < n; i++) {
      LOGF("ALARM", "event %s (severity %d) smoke=%u water=%u%%", sg::eventName(ev[i]), sv[i], sensors.smokeFiltered, sensors.waterPct);
      if (g_id.cloudProvisioned) {
        AlertMsg a = {ev[i], sv[i], sensors.smokeFiltered, sensors.waterPct, in.temperatureC, in.humidityPct, in.dhtValid};
        if (xQueueSend(g_alertQueue, &a, 0) != pdTRUE) LOGF("ALARM", "offline event buffer full — oldest kept, newest dropped");
      }
    }
    if (o.overall != lastOverall || sensorError != lastSensorError) {
      LOGF("ALARM", "severity %d -> %d", lastOverall, o.overall);
      lastOverall = o.overall; lastSensorError = sensorError; g_publishNow = true;
    }
  }

  Snapshot s = snapshotCopy();
  outputs.update(s, cfg, now);

  // ---- 1 Hz telemetry packet (BLE notify) ----
  if (now - lastPacketMs >= SG_TELEMETRY_BLE_MS) {
    lastPacketMs = now;
    sg::PacketFields p;
    p.flags = s.alarm.flags; p.severity = s.alarm.overall; p.waterPct = s.waterPct;
    p.smokeRaw = s.smokeFiltered; p.waterRaw = s.waterRaw;
    p.temp100 = sg::toTemp100(s.dhtValid, s.temperatureC); p.hum100 = sg::toHum100(s.dhtValid, s.humidityPct);
    p.uptimeS = s.uptimeS; p.seq = ++seq; p.warmupS = s.alarm.warmupRemainingS;
    uint8_t pkt[20]; sg::encodePacket(p, pkt);
    portENTER_CRITICAL(&stateMux); g_snap.seq = seq; memcpy(g_snap.packet, pkt, 20); portEXIT_CRITICAL(&stateMux);
    g_ble.publishTelemetry(pkt);
    const uint8_t bleCount = g_ble.clients();
    const bool bleAuth = g_ble.anyAuthenticated();
    NetStatus n; portENTER_CRITICAL(&stateMux); g_net.bleClients = bleCount; g_net.bleAuthenticated = bleAuth; n = g_net; portEXIT_CRITICAL(&stateMux);
    g_ble.publishStatus(n, s);
  }

  // ---- BLE events ----
  if (g_bleEvents.legacyCmd >= 0) {
    int8_t c = g_bleEvents.legacyCmd; g_bleEvents.legacyCmd = -1;
    if (c == 0) { alarmEngine.unmute(); LOGF("BLE", "unmute requested"); }
    else LOGF("BLE", "mute requested: %s", alarmEngine.requestMute(now, cfg) ? "accepted" : "refused (not warning level)");
  }
  if (g_bleEvents.wifiScanRequested) { g_bleEvents.wifiScanRequested = false; wifi.requestScan(); }
  { String scan; if (wifi.takeScanJson(scan)) g_ble.sendProv(g_bleEvents.wifiScanConn, scan.c_str()); }
  if (g_bleEvents.wifiSetRequested) {
    g_bleEvents.wifiSetRequested = false;
    wifi.provision(g_bleEvents.wifiSsid, g_bleEvents.wifiPass);
    memset(g_bleEvents.wifiPass, 0, sizeof g_bleEvents.wifiPass);
    g_ble.sendProv(g_bleEvents.wifiSetConn, "{\"op\":\"status\",\"state\":\"connecting\"}");
  }
  if (int r = wifi.takeProvisionResult()) {
    char b[120];
    if (r == 1) snprintf(b, sizeof b, "{\"op\":\"status\",\"state\":\"connected\",\"ip\":\"%s\",\"rssi\":%d}", WiFi.localIP().toString().c_str(), WiFi.RSSI());
    else snprintf(b, sizeof b, "{\"op\":\"status\",\"state\":\"failed\"}");
    g_ble.sendProv(g_bleEvents.wifiSetConn, b);
  }
  if (g_bleEvents.wifiForgetRequested) { g_bleEvents.wifiForgetRequested = false; wifi.forget(); }
  if (g_bleEvents.claimInfoRequested) {
    g_bleEvents.claimInfoRequested = false;
    JsonDocument d; d["op"] = "claim_info"; d["deviceId"] = g_deviceId; d["fw"] = SG_FW_VERSION;
    d["cloudProvisioned"] = (bool)g_id.cloudProvisioned; d["claimRegistered"] = (bool)g_id.claimPushed;
    d["claimCode"] = g_id.claimCode;   // only ever sent over an encrypted, MITM-authenticated link
    d["apPass"] = g_id.apPass;         // lets the app join the local AP (offline mode) without typing it
    char b[300]; serializeJson(d, b, sizeof b);
    g_ble.sendProv(g_bleEvents.claimInfoConn, b);
  }

  // ---- commands ----
  PendingCommand pc;
  if (xQueueReceive(g_cmdQueue, &pc, 0) == pdTRUE) executeCommand(pc, now);
  if (calib.active) {
    if (now - calib.lastSample >= 100) {
      calib.lastSample = now;
      calib.sum += !strcmp(calib.step, "smoke_baseline") ? sensors.smokeFiltered : sensors.waterFiltered; calib.n++;
    }
    if (now - calib.start >= 3000) finishCalibration(now);
  }

  wifi.loop(now, cfg.apAlwaysOn);

  // ---- display ----
  if (g_bleEvents.passkey && !g_bleEvents.passkeyDone && !display.overlayActive()) {
    display.showPairingCode(g_bleEvents.passkey); pairingShownAt = now;
  }
  if (display.overlayActive() && pairingShownAt && (g_bleEvents.passkeyDone || now - pairingShownAt > SG_PAIRING_CODE_SHOW_MS)) {
    g_bleEvents.passkey = 0; pairingShownAt = 0; display.clearOverlay();
  }
  if (now - lastDisplayMs >= SG_DISPLAY_MS) {
    lastDisplayMs = now;
    NetStatus n; portENTER_CRITICAL(&stateMux); n = g_net; portEXIT_CRITICAL(&stateMux);
    char footer[32];
    switch ((now / 4000) % 4) {
      case 0: snprintf(footer, sizeof footer, n.wifi == WIFI_CONNECTED ? "IP %s" : "Wi-Fi: %s", n.wifi == WIFI_CONNECTED ? n.ip :
                       n.wifi == WIFI_NOT_CONFIGURED ? "set up via app" : "reconnecting"); break;
      case 1: if (n.apActive) snprintf(footer, sizeof footer, "AP pw %s", g_id.apPass);
              else snprintf(footer, sizeof footer, "Cloud: %s", n.cloud == CLOUD_ONLINE ? "online" : n.cloud == CLOUD_NOT_PROVISIONED ? "not set up" : n.cloud == CLOUD_NO_CA ? "no root CA" : "offline"); break;
      case 2: snprintf(footer, sizeof footer, "Up %lus  BLE %u", (unsigned long)s.uptimeS, n.bleClients); break;
      default: snprintf(footer, sizeof footer, "ID %s", g_deviceId); break;
    }
    display.render(s, n, footer, now);
  }

  // ---- diagnostics ----
  if (now - lastLogMs >= 5000) {
    lastLogMs = now;
    LOGF("SENSOR", "smoke=%u(raw %u) water=%u%%(raw %u) T=%s H=%s state=%s%s",
         s.smokeFiltered, s.smokeRaw, s.waterPct, s.waterRaw,
         s.dhtValid ? String(s.temperatureC, 1).c_str() : "--", s.dhtValid ? String(s.humidityPct, 0).c_str() : "--",
         stateName(s), s.alarm.muted ? " MUTED" : "");
  }
  if (now - lastHeapMs >= 30000) {
    lastHeapMs = now;
    LOGF("SYS", "uptime %lus heap free %u min %u, wifi=%d cloud=%d ble=%u", (unsigned long)(now / 1000),
         ESP.getFreeHeap(), ESP.getMinFreeHeap(), g_net.wifi, g_net.cloud, g_net.bleClients);
  }
}
