# Hardware Setup

![Wiring diagram](wiring-diagram.png)  (vector: `wiring-diagram.svg`)

| Component | ESP32-C3 GPIO | Notes |
|---|---|---|
| MQ-2 AO | 0 | via 10 kΩ / 10 kΩ divider to GND; MQ-2 VCC = 5 V |
| Water sensor AO | 1 | sensor VCC = 3.3 V so AO ≤ 3.3 V |
| DHT11 data | 3 | 10 kΩ pull-up to 3.3 V (many modules include it) |
| Buzzer (active) | 4 | NPN low-side driver, 1 kΩ base resistor, buzzer on 5 V |
| TFT DC / SCK / SDA / CS | 5 / 6 / 7 / 10 | ST7735 160×128, rotation 3; RST tied high (−1) |
| Red LED | 8 | **active LOW**: 3V3 → resistor → LED → GPIO 8 (keeps the strapping pin high at boot) |
| Green LED | 20 | active HIGH |
| Yellow LED | 21 | active HIGH |

Pin assignments are unchanged from the verified prototype. GPIO 20/21 are UART0 pins: the firmware never calls
`Serial.begin()`; diagnostics use `HWCDC USBSerial` (USB). GPIO 8 is driven HIGH before becoming an output so the boot
strap level is preserved.

Board settings, libraries and first-run provisioning: see `firmware/README.md`.

## Sensor notes
* **MQ-2**: readings are raw ADC (12-bit) through a ½ divider, never ppm. The firmware's 120 s **startup warmup** only
  lets the heater stabilise after power-on. A brand-new MQ-2 needs the manufacturer's **24–48 h initial burn-in**
  before readings are meaningful — that is a separate, one-time step. Measured by the team: ≈ 665 RAW clean air,
  ≈ 2571 RAW with smoke. A sustained reading < 50 after warmup is flagged as "smoke sensor suspect" (likely
  disconnected); other faults cannot be detected without extra hardware.
* **Water sensor**: dry/wet calibration over authenticated BLE. A disconnected analog water sensor reads like "dry" and
  cannot be detected.
* **DHT11**: 0–50 °C, 20–90 %RH, ≥ 1 s between reads (default 2 s). Read failures/implausible values → SENSOR ERROR;
  humidity and temperature alarms are suspended while invalid.
* **Display**: if colours or a 1–2 px offset look wrong, change `TFT_INIT_TAB` to `INITR_GREENTAB` in `sg_config.h`.
