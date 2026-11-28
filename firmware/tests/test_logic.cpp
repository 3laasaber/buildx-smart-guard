// Host-side unit tests for firmware/BuildX_Smart_Guard/sg_logic.h
// Build & run:  g++ -std=c++17 -Wall -Wextra -I../BuildX_Smart_Guard test_logic.cpp -o test_logic && ./test_logic
#include <cstdio>
#include <cmath>
#include <string>
#include "sg_logic.h"

using namespace sg;

static int g_fail = 0, g_pass = 0;
#define CHECK(cond) do { if (cond) g_pass++; else { g_fail++; std::printf("FAIL %s:%d  %s\n", __FILE__, __LINE__, #cond); } } while (0)
#define TEST(name) static void name()
#define RUN(name) do { std::printf("- %s\n", #name); name(); } while (0)

static Inputs in(uint32_t now, uint16_t smoke, uint8_t water = 0, bool dht = true, float t = 24, float h = 45) {
  Inputs i; i.nowMs = now; i.smokeValid = true; i.smokeFiltered = smoke; i.waterValid = true; i.waterPct = water;
  i.dhtValid = dht; i.temperatureC = t; i.humidityPct = h; return i;
}
static const uint32_t AFTER_WARMUP = 121000;

// ---------------------------------------------------------------- config
TEST(defaultsAreValid) {
  Config c = defaultConfig();
  CHECK(validateConfig(c) == CFG_OK);
  CHECK(c.smokeWarn == 850 && c.smokeDanger == 1100 && c.smokeCritical == 2000 && c.smokeRecover == 800);
  CHECK(c.waterWarn == 30 && c.waterDanger == 70 && c.waterCritical == 90);
  CHECK(c.humidityAlarm == 75 && c.tempWarn == 40 && c.muteSeconds == 30);
}

TEST(applyUpdatesIsAtomic) {
  Config c = defaultConfig();
  FieldUpdate ok[] = {{"smokeWarn", 900}, {"smokeRecover", 850}};
  CHECK(applyUpdates(c, ok, 2, false) == CFG_OK);
  CHECK(c.smokeWarn == 900 && c.smokeRecover == 850 && c.revision == 2);

  Config before = c;
  FieldUpdate bad[] = {{"smokeDanger", 1300}, {"smokeCritical", 1320}};  // gap < 50
  CHECK(applyUpdates(c, bad, 2, false) == CFG_ORDER_SMOKE);
  CHECK(c.smokeDanger == before.smokeDanger && c.revision == before.revision);  // unchanged
}

TEST(rangesAreEnforced) {
  Config c = defaultConfig();
  const char* f = nullptr;
  FieldUpdate a[] = {{"smokeCritical", 4000}};
  CHECK(applyUpdates(c, a, 1, false, &f) == CFG_OUT_OF_RANGE);
  CHECK(f && std::string(f) == "smokeCritical");
  FieldUpdate b[] = {{"tempWarn", 60}};  // beyond DHT11 0..50 range
  CHECK(applyUpdates(c, b, 1, false) == CFG_OUT_OF_RANGE);
  FieldUpdate u[] = {{"nonsense", 1}};
  CHECK(applyUpdates(c, u, 1, false) == CFG_UNKNOWN_FIELD);
  FieldUpdate w[] = {{"waterWarn", 60}, {"waterDanger", 62}};
  CHECK(applyUpdates(c, w, 2, false) == CFG_ORDER_WATER);
  FieldUpdate r[] = {{"smokeRecover", 860}};  // not below warning
  CHECK(applyUpdates(c, r, 1, false) == CFG_RECOVER_NOT_BELOW_WARN);
  FieldUpdate d[] = {{"dhtSampleMs", 500}};  // DHT11 needs >= 1 s
  CHECK(applyUpdates(c, d, 1, false) == CFG_OUT_OF_RANGE);
}

TEST(calibrationFieldsRequireLocalAuth) {
  Config c = defaultConfig();
  FieldUpdate cal[] = {{"waterDryRaw", 200}};
  CHECK(applyUpdates(c, cal, 1, false) == CFG_LOCAL_ONLY);
  CHECK(applyUpdates(c, cal, 1, true) == CFG_OK);
  FieldUpdate span[] = {{"waterWetRaw", 400}};
  CHECK(applyUpdates(c, span, 1, true) == CFG_CALIBRATION_SPAN);
}

// ---------------------------------------------------------------- filters
TEST(movingAverage) {
  MovingAverage<4> m;
  CHECK(m.add(100) == 100);
  m.add(200); m.add(300);
  CHECK(m.add(400) == 250);
  CHECK(m.add(800) == 425);  // 200,300,400,800
  CHECK(m.full());
}

TEST(spikeFilterRejectsSingleSpike) {
  SpikeFilter f;
  for (int i = 0; i < 20; i++) f.add(500);
  uint16_t v = f.add(4095);  // single spike
  CHECK(v < 520);
  for (int i = 0; i < 30; i++) v = f.add(2000);  // genuine step
  CHECK(v > 1950);
}

TEST(waterPercentMapping) {
  CHECK(waterPercent(100, 150, 2600) == 0);
  CHECK(waterPercent(2600, 150, 2600) == 100);
  CHECK(waterPercent(4095, 150, 2600) == 100);
  CHECK(waterPercent(1375, 150, 2600) == 50);
  CHECK(waterPercent(500, 600, 600) == 0);  // degenerate calibration
}

// ---------------------------------------------------------------- alarms
TEST(smokeSilentDuringWarmupOthersActive) {
  AlarmEngine e(0); Config c = defaultConfig();
  AlarmOutput o = e.evaluate(in(1000, 2571, 75), c);
  CHECK(o.warmup);
  CHECK(o.smoke == NORMAL);
  CHECK(o.water == DANGER);            // water alarm still operational during warmup
  CHECK(o.overall == DANGER);
  CHECK(o.flags & F_WARMUP);
  CHECK(o.warmupRemainingS == 119);
  o = e.evaluate(in(119999, 300), c);
  CHECK(o.warmup && o.warmupRemainingS == 1);
  o = e.evaluate(in(120000, 300), c);
  CHECK(!o.warmup && o.warmupRemainingS == 0);
}

TEST(smokeSeverityLevels) {
  Config c = defaultConfig();
  CHECK(smokeLevelFor(665, c) == NORMAL);
  CHECK(smokeLevelFor(849, c) == NORMAL);
  CHECK(smokeLevelFor(850, c) == WARNING);
  CHECK(smokeLevelFor(1099, c) == WARNING);
  CHECK(smokeLevelFor(1100, c) == DANGER);
  CHECK(smokeLevelFor(1999, c) == DANGER);
  CHECK(smokeLevelFor(2000, c) == CRITICAL);
  CHECK(smokeLevelFor(2571, c) == CRITICAL);
}

TEST(smokeEscalatesImmediatelyRecoversWithHysteresis) {
  AlarmEngine e(0); Config c = defaultConfig();
  uint32_t t = AFTER_WARMUP;
  CHECK(e.evaluate(in(t, 665), c).overall == NORMAL);
  CHECK(e.evaluate(in(t += 200, 2571), c).smoke == CRITICAL);  // immediate
  // Falls to 820: below danger band but above recover(800) -> steps down to WARNING after 5 s, never NORMAL
  for (int i = 0; i < 20; i++) e.evaluate(in(t += 200, 820), c);   // 4 s
  CHECK(e.evaluate(in(t += 200, 820), c).smoke == CRITICAL);        // still holding
  for (int i = 0; i < 10; i++) e.evaluate(in(t += 200, 820), c);
  AlarmOutput o = e.evaluate(in(t += 200, 820), c);
  CHECK(o.smoke == WARNING);
  for (int i = 0; i < 100; i++) o = e.evaluate(in(t += 200, 820), c);
  CHECK(o.smoke == WARNING);  // 820 is not below 800
  // Below 800 for < 5 s then a bump resets the timer
  for (int i = 0; i < 20; i++) o = e.evaluate(in(t += 200, 790), c);
  o = e.evaluate(in(t += 200, 810), c);
  for (int i = 0; i < 20; i++) o = e.evaluate(in(t += 200, 790), c);
  CHECK(o.smoke == WARNING);
  // 5 consecutive seconds below 800 -> NORMAL
  for (int i = 0; i < 10; i++) o = e.evaluate(in(t += 200, 790), c);
  CHECK(o.smoke == NORMAL);
}

TEST(waterHysteresis) {
  AlarmEngine e(0); Config c = defaultConfig();
  uint32_t t = AFTER_WARMUP;
  CHECK(e.evaluate(in(t, 600, 31), c).water == WARNING);
  CHECK(e.evaluate(in(t += 250, 600, 91), c).water == CRITICAL);
  AlarmOutput o;
  for (int i = 0; i < 40; i++) o = e.evaluate(in(t += 250, 600, 87), c);  // 87 >= 85 (90-5) -> stays
  CHECK(o.water == CRITICAL);
  for (int i = 0; i < 20; i++) o = e.evaluate(in(t += 250, 600, 50), c);
  CHECK(o.water == WARNING);  // 50: target WARNING (>=30)
  for (int i = 0; i < 20; i++) o = e.evaluate(in(t += 250, 600, 27), c);  // 27 not < 25
  CHECK(o.water == WARNING);
  for (int i = 0; i < 20; i++) o = e.evaluate(in(t += 250, 600, 10), c);
  CHECK(o.water == NORMAL);
}

TEST(humidityAndTemperatureWarnings) {
  AlarmEngine e(0); Config c = defaultConfig();
  uint32_t t = AFTER_WARMUP;
  AlarmOutput o = e.evaluate(in(t, 600, 0, true, 24, 80), c);
  CHECK(o.humidity == WARNING && (o.flags & F_HUMIDITY_ALARM) && o.overall == WARNING);
  o = e.evaluate(in(t += 1000, 600, 0, true, 41, 50), c);
  CHECK(o.temperature == WARNING && (o.flags & F_TEMP_ALARM));
  // invalid DHT clears climate alarms and the DHT valid flag
  o = e.evaluate(in(t += 1000, 600, 0, false, 0, 0), c);
  CHECK(o.humidity == NORMAL && o.temperature == NORMAL && !(o.flags & F_DHT_VALID));
}

TEST(highestSeverityWins) {
  AlarmEngine e(0); Config c = defaultConfig();
  AlarmOutput o = e.evaluate(in(AFTER_WARMUP, 900, 95, true, 24, 80), c);
  CHECK(o.smoke == WARNING && o.water == CRITICAL && o.overall == CRITICAL);
  CHECK((o.flags & F_SMOKE_WARNING) && !(o.flags & F_SMOKE_ALARM) && (o.flags & F_WATER_ALARM));
}

TEST(muteOnlyAtWarningAndCancelledOnEscalation) {
  AlarmEngine e(0); Config c = defaultConfig();
  uint32_t t = AFTER_WARMUP;
  e.evaluate(in(t, 600), c);
  CHECK(!e.requestMute(t, c));                   // nothing to mute
  e.evaluate(in(t += 200, 900), c);
  CHECK(e.requestMute(t, c));
  AlarmOutput o = e.evaluate(in(t += 200, 900), c);
  CHECK(o.muted && (o.flags & F_MUTED));
  CHECK(!buzzerOn(o.overall, o.muted, 0, c));
  o = e.evaluate(in(t += 200, 1200), c);          // escalates to DANGER
  CHECK(!o.muted && o.overall == DANGER);
  CHECK(!e.requestMute(t, c));                    // danger cannot be muted
  CHECK(buzzerOn(DANGER, true, 0, c));            // buzzer ignores mute for danger
  CHECK(buzzerOn(CRITICAL, true, 0, c));
}

TEST(muteExpires) {
  AlarmEngine e(0); Config c = defaultConfig();
  uint32_t t = AFTER_WARMUP;
  e.evaluate(in(t, 900), c);
  e.requestMute(t, c);
  AlarmOutput o = e.evaluate(in(t + 29000, 900), c);
  CHECK(o.muted);
  o = e.evaluate(in(t + 30000, 900), c);
  CHECK(!o.muted);
}

// ---------------------------------------------------------------- buzzer / LEDs
TEST(buzzerPatterns) {
  Config c = defaultConfig();
  CHECK(!buzzerOn(NORMAL, false, 0, c));
  CHECK(buzzerOn(WARNING, false, 0, c) && buzzerOn(WARNING, false, 149, c) && !buzzerOn(WARNING, false, 150, c));
  CHECK(!buzzerOn(WARNING, false, 2999, c) && buzzerOn(WARNING, false, 3000, c));
  CHECK(buzzerOn(DANGER, false, 0, c) && buzzerOn(DANGER, false, 249, c) && !buzzerOn(DANGER, false, 250, c) && buzzerOn(DANGER, false, 500, c));
  CHECK(buzzerOn(CRITICAL, false, 899, c) && !buzzerOn(CRITICAL, false, 900, c) && buzzerOn(CRITICAL, false, 1000, c));
  // duty cycles over 10 s
  int on = 0; for (uint32_t ms = 0; ms < 10000; ms++) on += buzzerOn(CRITICAL, false, ms, c);
  CHECK(on == 9000);
  on = 0; for (uint32_t ms = 0; ms < 9000; ms++) on += buzzerOn(WARNING, false, ms, c);
  CHECK(on == 450);
}

TEST(patternClockRestartsOnChange) {
  PatternClock pc;
  CHECK(pc.msIn(WARNING, 1000) == 0);
  CHECK(pc.msIn(WARNING, 1700) == 700);
  CHECK(pc.msIn(DANGER, 1800) == 0);
}

TEST(ledStates) {
  Leds l = ledsFor(NORMAL, false, false, 0); CHECK(l.green && !l.yellow && !l.red);
  l = ledsFor(NORMAL, true, false, 0); CHECK(!l.green && l.yellow);
  l = ledsFor(WARNING, false, false, 0); CHECK(l.yellow && !l.red);
  l = ledsFor(DANGER, false, false, 0); CHECK(l.red && !l.green);
  CHECK(ledsFor(CRITICAL, false, false, 0).red && !ledsFor(CRITICAL, false, false, 250).red);  // flashing
}

// ---------------------------------------------------------------- sensors
TEST(dhtPlausibility) {
  DhtTracker d;
  CHECK(!d.valid(0, 2000));
  d.onRead(true, 24.0f, 45.0f, 1000); CHECK(d.valid(1000, 2000));
  d.onRead(true, 120.0f, 45.0f, 3000); CHECK(d.valid(3000, 2000));   // 1 failure tolerated
  d.onRead(false, NAN, NAN, 5000);
  d.onRead(false, NAN, NAN, 7000); CHECK(!d.valid(7000, 2000));      // 3 consecutive failures
  d.onRead(true, 25.0f, 50.0f, 9000); CHECK(d.valid(9000, 2000));
  CHECK(!d.valid(9000 + 8001, 2000));                                  // stale
}

TEST(smokeDisconnectSuspect) {
  SmokeHealth h;
  CHECK(!h.suspect(10, true, 0));
  CHECK(!h.suspect(10, false, 1000));
  CHECK(!h.suspect(10, false, 10999));
  CHECK(h.suspect(10, false, 11001));
  CHECK(!h.suspect(665, false, 12000));
}

// ---------------------------------------------------------------- packet
TEST(packetEncodingLittleEndian) {
  PacketFields p; p.flags = F_DHT_VALID | F_SMOKE_WARNING; p.severity = WARNING; p.waterPct = 12;
  p.smokeRaw = 850; p.waterRaw = 1000; p.temp100 = toTemp100(true, -5.25f); p.hum100 = toHum100(true, 45.36f);
  p.uptimeS = 0x12345678; p.seq = 0x1234; p.warmupS = 0;
  uint8_t b[20]; encodePacket(p, b);
  CHECK(b[0] == 2 && b[1] == 0x06 && b[2] == 1 && b[3] == 12);
  CHECK(b[4] == 0x52 && b[5] == 0x03);
  CHECK(b[8] == 0xF3 && b[9] == 0xFD);       // -525
  CHECK(b[10] == 0xB8 && b[11] == 0x11);     // 4536
  CHECK(b[12] == 0x78 && b[15] == 0x12 && b[16] == 0x34 && b[17] == 0x12);
  CHECK(toTemp100(false, 20) == TEMP_INVALID && toHum100(false, 20) == HUM_INVALID);
}

// ---------------------------------------------------------------- commands
static CommandMeta cmd(const char* id, uint64_t created, uint64_t expires) {
  CommandMeta m; m.id = id; m.deviceId = "sg-aabbccddeeff"; m.createdAtMs = created; m.expiresAtMs = expires; return m;
}
static const uint64_t NOW = 1795000000000ULL;

TEST(commandValidAndDuplicate) {
  CommandGuard g;
  CommandMeta m = cmd("cmd-0001-abcd", NOW - 1000, NOW + 60000);
  CHECK(g.check(m, "sg-aabbccddeeff", NOW, 0, true) == CMD_OK);
  g.remember(m, 0);
  CHECK(g.check(m, "sg-aabbccddeeff", NOW, 10, true) == CMD_DUPLICATE);
}

TEST(commandExpiryAndClock) {
  CommandGuard g;
  CHECK(g.check(cmd("cmd-expired-1", NOW - 120000, NOW - 1), "sg-aabbccddeeff", NOW, 0, true) == CMD_EXPIRED);
  CHECK(g.check(cmd("cmd-toolong-1", NOW, NOW + 11 * 60000ULL), "sg-aabbccddeeff", NOW, 0, true) == CMD_BAD_EXPIRY);
  CHECK(g.check(cmd("cmd-inverted", NOW, NOW - 5), "sg-aabbccddeeff", NOW, 0, true) == CMD_BAD_EXPIRY);
  CHECK(g.check(cmd("cmd-future-01", NOW + 6 * 60000ULL, NOW + 7 * 60000ULL), "sg-aabbccddeeff", NOW, 0, true) == CMD_NOT_YET_VALID);
  CHECK(g.check(cmd("cmd-noclock-1", NOW, NOW + 60000), "sg-aabbccddeeff", 0, 0, true) == CMD_CLOCK_UNSYNCED);
  CHECK(g.check(cmd("cmd-noclock-1", NOW, NOW + 60000), "sg-aabbccddeeff", 0, 0, false) == CMD_OK);  // live BLE link
}

TEST(commandReplayWrongDeviceRateLimit) {
  CommandGuard g;
  CommandMeta newer = cmd("cmd-newer-001", NOW, NOW + 60000);
  CHECK(g.check(newer, "sg-aabbccddeeff", NOW, 0, true) == CMD_OK); g.remember(newer, 0);
  CHECK(g.check(cmd("cmd-older-001", NOW - 120000, NOW + 1000), "sg-aabbccddeeff", NOW, 0, true) == CMD_REPLAYED);
  CHECK(g.check(cmd("cmd-other-dev", NOW, NOW + 60000), "sg-000000000000", NOW, 0, true) == CMD_WRONG_DEVICE);
  CHECK(g.check(cmd("short", NOW, NOW + 60000), "sg-aabbccddeeff", NOW, 0, true) == CMD_BAD_ID);
  CommandGuard r;
  char ids[25][24];
  int okCount = 0;
  for (int i = 0; i < 25; i++) {
    std::snprintf(ids[i], 24, "cmd-rate-%04d", i);
    CommandMeta m = cmd(ids[i], NOW, NOW + 60000);
    if (r.check(m, "sg-aabbccddeeff", NOW, 1000 + i, true) == CMD_OK) { r.remember(m, 1000 + i); okCount++; }
  }
  CHECK(okCount == CommandGuard::RATE_PER_MIN);
  CommandMeta later = cmd("cmd-rate-late", NOW + 61000, NOW + 120000);
  CHECK(r.check(later, "sg-aabbccddeeff", NOW + 61000, 62000, true) == CMD_OK);  // new window
}

// ---------------------------------------------------------------- framing
TEST(reassemblerJoinsChunks) {
  Reassembler r; bool err;
  const uint8_t c0[] = {7, 0x00, '{', '"', 'a'};
  const uint8_t c1[] = {7, 0x81, '"', ':', '1', '}'};
  CHECK(!r.feed(c0, sizeof c0, err) && !err);
  CHECK(r.feed(c1, sizeof c1, err) && !err);
  CHECK(std::string(r.buf) == "{\"a\":1}");
}

TEST(reassemblerRejectsOutOfOrder) {
  Reassembler r; bool err;
  const uint8_t c0[] = {1, 0x00, 'x'};
  const uint8_t c2[] = {1, 0x82, 'y'};
  r.feed(c0, sizeof c0, err);
  CHECK(!r.feed(c2, sizeof c2, err) && err);
  const uint8_t other[] = {2, 0x81, 'z'};
  CHECK(!r.feed(other, sizeof other, err) && err);
  CHECK(chunkCount(0, 20) == 1 && chunkCount(18, 20) == 1 && chunkCount(19, 20) == 2 && chunkCount(500, 244) == 3);
}

// ---------------------------------------------------------------- events
TEST(eventDetectorEdges) {
  EventDetector d; EventType ev[8]; Severity sv[8];
  AlarmOutput o = {};
  o.overall = WARNING; o.smoke = WARNING;
  CHECK(d.step(o, false, ev, sv, 8) == 1 && ev[0] == EV_SMOKE_WARNING);
  CHECK(d.step(o, false, ev, sv, 8) == 0);                                   // no duplicate
  o.smoke = CRITICAL; o.overall = CRITICAL;
  CHECK(d.step(o, false, ev, sv, 8) == 1 && ev[0] == EV_SMOKE_CRITICAL && sv[0] == CRITICAL);
  o.smoke = NORMAL; o.overall = NORMAL;
  CHECK(d.step(o, false, ev, sv, 8) == 1 && ev[0] == EV_RECOVERED);
  CHECK(d.step(o, true, ev, sv, 8) == 1 && ev[0] == EV_SENSOR_ERROR);
}

int main() {
  RUN(defaultsAreValid); RUN(applyUpdatesIsAtomic); RUN(rangesAreEnforced); RUN(calibrationFieldsRequireLocalAuth);
  RUN(movingAverage); RUN(spikeFilterRejectsSingleSpike); RUN(waterPercentMapping);
  RUN(smokeSilentDuringWarmupOthersActive); RUN(smokeSeverityLevels); RUN(smokeEscalatesImmediatelyRecoversWithHysteresis);
  RUN(waterHysteresis); RUN(humidityAndTemperatureWarnings); RUN(highestSeverityWins);
  RUN(muteOnlyAtWarningAndCancelledOnEscalation); RUN(muteExpires);
  RUN(buzzerPatterns); RUN(patternClockRestartsOnChange); RUN(ledStates);
  RUN(dhtPlausibility); RUN(smokeDisconnectSuspect); RUN(packetEncodingLittleEndian);
  RUN(commandValidAndDuplicate); RUN(commandExpiryAndClock); RUN(commandReplayWrongDeviceRateLimit);
  RUN(reassemblerJoinsChunks); RUN(reassemblerRejectsOutOfOrder); RUN(eventDetectorEdges);
  std::printf("\n%d checks passed, %d failed\n", g_pass, g_fail);
  return g_fail == 0 ? 0 : 1;
}
