// ST7735 160x128 interface (rotation 3). Only regions whose content changed are redrawn,
// using opaque text (fg+bg) over fixed-width fields, so the screen never flickers.
#pragma once
#include <SPI.h>
#include <Adafruit_GFX.h>
#include <Adafruit_ST7735.h>
#include "sg_config.h"
#include "sg_state.h"

#define RGB565(r, g, b) (uint16_t)((((r) & 0xF8) << 8) | (((g) & 0xFC) << 3) | ((b) >> 3))

namespace ui {
static const uint16_t BG = RGB565(8, 19, 33);        // deep navy #081321
static const uint16_t PANEL = RGB565(20, 35, 52);    // charcoal #142334
static const uint16_t TEXT = RGB565(238, 242, 247);
static const uint16_t MUTED = RGB565(139, 154, 176);
static const uint16_t GREEN = RGB565(53, 214, 166);  // emerald #35D6A6
static const uint16_t AMBER = RGB565(255, 181, 71);  // #FFB547
static const uint16_t RED = RGB565(239, 68, 68);     // #EF4444
static const uint16_t CRIT = RGB565(220, 38, 38);    // #DC2626
}  // namespace ui

class Display {
 public:
  Display() : tft_(&SPI, PIN_TFT_CS, PIN_TFT_DC, PIN_TFT_RST) {}

  void begin() {
    SPI.begin(PIN_TFT_SCK, -1, PIN_TFT_MOSI, PIN_TFT_CS);
    tft_.initR(TFT_INIT_TAB);
    tft_.setRotation(TFT_ROTATION);
    tft_.fillScreen(ui::BG);
    splash();
  }

  void splash() {
    tft_.fillScreen(ui::BG);
    drawShield(64, 22, ui::GREEN);
    tft_.setTextColor(ui::TEXT, ui::BG); tft_.setTextSize(1);
    centered("BuildX Smart Guard", 82);
    tft_.setTextColor(ui::MUTED, ui::BG);
    centered("BuildX HUE - Horus Univ.", 96);
    centered("fw " SG_FW_VERSION, 110);
  }

  // Full-screen pairing / setup overlays take priority over the dashboard.
  void showPairingCode(uint32_t code) {
    tft_.fillScreen(ui::BG);
    tft_.setTextColor(ui::AMBER, ui::BG); tft_.setTextSize(1);
    centered("BLUETOOTH PAIRING", 14);
    tft_.setTextColor(ui::MUTED, ui::BG);
    centered("Enter this code on", 34);
    centered("your phone:", 46);
    char b[8]; snprintf(b, sizeof b, "%06lu", (unsigned long)code);
    tft_.setTextSize(3); tft_.setTextColor(ui::TEXT, ui::BG);
    centered(b, 66, 3);
    tft_.setTextSize(1); tft_.setTextColor(ui::MUTED, ui::BG);
    centered("Only pair if you are", 102);
    centered("setting up this device", 114);
    overlay_ = true;
  }

  void showMessage(const char* l1, const char* l2, uint16_t color) {
    tft_.fillScreen(ui::BG);
    tft_.setTextSize(1); tft_.setTextColor(color, ui::BG); centered(l1, 50);
    tft_.setTextColor(ui::MUTED, ui::BG); centered(l2, 66);
    overlay_ = true;
  }

  void clearOverlay() { if (overlay_) { overlay_ = false; layoutDrawn_ = false; } }
  bool overlayActive() const { return overlay_; }

  void render(const Snapshot& s, const NetStatus& n, const char* footer, uint32_t now) {
    if (overlay_) return;
    if (!layoutDrawn_) drawLayout();

    // Header indicators
    indicator(112, "W", n.wifi == WIFI_CONNECTED ? ui::GREEN : (n.apActive ? ui::AMBER : ui::MUTED), 0);
    indicator(128, "C", n.cloud == CLOUD_ONLINE ? ui::GREEN : (n.cloud == CLOUD_ERROR ? ui::RED : ui::MUTED), 1);
    indicator(144, "B", n.bleClients ? ui::GREEN : ui::MUTED, 2);

    // Status banner
    const char* st = stateName(s);
    char banner[22];
    uint16_t bg;
    bool flash = false;
    switch (s.alarm.overall) {
      case sg::CRITICAL: bg = ui::CRIT; flash = true; break;
      case sg::DANGER: bg = ui::RED; break;
      case sg::WARNING: bg = ui::AMBER; break;
      default: bg = s.alarm.warmup || s.sensorError ? ui::AMBER : ui::GREEN;
    }
    if (s.alarm.warmup && s.alarm.overall == sg::NORMAL) snprintf(banner, sizeof banner, "WARMUP %3lus", (unsigned long)s.alarm.warmupRemainingS);
    else if (s.sensorError && s.alarm.overall == sg::NORMAL) snprintf(banner, sizeof banner, "SENSOR ERROR");
    else snprintf(banner, sizeof banner, "%s%s", st, s.alarm.muted ? " (MUTED)" : "");
    if (flash && (now / 400) % 2) bg = ui::BG;
    if (strcmp(banner, lastBanner_) != 0 || bg != lastBannerBg_) {
      tft_.fillRect(0, 17, 160, 24, bg);
      tft_.setTextSize(strlen(banner) <= 9 ? 2 : 1);
      tft_.setTextColor(bg == ui::AMBER || bg == ui::GREEN ? ui::BG : ui::TEXT, bg);
      centered(banner, strlen(banner) <= 9 ? 21 : 25, strlen(banner) <= 9 ? 2 : 1);
      tft_.setTextSize(1);
      strncpy(lastBanner_, banner, sizeof lastBanner_); lastBannerBg_ = bg;
    }

    char v[12];
    // Smoke RAW
    snprintf(v, sizeof v, "%4u", s.smokeFiltered);
    field(0, 4, 56, v, levelColor(s.alarm.smoke, s.alarm.warmup), 2);
    // Water %
    snprintf(v, sizeof v, "%3u%%", s.waterPct);
    field(1, 84, 56, v, levelColor(s.alarm.water, false), 2);
    // Temperature
    if (s.dhtValid) snprintf(v, sizeof v, "%4.1fC", s.temperatureC); else snprintf(v, sizeof v, " --.-C");
    field(2, 4, 96, v, s.dhtValid ? levelColor(s.alarm.temperature, false) : ui::AMBER, 2);
    // Humidity
    if (s.dhtValid) snprintf(v, sizeof v, "%3.0f%%", s.humidityPct); else snprintf(v, sizeof v, " --%%");
    field(3, 84, 96, v, s.dhtValid ? levelColor(s.alarm.humidity, false) : ui::AMBER, 2);
    // Footer
    char f[27]; snprintf(f, sizeof f, "%-26s", footer);
    field(4, 2, 119, f, ui::MUTED, 1);
  }

 private:
  Adafruit_ST7735 tft_;
  bool layoutDrawn_ = false, overlay_ = false;
  char lastBanner_[22] = {0};
  uint16_t lastBannerBg_ = 0;
  char lastField_[5][28] = {{0}};
  uint16_t lastFieldColor_[5] = {0};
  uint16_t lastInd_[3] = {1, 1, 1};

  uint16_t levelColor(sg::Severity l, bool warm) {
    if (warm) return ui::AMBER;
    switch (l) { case sg::CRITICAL: return ui::CRIT; case sg::DANGER: return ui::RED; case sg::WARNING: return ui::AMBER; default: return ui::TEXT; }
  }

  void drawLayout() {
    tft_.fillScreen(ui::BG);
    tft_.setTextSize(1); tft_.setTextColor(ui::TEXT, ui::BG);
    tft_.setCursor(3, 4); tft_.print("BuildX Smart Guard");
    tft_.drawFastHLine(0, 15, 160, ui::PANEL);
    tft_.setTextColor(ui::MUTED, ui::BG);
    tft_.setCursor(4, 45); tft_.print("SMOKE RAW");
    tft_.setCursor(84, 45); tft_.print("WATER");
    tft_.setCursor(4, 85); tft_.print("TEMP");
    tft_.setCursor(84, 85); tft_.print("HUMIDITY");
    tft_.drawFastVLine(80, 44, 72, ui::PANEL);
    tft_.drawFastHLine(0, 82, 160, ui::PANEL);
    layoutDrawn_ = true;
    lastBanner_[0] = 0; lastBannerBg_ = 0;
    for (int i = 0; i < 5; i++) { lastField_[i][0] = 0; lastFieldColor_[i] = 0; }
    for (int i = 0; i < 3; i++) lastInd_[i] = 1;
  }

  void field(int idx, int x, int y, const char* text, uint16_t color, uint8_t size) {
    if (strcmp(text, lastField_[idx]) == 0 && color == lastFieldColor_[idx]) return;
    tft_.setTextSize(size); tft_.setTextColor(color, ui::BG);
    tft_.setCursor(x, y); tft_.print(text);
    tft_.setTextSize(1);
    strncpy(lastField_[idx], text, 27); lastFieldColor_[idx] = color;
  }

  void indicator(int x, const char* label, uint16_t color, int idx) {
    if (lastInd_[idx] == color) return;
    tft_.fillRoundRect(x, 2, 13, 11, 2, color);
    tft_.setTextColor(ui::BG, color); tft_.setCursor(x + 4, 4); tft_.print(label);
    lastInd_[idx] = color;
  }

  void centered(const char* s, int y, uint8_t size = 1) {
    int w = strlen(s) * 6 * size;
    tft_.setCursor((160 - w) / 2, y); tft_.print(s);
  }

  // Project-specific shield + X mark (not an official BuildX/Horus University logo).
  void drawShield(int cx, int top, uint16_t c) {
    for (int i = 0; i < 3; i++) {
      tft_.drawLine(cx - 22 + i, top, cx + 22 - i, top, c);
      tft_.drawLine(cx - 22 + i, top, cx - 22 + i, top + 24, c);
      tft_.drawLine(cx + 22 - i, top, cx + 22 - i, top + 24, c);
      tft_.drawLine(cx - 22 + i, top + 24, cx, top + 50 - i, c);
      tft_.drawLine(cx + 22 - i, top + 24, cx, top + 50 - i, c);
    }
    for (int i = -1; i <= 1; i++) {
      tft_.drawLine(cx - 10 + i, top + 12, cx + 10 + i, top + 34, ui::TEXT);
      tft_.drawLine(cx + 10 + i, top + 12, cx - 10 + i, top + 34, ui::TEXT);
    }
  }
};
