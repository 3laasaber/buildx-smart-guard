# Firmware configuration

Nothing secret is compiled into the firmware.

| What | Where it comes from |
|---|---|
| Device ID | Derived from the ESP32-C3 eFuse MAC (`sg-xxxxxxxxxxxx`), printed on USB serial and the TFT |
| Claim code, setup AP password | Generated randomly on first boot, stored in NVS |
| Home Wi-Fi SSID/password | Sent by the Android app over authenticated BLE (LE Secure Connections, passkey on TFT) |
| Firebase API key / DB URL / device account | Pasted once over USB serial as an `SGPROV {...}` line produced by `scripts/provision-device.mjs` |
| Root CA bundle | `scripts/make-root-ca.sh` writes `BuildX_Smart_Guard/root_ca.h` |
| Alarm thresholds etc. | Defaults in `sg_logic.h`; changed by validated remote/BLE commands and saved to NVS |

Hardware options (`sg_config.h`): `TFT_INIT_TAB` (BLACKTAB/GREENTAB), `BUZZER_ACTIVE_HIGH`.
