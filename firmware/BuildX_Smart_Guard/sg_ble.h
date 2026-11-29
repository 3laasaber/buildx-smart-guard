// Bluetooth LE GATT server (NimBLE-Arduino 2.x).
//
// Open (no pairing):     telemetry (read/notify), legacy 1-byte mute command, device info, connection status.
// Authenticated only:    config read/write, command ack, Wi-Fi provisioning — these require
//                        LE Secure Connections with MITM protection (passkey shown on the TFT) and bonding.
// See docs/BLE_PROTOCOL.md.
#pragma once
#include <NimBLEDevice.h>
#include "sg_config.h"
#include "sg_state.h"
#include "sg_json.h"

#define SG_UUID(n) "b7a1000" #n "-6e3a-4df2-a891-2d7701b00001"
#define UUID_SERVICE SG_UUID(1)
#define UUID_TELEMETRY SG_UUID(2)
#define UUID_COMMAND SG_UUID(3)
#define UUID_DEVINFO SG_UUID(4)
#define UUID_CONFIG_READ SG_UUID(5)
#define UUID_CONFIG_WRITE SG_UUID(6)
#define UUID_ACK SG_UUID(7)
#define UUID_WIFI_PROV SG_UUID(8)
#define UUID_CONN_STATUS SG_UUID(9)

// Events raised from the NimBLE host task and consumed by the main loop.
struct BleEvents {
  volatile uint32_t passkey = 0;        // !=0 -> show on TFT
  volatile bool passkeyDone = false;    // pairing finished (success or fail)
  volatile int8_t legacyCmd = -1;       // 0 unmute / 1 mute
  volatile bool wifiScanRequested = false;
  volatile uint16_t wifiScanConn = 0;
  volatile bool wifiSetRequested = false;
  char wifiSsid[33]; char wifiPass[65];
  volatile uint16_t wifiSetConn = 0;
  volatile bool wifiForgetRequested = false;
  volatile bool claimInfoRequested = false;
  volatile uint16_t claimInfoConn = 0;
};
extern BleEvents g_bleEvents;

class SgBle;
extern SgBle g_ble;

class SgBle {
 public:
  void begin() {
    LOGF("BLE", "initializing NimBLE");
    NimBLEDevice::init(SG_BLE_NAME);
    if (!NimBLEDevice::isInitialized()) { LOGF("BLE", "init failed; local monitoring remains active"); return; }
    LOGF("BLE", "NimBLE initialized");
    NimBLEDevice::setPower(6);  // dBm
    NimBLEDevice::setMTU(247);
    // LE Secure Connections + MITM + bonding; we can only display -> passkey entry on the phone.
    NimBLEDevice::setSecurityAuth(true, true, true);
    NimBLEDevice::setSecurityIOCap(BLE_HS_IO_DISPLAY_ONLY);

    server_ = NimBLEDevice::createServer();
    if (!server_) { LOGF("BLE", "createServer failed"); return; }
    LOGF("BLE", "server created");
    server_->setCallbacks(&serverCb_);
    server_->advertiseOnDisconnect(true);

    NimBLEService* svc = server_->createService(UUID_SERVICE);
    if (!svc) { LOGF("BLE", "createService failed"); return; }
    telemetry_ = svc->createCharacteristic(UUID_TELEMETRY, NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::NOTIFY);
    command_ = svc->createCharacteristic(UUID_COMMAND, NIMBLE_PROPERTY::WRITE);
    devInfo_ = svc->createCharacteristic(UUID_DEVINFO, NIMBLE_PROPERTY::READ);
    configRead_ = svc->createCharacteristic(UUID_CONFIG_READ,
        NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::READ_ENC | NIMBLE_PROPERTY::READ_AUTHEN);
    configWrite_ = svc->createCharacteristic(UUID_CONFIG_WRITE,
        NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_ENC | NIMBLE_PROPERTY::WRITE_AUTHEN);
    ack_ = svc->createCharacteristic(UUID_ACK,
        NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::READ_ENC | NIMBLE_PROPERTY::READ_AUTHEN | NIMBLE_PROPERTY::NOTIFY);
    wifiProv_ = svc->createCharacteristic(UUID_WIFI_PROV,
        NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_ENC | NIMBLE_PROPERTY::WRITE_AUTHEN | NIMBLE_PROPERTY::NOTIFY);
    connStatus_ = svc->createCharacteristic(UUID_CONN_STATUS, NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::NOTIFY);

    if (!telemetry_ || !command_ || !devInfo_ || !configRead_ || !configWrite_ || !ack_ || !wifiProv_ || !connStatus_) {
      LOGF("BLE", "characteristic creation failed"); return;
    }
    LOGF("BLE", "GATT characteristics created");
    command_->setCallbacks(&cmdCb_);
    configRead_->setCallbacks(&cfgReadCb_);
    configWrite_->setCallbacks(&cfgWriteCb_);
    wifiProv_->setCallbacks(&provCb_);
    devInfo_->setCallbacks(&devInfoCb_);
    svc->start();

    NimBLEAdvertising* adv = NimBLEDevice::getAdvertising();
    if (!adv) { LOGF("BLE", "advertising unavailable"); return; }
    adv->setName(SG_BLE_NAME);
    adv->addServiceUUID(UUID_SERVICE);
    adv->enableScanResponse(true);
    if (!adv->start()) { LOGF("BLE", "advertising start failed"); return; }
    ready_ = true;
    LOGF("BLE", "advertising as %s", SG_BLE_NAME);
  }

  void publishTelemetry(const uint8_t pkt[20]) {
    if (!ready_) return;
    telemetry_->setValue(pkt, 20);
    if (server_->getConnectedCount()) telemetry_->notify();
  }

  // 8-byte connection status: wifiState, rssi, cloudState, apActive, timeSynced, cloudProvisioned, bleAuth, sensorFaults
  void publishStatus(const NetStatus& n, const Snapshot& s) {
    if (!ready_) return;
    uint8_t b[8] = {(uint8_t)n.wifi, (uint8_t)n.rssi, (uint8_t)n.cloud, (uint8_t)n.apActive, (uint8_t)n.timeSynced,
                    (uint8_t)n.cloudProvisioned, (uint8_t)n.bleAuthenticated,
                    (uint8_t)((s.dhtValid ? 0 : 1) | (s.smokeSuspect ? 2 : 0))};
    if (memcmp(b, lastStatus_, 8) == 0) return;
    memcpy(lastStatus_, b, 8);
    connStatus_->setValue(b, 8);
    if (server_->getConnectedCount()) connStatus_->notify();
  }

  // Sends a framed JSON message to one connection on `chr` (ack or wifi provisioning).
  void sendFramed(NimBLECharacteristic* chr, uint16_t conn, const char* json) {
    if (!ready_ || !chr) return;
    size_t len = strlen(json);
    uint16_t mtu = server_->getPeerMTU(conn);
    int per = (mtu > 23 ? mtu - 3 : 20) - 2;
    if (per > 180) per = 180;
    if (per < 1) per = 18;
    uint8_t buf[182];
    uint8_t id = ++msgId_;
    size_t off = 0; uint8_t idx = 0;
    do {
      size_t n = len - off; if (n > (size_t)per) n = per;
      bool last = off + n >= len;
      buf[0] = id; buf[1] = (idx & 0x7F) | (last ? 0x80 : 0);
      memcpy(buf + 2, json + off, n);
      chr->notify(buf, n + 2, conn);
      off += n; idx++;
      delay(4);  // let the controller drain; messages are small and rare
    } while (off < len && idx < 127);
  }

  void sendAck(uint16_t conn, const char* json) { if (isAuthenticated(conn)) sendFramed(ack_, conn, json); }
  void sendProv(uint16_t conn, const char* json) { if (isAuthenticated(conn)) sendFramed(wifiProv_, conn, json); }

  bool isAuthenticated(uint16_t conn) {
    if (!ready_ || !server_) return false;
    NimBLEConnInfo info = server_->getPeerInfoByHandle(conn);
    return info.isEncrypted() && info.isAuthenticated();
  }

  uint8_t clients() { return ready_ && server_ ? server_->getConnectedCount() : 0; }
  bool anyAuthenticated() {
    if (!ready_ || !server_) return false;
    for (uint16_t h : server_->getPeerDevices()) if (isAuthenticated(h)) return true;
    return false;
  }

  void clearBonds() { if (ready_) NimBLEDevice::deleteAllBonds(); }
  bool ready() const { return ready_; }

  NimBLECharacteristic* ackChr() { return ack_; }

 private:
  bool ready_ = false;
  NimBLEServer* server_ = nullptr;
  NimBLECharacteristic *telemetry_ = nullptr, *command_ = nullptr, *devInfo_ = nullptr, *configRead_ = nullptr,
                       *configWrite_ = nullptr, *ack_ = nullptr, *wifiProv_ = nullptr, *connStatus_ = nullptr;
  uint8_t lastStatus_[8] = {0xFF};
  uint8_t msgId_ = 0;

  struct ServerCb : public NimBLEServerCallbacks {
    void onConnect(NimBLEServer* s, NimBLEConnInfo& info) override {
      LOGF("BLE", "client connected (%u total)", s->getConnectedCount());
    }
    void onDisconnect(NimBLEServer* s, NimBLEConnInfo& info, int reason) override {
      LOGF("BLE", "client disconnected, reason %d", reason);
      g_bleEvents.passkeyDone = true;
    }
    void onMTUChange(uint16_t mtu, NimBLEConnInfo& info) override { LOGF("BLE", "MTU %u", mtu); }
    // Random 6-digit passkey per pairing attempt, shown on the TFT (proof of physical presence).
    uint32_t onPassKeyDisplay() override {
      uint32_t k = 100000 + (esp_random() % 900000);
      g_bleEvents.passkey = k;
      g_bleEvents.passkeyDone = false;
      LOGF("BLE", "pairing requested — passkey shown on display");
      return k;
    }
    void onAuthenticationComplete(NimBLEConnInfo& info) override {
      g_bleEvents.passkeyDone = true;
      if (!info.isEncrypted() || !info.isAuthenticated()) {
        LOGF("BLE", "pairing failed / not authenticated — disconnecting");
        NimBLEDevice::getServer()->disconnect(info.getConnHandle());
        return;
      }
      LOGF("BLE", "pairing complete (bonded=%d)", info.isBonded());
    }
  } serverCb_;

  // Legacy single-byte command: 0x00 unmute, 0x01 request warning-level mute.
  struct CmdCb : public NimBLECharacteristicCallbacks {
    void onWrite(NimBLECharacteristic* c, NimBLEConnInfo& info) override {
      NimBLEAttValue v = c->getValue();
      if (v.length() == 1 && (v.data()[0] == 0x00 || v.data()[0] == 0x01)) g_bleEvents.legacyCmd = v.data()[0];
    }
  } cmdCb_;

  struct DevInfoCb : public NimBLECharacteristicCallbacks {
    void onRead(NimBLECharacteristic* c, NimBLEConnInfo& info) override {
      JsonDocument d;
      d["id"] = g_deviceId; d["fw"] = SG_FW_VERSION; d["proto"] = sg::PROTOCOL_VERSION;
      d["model"] = SG_MODEL; d["hw"] = SG_HW; d["cloudProvisioned"] = g_net.cloudProvisioned;
      char buf[200]; size_t n = serializeJson(d, buf, sizeof buf);
      c->setValue((uint8_t*)buf, n);
    }
  } devInfoCb_;

  struct CfgReadCb : public NimBLECharacteristicCallbacks {
    void onRead(NimBLECharacteristic* c, NimBLEConnInfo& info) override {
      JsonDocument d; sgjson::config(d, configCopy());
      char buf[512]; size_t n = serializeJson(d, buf, sizeof buf);
      c->setValue((uint8_t*)buf, n);  // long read (ATT read blob) handled by the stack
    }
  } cfgReadCb_;

  // Framed JSON command (same schema as cloud commands) from an authenticated link.
  struct CfgWriteCb : public NimBLECharacteristicCallbacks {
    sg::Reassembler r;
    void onWrite(NimBLECharacteristic* c, NimBLEConnInfo& info) override {
      if (!info.isEncrypted() || !info.isAuthenticated()) return;  // stack enforces this too
      NimBLEAttValue v = c->getValue(); bool err;
      if (!r.feed(v.data(), v.length(), err)) { if (err) LOGF("BLE", "config frame error"); return; }
      JsonDocument d;
      if (deserializeJson(d, r.buf, r.len)) { LOGF("BLE", "config JSON invalid"); return; }
      PendingCommand pc; const char* e = nullptr;
      if (!sgjson::parseCommand(d.as<JsonVariantConst>(), pc, e)) {
        char out[120]; snprintf(out, sizeof out, "{\"id\":\"%s\",\"status\":\"rejected\",\"reason\":\"%s\"}", (const char*)(d["id"] | ""), e);
        g_ble.sendAck(info.getConnHandle(), out);
        return;
      }
      pc.source = SRC_BLE; pc.localAuth = true; pc.bleConn = info.getConnHandle();
      if (xQueueSend(g_cmdQueue, &pc, 0) != pdTRUE) LOGF("BLE", "command queue full");
    }
  } cfgWriteCb_;

  // Wi-Fi provisioning: {"op":"scan"} | {"op":"set","ssid":"..","pass":".."} | {"op":"forget"} | {"op":"claim_info"}
  struct ProvCb : public NimBLECharacteristicCallbacks {
    sg::Reassembler r;
    void onWrite(NimBLECharacteristic* c, NimBLEConnInfo& info) override {
      if (!info.isEncrypted() || !info.isAuthenticated()) return;
      NimBLEAttValue v = c->getValue(); bool err;
      if (!r.feed(v.data(), v.length(), err)) return;
      JsonDocument d;
      if (deserializeJson(d, r.buf, r.len)) return;
      const char* op = d["op"] | "";
      uint16_t h = info.getConnHandle();
      if (!strcmp(op, "scan")) { g_bleEvents.wifiScanConn = h; g_bleEvents.wifiScanRequested = true; }
      else if (!strcmp(op, "set")) {
        const char* ssid = d["ssid"] | ""; const char* pass = d["pass"] | "";
        if (!*ssid || strlen(ssid) > 32 || strlen(pass) > 64 || (strlen(pass) > 0 && strlen(pass) < 8)) {
          g_ble.sendProv(h, "{\"op\":\"status\",\"state\":\"invalid\"}");
          return;
        }
        strncpy(g_bleEvents.wifiSsid, ssid, 32); g_bleEvents.wifiSsid[32] = 0;
        strncpy(g_bleEvents.wifiPass, pass, 64); g_bleEvents.wifiPass[64] = 0;
        g_bleEvents.wifiSetConn = h; g_bleEvents.wifiSetRequested = true;
      }
      else if (!strcmp(op, "forget")) g_bleEvents.wifiForgetRequested = true;
      else if (!strcmp(op, "claim_info")) { g_bleEvents.claimInfoConn = h; g_bleEvents.claimInfoRequested = true; }
    }
  } provCb_;

 public:
  NimBLECharacteristic* provChr() { return wifiProv_; }
};
