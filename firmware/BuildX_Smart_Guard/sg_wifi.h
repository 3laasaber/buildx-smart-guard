// Wi-Fi station + fallback access point + local web server (GET /, GET /api, POST /mute, GET /config).
// Home Wi-Fi credentials are never hard-coded: they arrive over authenticated BLE provisioning.
#pragma once
#include <WiFi.h>
#include <WebServer.h>
#include "sg_config.h"
#include "sg_state.h"
#include "sg_storage.h"
#include "sg_json.h"

extern const char DASHBOARD_HTML[] PROGMEM;

class SgWifi {
 public:
  void begin(const Identity& id) {
    apPass_ = id.apPass;
    WiFi.persistent(false);       // we manage credentials in our own NVS blob
    WiFi.setAutoReconnect(false); // explicit reconnect with exponential backoff
    WiFi.mode(WIFI_STA);
    hasCreds_ = store::loadWifi(creds_);
    if (hasCreds_) { LOGF("WIFI", "stored network: %s", creds_.ssid); startSta(millis()); }
    else LOGF("WIFI", "no home network configured — setup AP available");
    setupServer();
  }

  // Non-blocking maintenance; call every loop.
  void loop(uint32_t now, bool apAlwaysOn) {
    bool connected = WiFi.status() == WL_CONNECTED;
    if (connected && !wasConnected_) {
      backoff_ = SG_STA_BACKOFF_MIN_MS; disconnectedSince_ = 0;
      LOGF("WIFI", "connected to %s, IP %s, RSSI %d", creds_.ssid, WiFi.localIP().toString().c_str(), WiFi.RSSI());
      configTime(0, 0, "pool.ntp.org", "time.google.com", "time.cloudflare.com");
      if (provisionPending_) { provisionResult_ = 1; provisionPending_ = false; }
    }
    if (!connected && wasConnected_) { disconnectedSince_ = now; LOGF("WIFI", "disconnected"); }
    wasConnected_ = connected;

    if (hasCreds_ && !connected && (int32_t)(now - nextAttempt_) >= 0) startSta(now);
    if (provisionPending_ && now - provisionStart_ > 20000) {
      provisionPending_ = false; provisionResult_ = 2;
      LOGF("WIFI", "provisioning: could not join %s", creds_.ssid);
    }

    // Fallback AP: no credentials, or STA down > 60 s, or explicitly always on.
    bool wantAp = apAlwaysOn || !hasCreds_ || (!connected && disconnectedSince_ && now - disconnectedSince_ > SG_AP_FALLBACK_MS) ||
                  (!connected && !disconnectedSince_ && hasCreds_ && now > SG_AP_FALLBACK_MS && !everConnected_);
    if (wantAp != apActive_) setAp(wantAp);
    if (connected) everConnected_ = true;

    if (scanRequested_) {
      int r = WiFi.scanComplete();
      if (r >= 0 || r == WIFI_SCAN_FAILED) { scanResults_ = r; scanRequested_ = false; scanReady_ = true; }
    }
    server_.handleClient();

    portENTER_CRITICAL(&stateMux);
    g_net.wifi = !hasCreds_ ? WIFI_NOT_CONFIGURED : connected ? WIFI_CONNECTED : (disconnectedSince_ ? WIFI_DISCONNECTED : WIFI_CONNECTING);
    g_net.rssi = connected ? (int8_t)WiFi.RSSI() : 0;
    g_net.apActive = apActive_;
    portEXIT_CRITICAL(&stateMux);
    if (connected) { String ip = WiFi.localIP().toString(); strncpy(g_net.ip, ip.c_str(), 15); }
    else strncpy(g_net.ip, apActive_ ? "192.168.4.1" : "", 15);
  }

  // Provisioning from BLE: save, then try to join; result reported via provisionResult().
  void provision(const char* ssid, const char* pass) {
    store::saveWifi(ssid, pass);
    hasCreds_ = store::loadWifi(creds_);
    provisionPending_ = true; provisionResult_ = 0; provisionStart_ = millis();
    WiFi.disconnect();
    startSta(millis());
    LOGF("CFG", "Wi-Fi credentials updated for %s (password not logged)", ssid);
  }
  // 0 = none/pending, 1 = connected, 2 = failed. Reading clears it.
  int takeProvisionResult() { int r = provisionResult_; if (r) provisionResult_ = 0; return r; }
  bool provisioning() const { return provisionPending_; }

  void forget() {
    store::clearWifi(); hasCreds_ = false; WiFi.disconnect(true, false);
    LOGF("CFG", "Wi-Fi credentials erased");
  }

  void requestScan() {
    if (scanRequested_) return;
    if (WiFi.getMode() == WIFI_OFF) WiFi.mode(WIFI_STA);
    WiFi.scanDelete();
    WiFi.scanNetworks(true /*async*/, false /*hidden*/);
    scanRequested_ = true; scanReady_ = false;
  }
  // Returns JSON list of 2.4 GHz networks (strongest first, max 15) once ready.
  bool takeScanJson(String& out) {
    if (!scanReady_) return false;
    scanReady_ = false;
    JsonDocument d; d["op"] = "scan";
    JsonArray a = d["networks"].to<JsonArray>();
    int n = scanResults_ > 15 ? 15 : scanResults_;
    for (int i = 0; i < n; i++) {
      JsonObject o = a.add<JsonObject>();
      o["ssid"] = WiFi.SSID(i); o["rssi"] = WiFi.RSSI(i); o["secure"] = WiFi.encryptionType(i) != WIFI_AUTH_OPEN;
    }
    WiFi.scanDelete();
    serializeJson(d, out);
    return true;
  }

  bool connected() const { return WiFi.status() == WL_CONNECTED; }
  const char* ssid() const { return hasCreds_ ? creds_.ssid : ""; }

  // Hooks into the main sketch for the local mute endpoint.
  std::function<bool(bool& mutedNow, const char*& reason)> onMuteToggle;

 private:
  WebServer server_{80};
  WifiCreds creds_;
  bool hasCreds_ = false, apActive_ = false, wasConnected_ = false, everConnected_ = false;
  uint32_t nextAttempt_ = 0, backoff_ = SG_STA_BACKOFF_MIN_MS, disconnectedSince_ = 0;
  bool provisionPending_ = false; int provisionResult_ = 0; uint32_t provisionStart_ = 0;
  bool scanRequested_ = false, scanReady_ = false; int scanResults_ = 0;
  const char* apPass_ = "";

  void startSta(uint32_t now) {
    WiFi.mode(apActive_ ? WIFI_AP_STA : WIFI_STA);
    WiFi.begin(creds_.ssid, creds_.pass);
    nextAttempt_ = now + backoff_;
    backoff_ = backoff_ * 2 > SG_STA_BACKOFF_MAX_MS ? SG_STA_BACKOFF_MAX_MS : backoff_ * 2;
    LOGF("WIFI", "connecting to %s (next retry in %lus)", creds_.ssid, (unsigned long)(nextAttempt_ - now) / 1000);
  }

  void setAp(bool on) {
    if (on) {
      WiFi.mode(WIFI_AP_STA);
      WiFi.softAPConfig(IPAddress(192, 168, 4, 1), IPAddress(192, 168, 4, 1), IPAddress(255, 255, 255, 0));
      bool ok = WiFi.softAP(SG_AP_SSID, apPass_, 6, 0, 2);  // WPA2, unique per-device password
      LOGF("WIFI", "local AP %s at 192.168.4.1: %s", SG_AP_SSID, ok ? "on" : "FAILED");
    } else {
      WiFi.softAPdisconnect(true);
      WiFi.mode(WIFI_STA);
      LOGF("WIFI", "local AP off");
    }
    apActive_ = on;
  }

  void cors() { server_.sendHeader("Cache-Control", "no-store"); }

  void setupServer() {
    server_.on("/", HTTP_GET, [this]() { cors(); server_.send_P(200, "text/html", DASHBOARD_HTML); });
    server_.on("/api", HTTP_GET, [this]() {
      Snapshot s = snapshotCopy(); NetStatus n; portENTER_CRITICAL(&stateMux); n = g_net; portEXIT_CRITICAL(&stateMux);
      JsonDocument d; sgjson::telemetry(d, s, n);
      String out; serializeJson(d, out);
      cors(); server_.send(200, "application/json", out);
    });
    server_.on("/config", HTTP_GET, [this]() {  // read-only; changes require authenticated BLE or cloud commands
      JsonDocument d; sgjson::config(d, configCopy());
      String out; serializeJson(d, out);
      cors(); server_.send(200, "application/json", out);
    });
    // Toggle the permitted warning-level mute. Danger/critical are never muted (firmware-enforced).
    server_.on("/mute", HTTP_POST, [this]() {
      bool muted = false; const char* reason = "";
      bool ok = onMuteToggle ? onMuteToggle(muted, reason) : false;
      char out[96]; snprintf(out, sizeof out, "{\"ok\":%s,\"muted\":%s,\"reason\":\"%s\"}", ok ? "true" : "false", muted ? "true" : "false", reason);
      cors(); server_.send(ok ? 200 : 409, "application/json", out);
    });
    server_.onNotFound([this]() { server_.send(404, "application/json", "{\"error\":\"not_found\"}"); });
    server_.begin();
  }
};
