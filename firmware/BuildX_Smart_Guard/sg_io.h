// Sensors (non-blocking sampling) and outputs (buzzer + LEDs, including test patterns).
#pragma once
#include <DHTesp.h>
#include "sg_config.h"
#include "sg_state.h"

// ------------------------------------------------------------------ sensors
class Sensors {
 public:
  void begin() {
    analogReadResolution(12);
    analogSetPinAttenuation(PIN_MQ2, ADC_11db);    // ~0..3.1 V range; divider keeps MQ-2 at <= 2.5 V
    analogSetPinAttenuation(PIN_WATER, ADC_11db);
    dht_.setup(PIN_DHT, DHTesp::DHT11);
  }

  // Call every loop iteration; each sensor runs on its own interval.
  void poll(uint32_t now, const sg::Config& c) {
    if (now - lastSmoke_ >= c.smokeSampleMs) {
      lastSmoke_ = now;
      smokeRaw = analogRead(PIN_MQ2);
      smokeFiltered = smokeAvg_.add(smokeRaw);   // 8 samples x 200 ms = 1.6 s window
    }
    if (now - lastWater_ >= c.waterSampleMs) {
      lastWater_ = now;
      waterRaw = analogRead(PIN_WATER);
      waterFiltered = waterFilter_.add(waterRaw);
      waterPct = sg::waterPercent(waterFiltered, c.waterDryRaw, c.waterWetRaw);
      waterReady = true;
    }
    // DHT11: one read every >= 1 s (default 2 s). The read itself takes ~20 ms.
    if (now - lastDht_ >= c.dhtSampleMs || lastDht_ == 0) {
      lastDht_ = now == 0 ? 1 : now;
      TempAndHumidity v = dht_.getTempAndHumidity();
      bool ok = dht_.getStatus() == DHTesp::ERROR_NONE;
      dht.onRead(ok, v.temperature, v.humidity, now);
      if (!ok && dht.failures == 3) LOGF("SENSOR", "DHT11 read error: %s", dht_.getStatusString());
    }
  }

  bool smokeReady() const { return smokeAvg_.count >= 3; }

  uint16_t smokeRaw = 0, smokeFiltered = 0, waterRaw = 0, waterFiltered = 0;
  uint8_t waterPct = 0;
  bool waterReady = false;
  sg::DhtTracker dht;
  sg::SmokeHealth smokeHealth;

  // Averages a few fresh samples for calibration (blocking ~50 ms; only used on explicit user request).
  uint16_t averageRaw(int pin, int n = 32) {
    uint32_t s = 0; for (int i = 0; i < n; i++) { s += analogRead(pin); delayMicroseconds(1500); }
    return s / n;
  }

 private:
  DHTesp dht_;
  sg::MovingAverage<8> smokeAvg_;
  sg::SpikeFilter waterFilter_;
  uint32_t lastSmoke_ = 0, lastWater_ = 0, lastDht_ = 0;
};

// ------------------------------------------------------------------ outputs
class Outputs {
 public:
  void begin() {
    // GPIO 8 is a strapping pin and the red LED is active LOW: drive HIGH (off) *before* enabling output.
    digitalWrite(PIN_LED_RED, HIGH);
    pinMode(PIN_LED_RED, OUTPUT);
    pinMode(PIN_LED_GREEN, OUTPUT); digitalWrite(PIN_LED_GREEN, LOW);
    pinMode(PIN_LED_YELLOW, OUTPUT); digitalWrite(PIN_LED_YELLOW, LOW);
    pinMode(PIN_BUZZER, OUTPUT); buzzer(false);
  }

  // Alarm output always wins over test patterns.
  void update(const Snapshot& s, const sg::Config& c, uint32_t now) {
    bool alarmActive = s.alarm.overall > sg::NORMAL;
    if (alarmActive && testUntil_) { testUntil_ = 0; LOGF("OUT", "test aborted: alarm active"); }

    bool bz; sg::Leds l;
    if (testUntil_ && (int32_t)(now - testUntil_) < 0) {
      uint32_t t = now - testStart_;
      if (testKind_ == 1) {  // LED test: green, yellow, red, all
        int phase = (t / 750) % 4;
        l.green = phase == 0 || phase == 3; l.yellow = phase == 1 || phase == 3; l.red = phase == 2 || phase == 3;
        bz = false;
      } else {               // buzzer test: three 120 ms beeps
        l = sg::ledsFor(s.alarm.overall, s.alarm.warmup, s.sensorError, now);
        bz = t < 1200 && (t % 400) < 120;
      }
    } else {
      testUntil_ = 0;
      l = sg::ledsFor(s.alarm.overall, s.alarm.warmup, s.sensorError, now);
      bz = sg::buzzerOn(s.alarm.overall, s.alarm.muted, clock_.msIn(s.alarm.overall, now), c);
    }
    digitalWrite(PIN_LED_GREEN, l.green ? HIGH : LOW);
    digitalWrite(PIN_LED_YELLOW, l.yellow ? HIGH : LOW);
    digitalWrite(PIN_LED_RED, l.red ? LOW : HIGH);  // active LOW
    buzzer(bz);
  }

  bool startTest(uint8_t kind, uint32_t now, const Snapshot& s) {
    if (s.alarm.overall > sg::NORMAL) return false;  // never mask a real alarm
    testKind_ = kind; testStart_ = now; testUntil_ = now + (kind == 1 ? 3000 : 1300);
    if (testUntil_ == 0) testUntil_ = 1;
    return true;
  }

 private:
  void buzzer(bool on) { digitalWrite(PIN_BUZZER, (on == (BUZZER_ACTIVE_HIGH == 1)) ? HIGH : LOW); }
  sg::PatternClock clock_;
  uint32_t testUntil_ = 0, testStart_ = 0;
  uint8_t testKind_ = 0;
};
