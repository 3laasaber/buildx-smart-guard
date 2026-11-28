// NVS persistence (Preferences). Each blob is written as a single NVS entry (atomic replace) with a CRC.
// NOTE: NVS is not encrypted unless flash encryption + NVS encryption are enabled (see SECURITY_REPORT.md).
#pragma once
#include <Preferences.h>
#if __has_include(<esp_random.h>)
#include <esp_random.h>
#else
#include <esp_system.h>
#endif
#include "sg_state.h"

struct Identity {
  uint32_t magic;
  char apiKey[64];
  char dbUrl[128];
  char email[96];
  char password[72];
  char claimCode[24];
  char apPass[16];
  uint8_t cloudProvisioned;
  uint8_t claimPushed;     // current claim code uploaded to /claims
  uint8_t wasClaimed;      // seen an owner before (to rotate the claim code after removal)
};

struct WifiCreds { uint32_t magic; char ssid[33]; char pass[65]; };

namespace store {

static const uint32_t MAGIC_CFG = 0x53474346;  // "SGCF"
static const uint32_t MAGIC_ID = 0x53474944;
static const uint32_t MAGIC_WIFI = 0x53475746;

inline uint32_t crc32(const uint8_t* d, size_t n) {
  uint32_t c = 0xFFFFFFFF;
  for (size_t i = 0; i < n; i++) { c ^= d[i]; for (int k = 0; k < 8; k++) c = (c >> 1) ^ (0xEDB88320 & (-(int32_t)(c & 1))); }
  return ~c;
}

template <typename T>
bool loadBlob(const char* ns, const char* key, T& out) {
  Preferences p;
  if (!p.begin(ns, true)) return false;
  uint8_t buf[sizeof(T) + 4];
  size_t n = p.getBytes(key, buf, sizeof(buf));
  p.end();
  if (n != sizeof(buf)) return false;
  uint32_t crc; memcpy(&crc, buf + sizeof(T), 4);
  if (crc != crc32(buf, sizeof(T))) return false;
  memcpy(&out, buf, sizeof(T));
  return true;
}

template <typename T>
bool saveBlob(const char* ns, const char* key, const T& v) {
  Preferences p;
  if (!p.begin(ns, false)) return false;
  uint8_t buf[sizeof(T) + 4];
  memcpy(buf, &v, sizeof(T));
  uint32_t crc = crc32(buf, sizeof(T)); memcpy(buf + sizeof(T), &crc, 4);
  size_t n = p.putBytes(key, buf, sizeof(buf));
  p.end();
  return n == sizeof(buf);
}

struct StoredConfig { uint32_t magic; sg::Config cfg; };

// Loads the saved configuration; falls back to defaults if missing, corrupt or invalid.
inline sg::Config loadConfig() {
  StoredConfig s;
  if (loadBlob("sgcfg", "cfg", s) && s.magic == MAGIC_CFG && sg::validateConfig(s.cfg) == sg::CFG_OK) return s.cfg;
  LOGF("CFG", "no valid saved configuration, using defaults");
  return sg::defaultConfig();
}

// Only called after a successful validated change (avoids excessive flash writes).
inline bool saveConfig(const sg::Config& c) {
  StoredConfig s; s.magic = MAGIC_CFG; s.cfg = c;
  bool ok = saveBlob("sgcfg", "cfg", s);
  LOGF("CFG", "saved configuration rev %lu: %s", (unsigned long)c.revision, ok ? "ok" : "FAILED (previous config kept)");
  return ok;
}

inline void randomString(char* out, size_t len, const char* charset) {
  size_t cs = strlen(charset);
  for (size_t i = 0; i < len; i++) out[i] = charset[esp_random() % cs];
  out[len] = 0;
}
static const char* SAFE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";  // no 0/O/1/I

inline Identity loadIdentity() {
  Identity id;
  if (loadBlob("sgid", "id", id) && id.magic == MAGIC_ID) return id;
  memset(&id, 0, sizeof(id));
  id.magic = MAGIC_ID;
  randomString(id.claimCode, 20, SAFE_CHARS);   // ~100 bits, one-time claim code
  randomString(id.apPass, 12, SAFE_CHARS);      // unique per device, shown on the TFT setup screen
  saveBlob("sgid", "id", id);
  LOGF("ID", "generated new per-device setup credentials");
  return id;
}
inline bool saveIdentity(const Identity& id) { return saveBlob("sgid", "id", id); }

inline void rotateClaimCode(Identity& id) {
  randomString(id.claimCode, 20, SAFE_CHARS);
  id.claimPushed = 0;
  saveIdentity(id);
  LOGF("ID", "claim code rotated");
}

inline bool loadWifi(WifiCreds& w) { return loadBlob("sgwifi", "w", w) && w.magic == MAGIC_WIFI && w.ssid[0]; }
inline bool saveWifi(const char* ssid, const char* pass) {
  WifiCreds w; memset(&w, 0, sizeof(w)); w.magic = MAGIC_WIFI;
  strncpy(w.ssid, ssid, 32); strncpy(w.pass, pass, 64);
  return saveBlob("sgwifi", "w", w);
}
inline void clearWifi() { Preferences p; p.begin("sgwifi", false); p.clear(); p.end(); }

struct StoredGuard { char ids[sg::CommandGuard::RING][24]; uint64_t highWater; int next; };
inline void loadGuard(sg::CommandGuard& g) {
  StoredGuard s;
  if (!loadBlob("sgcmd", "g", s)) return;
  memcpy(g.ids, s.ids, sizeof(s.ids)); g.highWater = s.highWater; g.next = s.next % sg::CommandGuard::RING;
}
inline void saveGuard(const sg::CommandGuard& g) {
  StoredGuard s; memcpy(s.ids, g.ids, sizeof(s.ids)); s.highWater = g.highWater; s.next = g.next;
  saveBlob("sgcmd", "g", s);
}

// Factory wipe: configuration, Wi-Fi, cloud credentials, command history. BLE bonds are cleared by the caller.
inline void wipeAll() {
  const char* spaces[] = {"sgcfg", "sgid", "sgwifi", "sgcmd"};
  for (auto ns : spaces) { Preferences p; p.begin(ns, false); p.clear(); p.end(); }
  LOGF("CFG", "factory wipe complete");
}

}  // namespace store
