# BuildX Smart Guard

Smart environmental monitoring for smoke/combustible-gas readings, water leaks, temperature and humidity —
ESP32-C3 device with local TFT/LED/buzzer alarms, plus Android app and web dashboard over **Cloud (Firebase),
local Wi-Fi and Bluetooth LE**.

Developed by **BuildX HUE — Horus University, Egypt** · https://buildxhue.com

> **Educational prototype.** Not a certified fire alarm, gas detector or life-safety system, and not a replacement
> for certified safety equipment. Smoke values are raw ADC readings, not gas concentrations.

![Web dashboard demo](assets/screenshots/demo-desktop-en.png)

## What's in the repository
| Path | Contents |
|---|---|
| `firmware/` | ESP32-C3 Arduino firmware (`BuildX_Smart_Guard/`), PlatformIO config, host unit tests (`tests/`) |
| `android/` | Android Studio project (Kotlin, Jetpack Compose, Material 3, MVVM, Room, DataStore, Firebase, native BLE) |
| `backend/` | `database.rules.json`, Cloud Functions (`functions/`), Emulator rules tests (`tests/`) |
| `web/` | React + TypeScript + Vite + Tailwind dashboard |
| `scripts/` | `make-root-ca.sh`, `provision-device.mjs` |
| `docs/` | protocols, security, tests, build, Firebase and hardware guides, wiring diagram, acceptance checklist |
| `assets/screenshots/` | real headless-browser captures of the web Demo Mode |
| `firebase.json` | Database rules, Functions, Hosting, Emulators |

## Architecture
```
 Sensors ─▶ ESP32-C3 ─┬─ TFT · LEDs · buzzer        (always local, never waits on network)
                      ├─ BLE GATT (LESC passkey on TFT) ─────────▶ Android (setup, calibration, local monitoring)
                      ├─ Wi-Fi AP 192.168.4.1 + local web/API ───▶ Android / browser (offline)
                      └─ Wi-Fi STA ─TLS─▶ Firebase Auth + Realtime DB ◀─▶ Android app · Web dashboard
                                                  │
                                    Cloud Functions (Blaze, optional) ─▶ FCM push, heartbeat expiry, audit
```

## Status — honest summary
| Component | State |
|---|---|
| Firmware logic (alarms, hysteresis, filters, buzzer/LED patterns, config validation, command guard, framing) | implemented, **130 host checks pass** |
| Firmware Arduino modules (sensors, TFT, NimBLE, Wi-Fi, local web, Firebase REST, NVS) | implemented, **not yet compiled** (toolchain unreachable in the build sandbox) |
| Firebase rules + Functions | implemented; Functions **8 tests pass + tsc OK**; 21 rules tests written, need the emulator |
| Android app | implemented (all screens, EN/AR, RTL); Kotlin core **76 tests pass**; **APK not built here** (Google Maven unreachable) — build with `./gradlew assembleDebug` |
| Web dashboard | implemented; **production build OK, 11 tests pass** |
| Hardware end-to-end | **not tested by me** — use `docs/HARDWARE_ACCEPTANCE_CHECKLIST.md` |

Details: [`docs/TEST_REPORT.md`](docs/TEST_REPORT.md).

## Quick start
1. [`docs/FIREBASE_SETUP.md`](docs/FIREBASE_SETUP.md) — create the project, deploy rules.
2. [`docs/BUILD_INSTRUCTIONS.md`](docs/BUILD_INSTRUCTIONS.md) — flash firmware, provision the device, build the APK and web.
3. Android app → **Add device** (Bluetooth pairing with the code on the TFT → Wi-Fi → claim → verify telemetry).

## Documentation
[BLE protocol](docs/BLE_PROTOCOL.md) · [Cloud protocol](docs/CLOUD_PROTOCOL.md) · [Configuration protocol](docs/CONFIGURATION_PROTOCOL.md) ·
[Security report](docs/SECURITY_REPORT.md) · [Test report](docs/TEST_REPORT.md) · [Build](docs/BUILD_INSTRUCTIONS.md) ·
[Firebase setup](docs/FIREBASE_SETUP.md) · [Hardware setup & wiring](docs/HARDWARE_SETUP.md) · [Acceptance checklist](docs/HARDWARE_ACCEPTANCE_CHECKLIST.md)

## Key behaviours
* Severities NORMAL / WARNING / DANGER / CRITICAL plus WARMUP, SENSOR ERROR, CONNECTIVITY LOST; the highest active
  severity wins. Smoke 850/1100/2000 RAW, recovery below 800 RAW for 5 s; water 30/70/90 %; humidity 75 % and
  temperature 40 °C warnings (configurable within device-enforced limits).
* 120 s startup warmup keeps smoke alarms silent while water/climate alarms stay active (this is not the MQ-2's
  24–48 h burn-in for new sensors).
* Only WARNING can be muted (default 30 s). Danger and critical can never be muted or disabled — locally or remotely.
* Every client shows a disconnected or stale device as DISCONNECTED/STALE, never as safe.
* Remote changes are expiring, de-duplicated, rate-limited, revision-checked commands that are shown as applied only
  after the device acknowledges them.
* No router port forwarding, no hard-coded Wi-Fi credentials, no admin keys in clients, TLS always verified.
* Notifications depend on connectivity, OS permissions and background limits; delivery is never guaranteed.

## Branding
The shield-and-X icon is a **project-specific mark**, not the official BuildX HUE or Horus University logo.

## Contributing

New to the project? See [CONTRIBUTING.md](CONTRIBUTING.md) for first contribution ideas, local checks, safe testing and collaboration guidelines.
