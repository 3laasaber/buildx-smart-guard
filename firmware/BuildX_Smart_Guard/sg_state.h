// Shared state between the main loop (sensors/alarms/outputs), the NimBLE host task and the cloud task.
#pragma once
#include <Arduino.h>
#include "HWCDC.h"
#include "sg_logic.h"

extern HWCDC USBSerial;  // defined in BuildX_Smart_Guard.ino (the method proven to work on this board)

// Structured diagnostics: "[TAG] message". Never pass credentials to these.
#define LOGF(tag, fmt, ...) USBSerial.printf("[%8lu][" tag "] " fmt "\n", (unsigned long)millis(), ##__VA_ARGS__)

enum CloudState : uint8_t { CLOUD_OFF = 0, CLOUD_NOT_PROVISIONED, CLOUD_NO_CA, CLOUD_WAIT_WIFI, CLOUD_WAIT_TIME,
                            CLOUD_AUTHENTICATING, CLOUD_ONLINE, CLOUD_ERROR };
enum WifiState : uint8_t { WIFI_NOT_CONFIGURED = 0, WIFI_CONNECTING, WIFI_CONNECTED, WIFI_DISCONNECTED };

// Latest measurements and alarm state — written by the main loop, read by others under `stateMux`.
struct Snapshot {
  uint32_t seq;
  uint32_t uptimeS;
  uint64_t epochMs;            // 0 if clock not synced
  sg::AlarmOutput alarm;
  uint16_t smokeRaw, smokeFiltered, waterRaw;
  uint8_t waterPct;
  bool dhtValid; float temperatureC, humidityPct;
  bool smokeSuspect;
  bool sensorError;            // DHT invalid or smoke suspect
  uint8_t packet[20];
};

struct NetStatus {
  WifiState wifi;
  int8_t rssi;
  bool apActive;
  char ip[16];
  CloudState cloud;
  uint8_t bleClients;
  bool bleAuthenticated;
  bool timeSynced;
  bool cloudProvisioned;
  uint32_t cloudLastOkMs;
  char cloudError[48];
};

extern portMUX_TYPE stateMux;
extern Snapshot g_snap;
extern NetStatus g_net;
extern sg::Config g_cfg;
extern char g_deviceId[20];

inline Snapshot snapshotCopy() { Snapshot s; portENTER_CRITICAL(&stateMux); s = g_snap; portEXIT_CRITICAL(&stateMux); return s; }
inline sg::Config configCopy() { sg::Config c; portENTER_CRITICAL(&stateMux); c = g_cfg; portEXIT_CRITICAL(&stateMux); return c; }

inline const char* stateName(const Snapshot& s) {
  switch (s.alarm.overall) {
    case sg::CRITICAL: return "CRITICAL";
    case sg::DANGER: return "DANGER";
    case sg::WARNING: return "WARNING";
    default: break;
  }
  if (s.alarm.warmup) return "WARMUP";
  if (s.sensorError) return "SENSOR_ERROR";
  return "NORMAL";
}

inline uint64_t epochMsNow() {
  struct timeval tv; gettimeofday(&tv, nullptr);
  if (tv.tv_sec < 1700000000) return 0;  // not synced
  return (uint64_t)tv.tv_sec * 1000ULL + tv.tv_usec / 1000;
}

// ---- command plumbing (BLE/cloud/local -> main loop -> ack) ----
enum CmdSource : uint8_t { SRC_CLOUD = 0, SRC_BLE = 1, SRC_LOCAL_HTTP = 2 };

struct PendingCommand {
  char id[24];
  char type[20];
  char deviceId[20];
  uint64_t createdAt, expiresAt;
  bool hasBaseRevision; uint32_t baseRevision;
  CmdSource source; bool localAuth; uint16_t bleConn;
  uint8_t nFields; char fieldName[16][20]; int32_t fieldVal[16];
  char step[16]; bool confirm;
};

struct CommandAck {
  char id[24];
  char type[20];
  char status[10];   // applied | rejected | pending
  char reason[48];
  uint32_t revision;
  CmdSource source; uint16_t bleConn;
  uint64_t atMs;
};

struct AlertMsg { sg::EventType type; sg::Severity severity; uint16_t smokeRaw; uint8_t waterPct; float t, h; bool dhtValid; };

extern QueueHandle_t g_cmdQueue;     // PendingCommand
extern QueueHandle_t g_cloudAckQueue;  // CommandAck
extern QueueHandle_t g_alertQueue;   // AlertMsg
extern volatile bool g_publishNow;   // alarm transition -> publish immediately
extern volatile bool g_configChanged;  // -> report config/actual
