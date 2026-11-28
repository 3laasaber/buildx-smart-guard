// JSON encoding/decoding shared by the local web API, BLE and the cloud (ArduinoJson 7).
#pragma once
#include <ArduinoJson.h>
#include "sg_config.h"
#include "sg_state.h"

namespace sgjson {

// Telemetry document — the same schema is served at GET /api and written to the cloud
// (see docs/CLOUD_PROTOCOL.md).
inline void telemetry(JsonDocument& d, const Snapshot& s, const NetStatus& n) {
  d["v"] = sg::PROTOCOL_VERSION;
  d["deviceId"] = g_deviceId;
  d["fw"] = SG_FW_VERSION;
  d["seq"] = s.seq;
  d["uptime"] = s.uptimeS;
  d["ts"] = s.epochMs;  // device clock (0 = not synced); the cloud adds a server timestamp
  d["severity"] = (int)s.alarm.overall;
  d["state"] = stateName(s);
  d["flags"] = s.alarm.flags;
  d["warmupRemaining"] = s.alarm.warmupRemainingS;
  d["muted"] = s.alarm.muted;
  JsonObject sm = d["smoke"].to<JsonObject>();
  sm["raw"] = s.smokeFiltered; sm["instant"] = s.smokeRaw; sm["level"] = (int)s.alarm.smoke; sm["suspect"] = s.smokeSuspect;
  JsonObject w = d["water"].to<JsonObject>();
  w["pct"] = s.waterPct; w["raw"] = s.waterRaw; w["level"] = (int)s.alarm.water;
  JsonObject c = d["climate"].to<JsonObject>();
  c["valid"] = s.dhtValid;
  if (s.dhtValid) { c["temperature"] = roundf(s.temperatureC * 10) / 10; c["humidity"] = roundf(s.humidityPct * 10) / 10; }
  else { c["temperature"] = nullptr; c["humidity"] = nullptr; }
  c["tempLevel"] = (int)s.alarm.temperature; c["humLevel"] = (int)s.alarm.humidity;
  JsonObject net = d["net"].to<JsonObject>();
  net["wifi"] = n.wifi == WIFI_CONNECTED; net["rssi"] = n.rssi; net["ap"] = n.apActive;
  net["cloud"] = n.cloud == CLOUD_ONLINE; net["ble"] = n.bleClients;
}

inline void config(JsonDocument& d, const sg::Config& c) {
  d["revision"] = c.revision;
  for (int i = 0; i < sg::FIELD_COUNT; i++) d[sg::FIELDS[i].name] = sg::getField(c, i);
}

// Limits so clients can build validated forms from the device itself.
inline void configLimits(JsonDocument& d) {
  for (int i = 0; i < sg::FIELD_COUNT; i++) {
    JsonArray a = d[sg::FIELDS[i].name].to<JsonArray>();
    a.add(sg::FIELDS[i].minV); a.add(sg::FIELDS[i].maxV); a.add(sg::fieldRequiresLocal(sg::FIELDS[i].name) ? 1 : 0);
  }
}

// Parses a command object:
// {"id":"..","deviceId":"..","type":"config_set","createdAt":ms,"expiresAt":ms,"baseRevision":n,
//  "payload":{"smokeWarn":900,...} | {"step":"water_dry","confirm":true}}
inline bool parseCommand(JsonVariantConst o, PendingCommand& out, const char*& err) {
  memset(&out, 0, sizeof(out));
  const char* id = o["id"] | "";
  const char* type = o["type"] | "";
  if (!*id || strlen(id) >= sizeof(out.id)) { err = "bad_id"; return false; }
  if (!*type || strlen(type) >= sizeof(out.type)) { err = "bad_type"; return false; }
  strncpy(out.id, id, sizeof(out.id) - 1);
  strncpy(out.type, type, sizeof(out.type) - 1);
  strncpy(out.deviceId, o["deviceId"] | "", sizeof(out.deviceId) - 1);
  out.createdAt = o["createdAt"] | (uint64_t)0;
  out.expiresAt = o["expiresAt"] | (uint64_t)0;
  if (!o["baseRevision"].isNull()) { out.hasBaseRevision = true; out.baseRevision = o["baseRevision"] | 0u; }
  JsonObjectConst p = o["payload"];
  if (strcmp(type, "config_set") == 0) {
    if (p.isNull()) { err = "missing_payload"; return false; }
    for (JsonPairConst kv : p) {
      if (out.nFields >= 16) { err = "too_many_fields"; return false; }
      if (!kv.value().is<long>()) { err = "field_not_integer"; return false; }
      if (strlen(kv.key().c_str()) >= 20) { err = "unknown_field"; return false; }
      strncpy(out.fieldName[out.nFields], kv.key().c_str(), 19);
      out.fieldVal[out.nFields] = kv.value().as<long>();
      out.nFields++;
    }
    if (out.nFields == 0) { err = "empty_payload"; return false; }
  } else if (strcmp(type, "calibrate") == 0) {
    strncpy(out.step, p["step"] | "", sizeof(out.step) - 1);
    out.confirm = p["confirm"] | false;
  }
  return true;
}

}  // namespace sgjson
