// BuildX Smart Guard — portable core logic (no Arduino dependencies).
//
// Everything in this header is pure C++ so it can be compiled and unit tested on a PC
// (see firmware/tests). The Arduino sketch feeds it sensor samples and the millisecond clock.
//
// EDUCATIONAL PROTOTYPE — thresholds are experimental raw-ADC values, not certified gas
// concentrations or fire-safety limits.
#pragma once

#include <stdint.h>
#include <string.h>

namespace sg {

// ------------------------------------------------------------------ constants
static const uint8_t PROTOCOL_VERSION = 2;
static const int16_t TEMP_INVALID = (int16_t)0x8000;
static const uint16_t HUM_INVALID = 0xFFFF;
static const uint32_t WARMUP_MS = 120000UL;  // 120 s startup stabilisation (NOT the MQ-2 24-48 h burn-in)
static const uint16_t ADC_MAX = 4095;

enum Severity : uint8_t { NORMAL = 0, WARNING = 1, DANGER = 2, CRITICAL = 3 };

inline Severity maxSev(Severity a, Severity b) { return a > b ? a : b; }

// Telemetry status flag bits (protocol v2). v1 used bit 7 for "Wi-Fi AP ready".
enum FlagBits : uint8_t {
  F_WARMUP = 1 << 0,
  F_DHT_VALID = 1 << 1,
  F_SMOKE_WARNING = 1 << 2,
  F_SMOKE_ALARM = 1 << 3,
  F_WATER_ALARM = 1 << 4,
  F_HUMIDITY_ALARM = 1 << 5,
  F_MUTED = 1 << 6,
  F_TEMP_ALARM = 1 << 7,
};

// ------------------------------------------------------------------ configuration
struct Config {
  uint32_t revision;
  uint16_t smokeWarn, smokeDanger, smokeCritical;  // RAW ADC
  uint16_t smokeRecover;                           // must drop below this to clear smoke alarm
  uint16_t recoveryMs;                             // ...for this long
  uint8_t waterWarn, waterDanger, waterCritical;   // %
  uint8_t waterHyst;                               // % below threshold to step down
  uint8_t humidityAlarm, humidityHyst;             // %RH
  uint8_t tempWarn, tempHyst;                      // °C
  uint16_t warnBeepPeriodMs;                       // WARNING cadence: 150 ms beep every N ms
  uint16_t muteSeconds;                            // warning mute duration
  uint16_t smokeSampleMs, waterSampleMs, dhtSampleMs;
  uint16_t cloudIntervalS;                         // routine telemetry publish
  uint16_t historyIntervalS;                       // historical sample stored in cloud
  uint16_t commandPollS;                           // cloud command polling
  uint16_t waterDryRaw, waterWetRaw;               // calibration
  uint16_t smokeBaselineRaw;                       // informational clean-air baseline (never shifts thresholds)
  uint8_t apAlwaysOn;                              // 0 = AP only as fallback, 1 = always
};

inline Config defaultConfig() {
  Config c;
  c.revision = 1;
  c.smokeWarn = 850; c.smokeDanger = 1100; c.smokeCritical = 2000;
  c.smokeRecover = 800; c.recoveryMs = 5000;
  c.waterWarn = 30; c.waterDanger = 70; c.waterCritical = 90; c.waterHyst = 5;
  c.humidityAlarm = 75; c.humidityHyst = 5;
  c.tempWarn = 40; c.tempHyst = 2;
  c.warnBeepPeriodMs = 3000; c.muteSeconds = 30;
  c.smokeSampleMs = 200; c.waterSampleMs = 250; c.dhtSampleMs = 2000;
  c.cloudIntervalS = 10; c.historyIntervalS = 60; c.commandPollS = 5;
  c.waterDryRaw = 150; c.waterWetRaw = 2600;
  c.smokeBaselineRaw = 665;
  c.apAlwaysOn = 0;
  return c;
}

// Field table: name, conservative device-enforced range, accessor.
struct FieldDef { const char* name; int32_t minV; int32_t maxV; };

static const FieldDef FIELDS[] = {
  {"smokeWarn", 400, 1500},     {"smokeDanger", 500, 2500},   {"smokeCritical", 600, 3200},
  {"smokeRecover", 300, 1450},  {"recoveryMs", 2000, 30000},
  {"waterWarn", 10, 60},        {"waterDanger", 30, 85},      {"waterCritical", 50, 98},
  {"waterHyst", 2, 15},         {"humidityAlarm", 50, 90},    {"humidityHyst", 2, 10},
  {"tempWarn", 25, 50},         {"tempHyst", 1, 5},           // DHT11 range is 0..50 °C
  {"warnBeepPeriodMs", 1000, 10000}, {"muteSeconds", 10, 300},
  {"smokeSampleMs", 100, 1000}, {"waterSampleMs", 100, 1000}, {"dhtSampleMs", 1000, 10000},
  {"cloudIntervalS", 5, 60},    {"historyIntervalS", 30, 3600}, {"commandPollS", 3, 30},
  {"waterDryRaw", 0, 3500},     {"waterWetRaw", 300, 4095},   {"smokeBaselineRaw", 0, 1500},
  {"apAlwaysOn", 0, 1},
};
static const int FIELD_COUNT = sizeof(FIELDS) / sizeof(FIELDS[0]);

inline int fieldIndex(const char* name) {
  for (int i = 0; i < FIELD_COUNT; i++) if (strcmp(FIELDS[i].name, name) == 0) return i;
  return -1;
}

// Fields that may only be changed over an authenticated nearby (BLE) link.
inline bool fieldRequiresLocal(const char* name) {
  return strcmp(name, "waterDryRaw") == 0 || strcmp(name, "waterWetRaw") == 0 ||
         strcmp(name, "smokeBaselineRaw") == 0 || strcmp(name, "apAlwaysOn") == 0;
}

inline int32_t getField(const Config& c, int i) {
  switch (i) {
    case 0: return c.smokeWarn; case 1: return c.smokeDanger; case 2: return c.smokeCritical;
    case 3: return c.smokeRecover; case 4: return c.recoveryMs;
    case 5: return c.waterWarn; case 6: return c.waterDanger; case 7: return c.waterCritical;
    case 8: return c.waterHyst; case 9: return c.humidityAlarm; case 10: return c.humidityHyst;
    case 11: return c.tempWarn; case 12: return c.tempHyst;
    case 13: return c.warnBeepPeriodMs; case 14: return c.muteSeconds;
    case 15: return c.smokeSampleMs; case 16: return c.waterSampleMs; case 17: return c.dhtSampleMs;
    case 18: return c.cloudIntervalS; case 19: return c.historyIntervalS; case 20: return c.commandPollS;
    case 21: return c.waterDryRaw; case 22: return c.waterWetRaw; case 23: return c.smokeBaselineRaw;
    case 24: return c.apAlwaysOn;
  }
  return 0;
}

inline void setFieldRaw(Config& c, int i, int32_t v) {
  switch (i) {
    case 0: c.smokeWarn = v; break; case 1: c.smokeDanger = v; break; case 2: c.smokeCritical = v; break;
    case 3: c.smokeRecover = v; break; case 4: c.recoveryMs = v; break;
    case 5: c.waterWarn = v; break; case 6: c.waterDanger = v; break; case 7: c.waterCritical = v; break;
    case 8: c.waterHyst = v; break; case 9: c.humidityAlarm = v; break; case 10: c.humidityHyst = v; break;
    case 11: c.tempWarn = v; break; case 12: c.tempHyst = v; break;
    case 13: c.warnBeepPeriodMs = v; break; case 14: c.muteSeconds = v; break;
    case 15: c.smokeSampleMs = v; break; case 16: c.waterSampleMs = v; break; case 17: c.dhtSampleMs = v; break;
    case 18: c.cloudIntervalS = v; break; case 19: c.historyIntervalS = v; break; case 20: c.commandPollS = v; break;
    case 21: c.waterDryRaw = v; break; case 22: c.waterWetRaw = v; break; case 23: c.smokeBaselineRaw = v; break;
    case 24: c.apAlwaysOn = v; break;
  }
}

enum ConfigError : uint8_t {
  CFG_OK = 0, CFG_UNKNOWN_FIELD, CFG_OUT_OF_RANGE, CFG_ORDER_SMOKE, CFG_ORDER_WATER,
  CFG_RECOVER_NOT_BELOW_WARN, CFG_CALIBRATION_SPAN, CFG_LOCAL_ONLY,
};

inline const char* configErrorName(ConfigError e) {
  switch (e) {
    case CFG_OK: return "ok";
    case CFG_UNKNOWN_FIELD: return "unknown_field";
    case CFG_OUT_OF_RANGE: return "out_of_range";
    case CFG_ORDER_SMOKE: return "smoke_thresholds_must_increase";
    case CFG_ORDER_WATER: return "water_thresholds_must_increase";
    case CFG_RECOVER_NOT_BELOW_WARN: return "smoke_recover_must_be_below_warning";
    case CFG_CALIBRATION_SPAN: return "water_calibration_span_too_small";
    case CFG_LOCAL_ONLY: return "requires_authenticated_nearby_access";
  }
  return "error";
}

// Whole-config consistency check. Returns the first problem found.
inline ConfigError validateConfig(const Config& c, const char** badField = nullptr) {
  for (int i = 0; i < FIELD_COUNT; i++) {
    int32_t v = getField(c, i);
    if (v < FIELDS[i].minV || v > FIELDS[i].maxV) { if (badField) *badField = FIELDS[i].name; return CFG_OUT_OF_RANGE; }
  }
  if (!(c.smokeWarn + 50 <= c.smokeDanger && c.smokeDanger + 50 <= c.smokeCritical)) return CFG_ORDER_SMOKE;
  if (!(c.waterWarn + 5 <= c.waterDanger && c.waterDanger + 5 <= c.waterCritical)) return CFG_ORDER_WATER;
  if (!(c.smokeRecover < c.smokeWarn && c.smokeRecover + 400 >= c.smokeWarn)) return CFG_RECOVER_NOT_BELOW_WARN;
  if (c.waterWetRaw < c.waterDryRaw + 300) return CFG_CALIBRATION_SPAN;
  return CFG_OK;
}

// Applies a batch of field updates atomically: either all apply (and revision increments) or none.
struct FieldUpdate { const char* name; int32_t value; };

inline ConfigError applyUpdates(Config& live, const FieldUpdate* ups, int n, bool localAuthenticated,
                                const char** badField = nullptr) {
  Config next = live;
  for (int k = 0; k < n; k++) {
    int i = fieldIndex(ups[k].name);
    if (i < 0) { if (badField) *badField = ups[k].name; return CFG_UNKNOWN_FIELD; }
    if (fieldRequiresLocal(ups[k].name) && !localAuthenticated) { if (badField) *badField = ups[k].name; return CFG_LOCAL_ONLY; }
    if (ups[k].value < FIELDS[i].minV || ups[k].value > FIELDS[i].maxV) { if (badField) *badField = ups[k].name; return CFG_OUT_OF_RANGE; }
    setFieldRaw(next, i, ups[k].value);
  }
  ConfigError e = validateConfig(next, badField);
  if (e != CFG_OK) return e;
  next.revision = live.revision + 1;
  live = next;
  return CFG_OK;
}

// ------------------------------------------------------------------ filters
// Moving average over the last N samples (smoke). Small N keeps alarm latency low.
template <int N>
struct MovingAverage {
  uint16_t buf[N];
  int count = 0, idx = 0;
  uint32_t sum = 0;
  void reset() { count = 0; idx = 0; sum = 0; }
  uint16_t add(uint16_t v) {
    if (count < N) { buf[idx] = v; sum += v; count++; }
    else { sum -= buf[idx]; buf[idx] = v; sum += v; }
    idx = (idx + 1) % N;
    return value();
  }
  uint16_t value() const { return count ? (uint16_t)((sum + count / 2) / count) : 0; }
  bool full() const { return count == N; }
};

// Median-of-3 spike rejection followed by exponential smoothing (water).
struct SpikeFilter {
  uint16_t a = 0, b = 0; int n = 0; float ema = 0; bool init = false;
  float alpha = 0.3f;
  uint16_t add(uint16_t v) {
    uint16_t med = v;
    if (n >= 2) {
      uint16_t x = a, y = b, z = v;
      med = (x > y) ? ((y > z) ? y : (x > z ? z : x)) : ((x > z) ? x : (y > z ? z : y));
    }
    a = b; b = v; if (n < 2) n++;
    if (!init) { ema = med; init = true; } else ema += alpha * ((float)med - ema);
    return (uint16_t)(ema + 0.5f);
  }
};

inline uint8_t waterPercent(uint16_t raw, uint16_t dry, uint16_t wet) {
  if (wet <= dry) return 0;
  if (raw <= dry) return 0;
  if (raw >= wet) return 100;
  return (uint8_t)(((uint32_t)(raw - dry) * 100 + (wet - dry) / 2) / (wet - dry));
}

// ------------------------------------------------------------------ alarm channels
// A threshold channel with immediate escalation and delayed, hysteretic recovery.
struct Channel {
  Severity level = NORMAL;
  bool recovering = false;
  uint32_t belowSince = 0;

  // upTarget: severity of the value with no hysteresis (used to escalate immediately).
  // downTarget: lowest level the value permits once every hysteresis band is respected.
  // A step down only happens after the value has permitted it continuously for holdMs.
  void update(Severity upTarget, Severity downTarget, uint32_t nowMs, uint32_t holdMs) {
    if (upTarget > level) { level = upTarget; recovering = false; return; }
    if (downTarget >= level) { recovering = false; return; }
    if (!recovering) { recovering = true; belowSince = nowMs; return; }
    if (nowMs - belowSince >= holdMs) { level = downTarget; recovering = false; }
  }
  void reset() { level = NORMAL; recovering = false; belowSince = 0; }
};

inline Severity smokeLevelFor(uint16_t v, const Config& c) {
  if (v >= c.smokeCritical) return CRITICAL;
  if (v >= c.smokeDanger) return DANGER;
  if (v >= c.smokeWarn) return WARNING;
  return NORMAL;
}
// Value must be below this to step down from `lvl`.
inline uint16_t smokeDownThreshold(Severity lvl, const Config& c) {
  uint16_t band = c.smokeWarn - c.smokeRecover;  // e.g. 850 - 800 = 50
  switch (lvl) {
    case CRITICAL: return c.smokeCritical - band;
    case DANGER: return c.smokeDanger - band;
    case WARNING: return c.smokeRecover;
    default: return 0xFFFF;
  }
}
inline Severity waterLevelFor(uint8_t p, const Config& c) {
  if (p >= c.waterCritical) return CRITICAL;
  if (p >= c.waterDanger) return DANGER;
  if (p >= c.waterWarn) return WARNING;
  return NORMAL;
}
inline uint8_t waterDownThreshold(Severity lvl, const Config& c) {
  switch (lvl) {
    case CRITICAL: return c.waterCritical - c.waterHyst;
    case DANGER: return c.waterDanger - c.waterHyst;
    case WARNING: return c.waterWarn > c.waterHyst ? c.waterWarn - c.waterHyst : 0;
    default: return 255;
  }
}

// Walk down from `cur` while the value is below each level's recovery threshold.
inline Severity smokeDownTarget(Severity cur, uint16_t v, const Config& c) {
  Severity l = cur;
  while (l > NORMAL && v < smokeDownThreshold(l, c)) l = (Severity)(l - 1);
  return l;
}
inline Severity waterDownTarget(Severity cur, uint8_t p, const Config& c) {
  Severity l = cur;
  while (l > NORMAL && p < waterDownThreshold(l, c)) l = (Severity)(l - 1);
  return l;
}

// Inputs for one evaluation step.
struct Inputs {
  uint32_t nowMs;
  bool smokeValid; uint16_t smokeFiltered;
  bool waterValid; uint8_t waterPct;
  bool dhtValid; float temperatureC; float humidityPct;
};

struct AlarmOutput {
  Severity overall, smoke, water, humidity, temperature;
  bool warmup;
  uint32_t warmupRemainingS;
  bool muted;
  uint8_t flags;
};

// The alarm engine. Firmware-side source of truth for severity.
class AlarmEngine {
 public:
  explicit AlarmEngine(uint32_t bootMs = 0) : bootMs_(bootMs) {}

  void restartWarmup(uint32_t nowMs) { bootMs_ = nowMs; smoke_.reset(); }

  AlarmOutput evaluate(const Inputs& in, const Config& c) {
    AlarmOutput o;
    uint32_t sinceBoot = in.nowMs - bootMs_;
    o.warmup = sinceBoot < WARMUP_MS;
    o.warmupRemainingS = o.warmup ? (WARMUP_MS - sinceBoot + 999) / 1000 : 0;

    // Smoke: silent during warmup; other sensors stay fully operational.
    if (o.warmup || !in.smokeValid) {
      smoke_.reset();
    } else {
      smoke_.update(smokeLevelFor(in.smokeFiltered, c), smokeDownTarget(smoke_.level, in.smokeFiltered, c),
                    in.nowMs, c.recoveryMs);
    }
    if (in.waterValid) {
      water_.update(waterLevelFor(in.waterPct, c), waterDownTarget(water_.level, in.waterPct, c), in.nowMs, 3000);
    }
    // Humidity / temperature: WARNING level, hysteresis; disabled while the DHT reading is invalid.
    if (in.dhtValid) {
      Severity h = in.humidityPct >= c.humidityAlarm ? WARNING : NORMAL;
      humidity_.update(h, in.humidityPct < (float)(c.humidityAlarm - c.humidityHyst) ? NORMAL : humidity_.level, in.nowMs, 5000);
      Severity t = in.temperatureC >= c.tempWarn ? WARNING : NORMAL;
      temperature_.update(t, in.temperatureC < (float)(c.tempWarn - c.tempHyst) ? NORMAL : temperature_.level, in.nowMs, 5000);
    } else {
      humidity_.reset();
      temperature_.reset();
    }

    o.smoke = smoke_.level; o.water = water_.level;
    o.humidity = humidity_.level; o.temperature = temperature_.level;
    o.overall = maxSev(maxSev(o.smoke, o.water), maxSev(o.humidity, o.temperature));

    // Mute: warning level only; cancelled immediately on escalation or recovery.
    if (mutedUntil_ != 0) {
      if (o.overall != WARNING || (int32_t)(in.nowMs - mutedUntil_) >= 0) mutedUntil_ = 0;
    }
    o.muted = mutedUntil_ != 0;
    lastOverall_ = o.overall;

    uint8_t f = 0;
    if (o.warmup) f |= F_WARMUP;
    if (in.dhtValid) f |= F_DHT_VALID;
    if (o.smoke == WARNING) f |= F_SMOKE_WARNING;
    if (o.smoke >= DANGER) f |= F_SMOKE_ALARM;
    if (o.water >= WARNING) f |= F_WATER_ALARM;
    if (o.humidity >= WARNING) f |= F_HUMIDITY_ALARM;
    if (o.muted) f |= F_MUTED;
    if (o.temperature >= WARNING) f |= F_TEMP_ALARM;
    o.flags = f;
    return o;
  }

  // Returns true if the mute was accepted (current overall severity is WARNING).
  bool requestMute(uint32_t nowMs, const Config& c) {
    if (lastOverall_ != WARNING) return false;
    mutedUntil_ = nowMs + (uint32_t)c.muteSeconds * 1000UL;
    if (mutedUntil_ == 0) mutedUntil_ = 1;
    return true;
  }
  void unmute() { mutedUntil_ = 0; }
  bool muted() const { return mutedUntil_ != 0; }
  Severity lastOverall() const { return lastOverall_; }

 private:
  uint32_t bootMs_;
  Channel smoke_, water_, humidity_, temperature_;
  uint32_t mutedUntil_ = 0;
  Severity lastOverall_ = NORMAL;
};

// ------------------------------------------------------------------ buzzer and LEDs
// Active buzzer: ON/OFF patterns only (no frequency/volume control).
inline bool buzzerOn(Severity s, bool muted, uint32_t msInPattern, const Config& c) {
  switch (s) {
    case WARNING: return !muted && (msInPattern % c.warnBeepPeriodMs) < 150;
    case DANGER: return (msInPattern % 500) < 250;
    case CRITICAL: return (msInPattern % 1000) < 900;
    default: return false;
  }
}

struct Leds { bool green, yellow, red; };

inline Leds ledsFor(Severity s, bool warmup, bool sensorError, uint32_t nowMs) {
  Leds l = {false, false, false};
  switch (s) {
    case CRITICAL: l.red = (nowMs % 400) < 200; break;   // flashing red
    case DANGER: l.red = true; break;
    case WARNING: l.yellow = true; break;
    default:
      if (warmup) l.yellow = true;
      else if (sensorError) l.yellow = (nowMs % 2000) < 1000;  // slow yellow blink
      else l.green = true;
  }
  return l;
}

// Tracks when the active pattern started so a new severity starts its pattern from the beginning.
struct PatternClock {
  Severity last = NORMAL; uint32_t start = 0;
  uint32_t msIn(Severity s, uint32_t nowMs) {
    if (s != last) { last = s; start = nowMs; }
    return nowMs - start;
  }
};

// ------------------------------------------------------------------ DHT plausibility
struct DhtTracker {
  uint8_t failures = 0;
  uint32_t lastGoodMs = 0;
  bool everGood = false;
  float t = 0, h = 0;
  // DHT11 operating range: 0..50 °C, 20..90 %RH (accept 5..95 for margin).
  void onRead(bool ok, float temp, float hum, uint32_t nowMs) {
    bool plausible = ok && temp == temp && hum == hum && temp >= 0.0f && temp <= 50.0f && hum >= 5.0f && hum <= 95.0f;
    if (plausible) { failures = 0; lastGoodMs = nowMs; everGood = true; t = temp; h = hum; }
    else if (failures < 255) failures++;
  }
  // Valid while the last good read is recent and no more than 2 consecutive failures.
  bool valid(uint32_t nowMs, uint32_t sampleMs) const {
    return everGood && failures <= 2 && (nowMs - lastGoodMs) <= sampleMs * 4;
  }
};

// Smoke plausibility: with the 10k/10k divider a disconnected MQ-2 reads near 0.
// Clean air measured ~665 RAW, so a sustained reading < 50 after warmup is flagged as suspect.
struct SmokeHealth {
  uint32_t lowSince = 0; bool low = false;
  bool suspect(uint16_t filtered, bool warmup, uint32_t nowMs) {
    if (warmup || filtered >= 50) { low = false; return false; }
    if (!low) { low = true; lowSince = nowMs; }
    return nowMs - lowSince > 10000;
  }
};

// ------------------------------------------------------------------ telemetry packet (20 bytes, LE)
struct PacketFields {
  uint8_t flags; Severity severity; uint8_t waterPct;
  uint16_t smokeRaw, waterRaw; int16_t temp100; uint16_t hum100;
  uint32_t uptimeS; uint16_t seq; uint16_t warmupS;
};

inline void encodePacket(const PacketFields& p, uint8_t out[20]) {
  out[0] = PROTOCOL_VERSION; out[1] = p.flags; out[2] = (uint8_t)p.severity; out[3] = p.waterPct;
  out[4] = p.smokeRaw & 0xFF; out[5] = p.smokeRaw >> 8;
  out[6] = p.waterRaw & 0xFF; out[7] = p.waterRaw >> 8;
  uint16_t t = (uint16_t)p.temp100; out[8] = t & 0xFF; out[9] = t >> 8;
  out[10] = p.hum100 & 0xFF; out[11] = p.hum100 >> 8;
  out[12] = p.uptimeS & 0xFF; out[13] = (p.uptimeS >> 8) & 0xFF; out[14] = (p.uptimeS >> 16) & 0xFF; out[15] = (p.uptimeS >> 24) & 0xFF;
  out[16] = p.seq & 0xFF; out[17] = p.seq >> 8;
  out[18] = p.warmupS & 0xFF; out[19] = p.warmupS >> 8;
}

inline int16_t toTemp100(bool valid, float c) {
  if (!valid) return TEMP_INVALID;
  float v = c * 100.0f; return (int16_t)(v >= 0 ? v + 0.5f : v - 0.5f);
}
inline uint16_t toHum100(bool valid, float h) { return valid ? (uint16_t)(h * 100.0f + 0.5f) : HUM_INVALID; }

// ------------------------------------------------------------------ remote command guard
enum CmdResult : uint8_t {
  CMD_OK = 0, CMD_EXPIRED, CMD_DUPLICATE, CMD_REPLAYED, CMD_NOT_YET_VALID, CMD_CLOCK_UNSYNCED,
  CMD_BAD_EXPIRY, CMD_RATE_LIMITED, CMD_BAD_ID, CMD_WRONG_DEVICE, CMD_REVISION_CONFLICT,
};

inline const char* cmdResultName(CmdResult r) {
  switch (r) {
    case CMD_OK: return "ok"; case CMD_EXPIRED: return "expired"; case CMD_DUPLICATE: return "duplicate";
    case CMD_REPLAYED: return "replayed"; case CMD_NOT_YET_VALID: return "not_yet_valid";
    case CMD_CLOCK_UNSYNCED: return "clock_unsynced"; case CMD_BAD_EXPIRY: return "bad_expiry";
    case CMD_RATE_LIMITED: return "rate_limited"; case CMD_BAD_ID: return "bad_id";
    case CMD_WRONG_DEVICE: return "wrong_device"; case CMD_REVISION_CONFLICT: return "revision_conflict";
  }
  return "error";
}

struct CommandMeta {
  const char* id; const char* deviceId;
  uint64_t createdAtMs; uint64_t expiresAtMs;
};

// Replay protection: recent-ID ring + created-at high-water mark (both persisted to NVS by the sketch),
// expiry window, clock-skew allowance and a simple per-minute rate limit.
class CommandGuard {
 public:
  static const int RING = 16;
  static const uint64_t MAX_LIFETIME_MS = 10ULL * 60 * 1000;  // commands live at most 10 min
  static const uint64_t MAX_SKEW_MS = 5ULL * 60 * 1000;
  static const uint64_t REORDER_WINDOW_MS = 60ULL * 1000;
  static const int RATE_PER_MIN = 20;

  char ids[RING][24];
  int next = 0;
  uint64_t highWater = 0;
  uint32_t windowStartMs = 0; int windowCount = 0;

  CommandGuard() { memset(ids, 0, sizeof(ids)); }

  // nowEpochMs == 0 means the device clock is not synchronised.
  // requireClock: cloud commands require a synced clock; commands over an authenticated live BLE link do not.
  CmdResult check(const CommandMeta& m, const char* myDeviceId, uint64_t nowEpochMs, uint32_t nowMs, bool requireClock) {
    size_t idLen = m.id ? strlen(m.id) : 0;
    if (idLen < 8 || idLen > 23) return CMD_BAD_ID;
    if (m.deviceId && strcmp(m.deviceId, myDeviceId) != 0) return CMD_WRONG_DEVICE;
    if (seen(m.id)) return CMD_DUPLICATE;
    if (m.expiresAtMs <= m.createdAtMs || m.expiresAtMs - m.createdAtMs > MAX_LIFETIME_MS) return CMD_BAD_EXPIRY;
    if (nowEpochMs == 0) {
      if (requireClock) return CMD_CLOCK_UNSYNCED;
    } else {
      if (nowEpochMs >= m.expiresAtMs) return CMD_EXPIRED;
      if (m.createdAtMs > nowEpochMs + MAX_SKEW_MS) return CMD_NOT_YET_VALID;
    }
    if (highWater > REORDER_WINDOW_MS && m.createdAtMs + REORDER_WINDOW_MS < highWater) return CMD_REPLAYED;
    if (nowMs - windowStartMs < 60000UL && windowCount >= RATE_PER_MIN) return CMD_RATE_LIMITED;
    return CMD_OK;
  }

  // Call once a command has been processed (applied OR rejected after validation) so it is never re-run.
  void remember(const CommandMeta& m, uint32_t nowMs) {
    strncpy(ids[next], m.id, 23); ids[next][23] = 0;
    next = (next + 1) % RING;
    if (m.createdAtMs > highWater) highWater = m.createdAtMs;
    if (nowMs - windowStartMs >= 60000UL) { windowStartMs = nowMs; windowCount = 0; }
    windowCount++;
  }

  bool seen(const char* id) const {
    for (int i = 0; i < RING; i++) if (ids[i][0] && strcmp(ids[i], id) == 0) return true;
    return false;
  }
};

// ------------------------------------------------------------------ BLE message framing
// Messages longer than one ATT payload are split into chunks:
//   byte 0: message id (wraps), byte 1: bit7 = last chunk, bits0..6 = chunk index, then payload.
struct Reassembler {
  static const int MAX = 1024;
  char buf[MAX + 1];
  int len = 0; uint8_t msgId = 0; uint8_t expect = 0; bool active = false;

  // Returns true when a full message is available in buf (NUL-terminated, length len).
  // Returns false and resets on protocol error (sets error=true).
  bool feed(const uint8_t* data, int n, bool& error) {
    error = false;
    if (n < 2) { error = true; reset(); return false; }
    uint8_t id = data[0]; uint8_t idx = data[1] & 0x7F; bool last = data[1] & 0x80;
    if (idx == 0) { reset(); active = true; msgId = id; }
    else if (!active || id != msgId || idx != expect) { error = true; reset(); return false; }
    if (len + (n - 2) > MAX) { error = true; reset(); return false; }
    memcpy(buf + len, data + 2, n - 2); len += n - 2; expect = idx + 1;
    if (last) { buf[len] = 0; active = false; return true; }
    if (expect > 127) { error = true; reset(); }
    return false;
  }
  void reset() { len = 0; expect = 0; active = false; buf[0] = 0; }
};

// Number of chunks needed for a message of `len` bytes with ATT payload size `mtuPayload`.
inline int chunkCount(int len, int mtuPayload) {
  int per = mtuPayload - 2; if (per < 1) per = 1;
  return len == 0 ? 1 : (len + per - 1) / per;
}

// ------------------------------------------------------------------ device alert events (cloud)
// Edge-triggered event generation so the cloud receives transitions, not a stream of duplicates.
enum EventType : uint8_t {
  EV_NONE = 0, EV_SMOKE_WARNING, EV_SMOKE_DANGER, EV_SMOKE_CRITICAL, EV_WATER, EV_HUMIDITY, EV_TEMPERATURE,
  EV_SENSOR_ERROR, EV_RECOVERED,
};

inline const char* eventName(EventType e) {
  switch (e) {
    case EV_SMOKE_WARNING: return "smoke_warning"; case EV_SMOKE_DANGER: return "smoke_danger";
    case EV_SMOKE_CRITICAL: return "smoke_critical"; case EV_WATER: return "water_leak";
    case EV_HUMIDITY: return "high_humidity"; case EV_TEMPERATURE: return "high_temperature";
    case EV_SENSOR_ERROR: return "sensor_error"; case EV_RECOVERED: return "recovered";
    default: return "none";
  }
}

struct EventDetector {
  Severity smoke = NORMAL, water = NORMAL, overall = NORMAL;
  bool hum = false, temp = false, sensorErr = false;

  // Fills up to `max` events; returns count. Water events carry the new water severity in `sev`.
  int step(const AlarmOutput& o, bool sensorError, EventType* evs, Severity* sevs, int max) {
    int n = 0;
    auto push = [&](EventType e, Severity s) { if (n < max) { evs[n] = e; sevs[n] = s; n++; } };
    if (o.smoke > smoke) push(o.smoke == CRITICAL ? EV_SMOKE_CRITICAL : o.smoke == DANGER ? EV_SMOKE_DANGER : EV_SMOKE_WARNING, o.smoke);
    if (o.water > water) push(EV_WATER, o.water);
    if (o.humidity >= WARNING && !hum) push(EV_HUMIDITY, WARNING);
    if (o.temperature >= WARNING && !temp) push(EV_TEMPERATURE, WARNING);
    if (sensorError && !sensorErr) push(EV_SENSOR_ERROR, WARNING);
    if (o.overall == NORMAL && overall > NORMAL) push(EV_RECOVERED, NORMAL);
    smoke = o.smoke; water = o.water; overall = o.overall;
    hum = o.humidity >= WARNING; temp = o.temperature >= WARNING; sensorErr = sensorError;
    return n;
  }
};

}  // namespace sg
