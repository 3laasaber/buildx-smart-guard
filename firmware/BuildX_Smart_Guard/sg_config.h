// BuildX Smart Guard — hardware and build configuration.
#pragma once

#define SG_FW_VERSION "2.0.0"
#define SG_MODEL "SG-C3-1"
#define SG_HW "ESP32-C3 Super Mini"

// ---- Exact GPIO assignments (do not change without a verified hardware reason) ----
#define PIN_MQ2 0          // MQ-2 AO through 10k/10k divider (max ~2.5 V at the pin)
#define PIN_WATER 1        // water sensor AO (3.3 V supply)
#define PIN_DHT 3          // DHT11 data
#define PIN_BUZZER 4       // active buzzer via transistor driver
#define PIN_TFT_DC 5
#define PIN_TFT_SCK 6
#define PIN_TFT_MOSI 7
#define PIN_LED_RED 8      // ACTIVE LOW. Strapping pin: keep HIGH (LED off) at boot.
#define PIN_TFT_CS 10
#define PIN_LED_GREEN 20   // active HIGH (UART0 RX by default — never call Serial.begin())
#define PIN_LED_YELLOW 21  // active HIGH (UART0 TX by default)
#define PIN_TFT_RST -1

#define BUZZER_ACTIVE_HIGH 1   // NPN low-side driver: GPIO HIGH = buzzer on

// ---- ST7735 160x128 ----
// Most 1.8" 160x128 modules are INITR_BLACKTAB. If colours/offsets look wrong try INITR_GREENTAB.
#define TFT_INIT_TAB INITR_BLACKTAB
#define TFT_ROTATION 3

// ---- Radio names ----
#define SG_BLE_NAME "BuildX-SmartGuard"
#define SG_AP_SSID "BuildX-SmartGuard"

// ---- Timing ----
#define SG_TELEMETRY_BLE_MS 1000UL     // BLE notify / local packet cadence (~1 s)
#define SG_DISPLAY_MS 250UL
#define SG_AP_FALLBACK_MS 60000UL      // enable fallback AP after 60 s without STA
#define SG_STA_BACKOFF_MIN_MS 5000UL
#define SG_STA_BACKOFF_MAX_MS 60000UL
#define SG_HTTP_TIMEOUT_MS 8000
#define SG_PAIRING_CODE_SHOW_MS 60000UL
