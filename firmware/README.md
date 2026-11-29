# BuildX Smart Guard — ESP32-C3 firmware (v2.0.0)

Educational environmental-monitoring prototype. **Not** a certified fire alarm, gas detector or life-safety device.

## Build status — read this first
This firmware was written without access to the ESP32 toolchain (the build sandbox could not reach
Espressif/PlatformIO download servers). The portable logic in `sg_logic.h` **is** compiled and unit tested
on a PC (`tests/`, 130 checks). The Arduino-specific modules have **not yet been compiled**; expect to fix
small API mismatches on the first build (most likely spots: NimBLE-Arduino 2.x callback signatures,
DHTesp on core 3.x). See `../docs/TEST_REPORT.md`.

## Toolchain
* Arduino IDE 2.3.x with **esp32 by Espressif Systems 3.x (3.1 or later; not 4.x)** (Boards Manager), or PlatformIO with the
  `pioarduino` platform (`platformio.ini` included).
* Board: **ESP32C3 Dev Module** · USB CDC On Boot: **Enabled** · Flash: 4 MB ·
  Partition Scheme: **Huge APP (3MB No OTA/1MB SPIFFS)**.
* Libraries (Library Manager):
  | Library | Version |
  |---|---|
  | Adafruit GFX Library | 1.11.x |
  | Adafruit ST7735 and ST7789 Library | 1.10.x |
  | DHT sensor library for ESPx (DHTesp, beegee-tokyo) | 1.19 |
  | NimBLE-Arduino (h2zero) | 2.1.x or later 2.x |
  | ArduinoJson (bblanchon) | 7.2.x or later 7.x |
  WiFi, WiFiClientSecure, WebServer, HTTPClient, Preferences ship with the core.

Serial output uses `HWCDC USBSerial` at 115200 baud (the method verified on this board). `Serial.begin()`
is never called, so UART0 does not fight the LEDs on GPIO 20/21.

## Files
| File | Purpose |
|---|---|
| `BuildX_Smart_Guard.ino` | setup/loop, command execution, calibration, USB console |
| `sg_logic.h` | portable alarm/filter/config/command logic (unit tested) |
| `sg_io.h` | non-blocking sensor sampling, buzzer + LEDs |
| `sg_display.h` | ST7735 UI with partial redraw |
| `sg_ble.h` | NimBLE GATT server, LE Secure Connections passkey pairing, provisioning |
| `sg_wifi.h` | STA with backoff, fallback AP (192.168.4.1), local web server |
| `sg_cloud.h` | Firebase Auth + RTDB REST over verified TLS (separate FreeRTOS task) |
| `sg_storage.h` | NVS persistence with CRC, atomic blob writes |
| `sg_json.h` | telemetry/config JSON, command parsing |
| `sg_dashboard.h` | offline local web dashboard |
| `root_ca.h` | placeholder — generate with `scripts/make-root-ca.sh` |

## First run
1. Generate `root_ca.h`: `./scripts/make-root-ca.sh` (cloud stays disabled without it — by design).
2. Flash. Open the serial monitor at 115200; note the **device ID**.
3. Run `scripts/provision-device.mjs` (see `docs/FIREBASE_SETUP.md`) and paste the printed `SGPROV {...}` line
   into the serial monitor. Credentials are stored in NVS and never printed.
4. Use the Android app → Add device: BLE pairing (enter the 6-digit code shown on the TFT), choose Wi-Fi,
   claim the device to your account.

USB console commands: `id`, `status`, `config`, `SGPROV {json}`, `SGBLE CLEARBONDS`, `SGWIPE CONFIRM`.

## Host tests
```
cd tests && g++ -std=c++17 -Wall -Wextra -I../BuildX_Smart_Guard test_logic.cpp -o test_logic && ./test_logic
```
