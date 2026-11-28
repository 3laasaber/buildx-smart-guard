# Test Report — 28 Nov 2026

Three separate categories, never mixed:

* **A. Automated tests actually executed** in the build sandbox (results below are real).
* **B. Tests written but NOT executed here** — they need tools the sandbox could not download (network policy blocked
  Google Maven, Maven Central, Espressif/PlatformIO servers and Google Cloud Storage).
* **C. Physical hardware tests** — none were performed by me. Earlier facts supplied by the team (BLE discovery with an
  iPhone/nRF Connect at ≈ −63 dBm; MQ-2 ≈ 665 RAW clean air, ≈ 2571 RAW with smoke) are quoted as *your* measurements.

## A. Executed automated tests
| Suite | Command | Result |
|---|---|---|
| Firmware portable logic (C++, g++ 13) | `cd firmware/tests && g++ -std=c++17 -Wall -Wextra -I../BuildX_Smart_Guard test_logic.cpp -o t && ./t` | **130 checks passed, 0 failed** (27 test cases) |
| Android/Kotlin core (JVM, Kotlin 2.0.21 + JUnit 4.13.2) | `android/tools/run-core-tests.sh` | **76 tests passed** |
| Cloud Functions logic (Node 22, TypeScript 5) | `cd backend/functions && npm test` | **8 tests passed**; `tsc` build of all functions OK |
| Web protocol logic (Vitest 2) | `cd web && npm test` | **11 tests passed** |
| Web production build | `cd web && npm run build` | **OK** (`tsc -b` strict + Vite) |
| Rules tests compile | `cd backend/tests && npx tsc` | **compiles** (execution needs emulator — see B) |
| Security rules JSON | `python -c json.load` | valid JSON |
| Android string resources | script check | 464 keys present in EN and AR, placeholder sets identical, XML valid |

### Coverage of the required areas (A)
| Requirement | Where |
|---|---|
| Sensor filtering | firmware: `movingAverage`, `spikeFilterRejectsSingleSpike`, `waterPercentMapping` |
| Alarm state transitions & hysteresis | firmware: `smokeEscalatesImmediatelyRecoversWithHysteresis` (recovery < 800 for 5 s), `waterHysteresis`, `humidityAndTemperatureWarnings`, `highestSeverityWins`, `smokeSilentDuringWarmupOthersActive` |
| Buzzer patterns / LEDs | firmware: `buzzerPatterns` (150 ms / 3 s, 250/250, 900/100 duty cycles), `ledStates`, `patternClockRestartsOnChange` |
| Mute rules | firmware `muteOnlyAtWarningAndCancelledOnEscalation`, `muteExpires`; Kotlin `muteOnlyAllowedAtWarningLevel`, `writeSuccessIsNotConfirmation` |
| Configuration validation / atomic apply | firmware `applyUpdatesIsAtomic`, `rangesAreEnforced`, `calibrationFieldsRequireLocalAuth`; Kotlin `configValidationMirrorsFirmware`; web `validates like the firmware` |
| Command acknowledgment / duplicate / expired / replay / rate limit | firmware `commandValidAndDuplicate`, `commandExpiryAndClock`, `commandReplayWrongDeviceRateLimit`; Kotlin `trackerNeverAppliedWithoutAck`, `trackerOfflineTimeoutRejectFailed`; web `status needs a device ack` |
| BLE packet parsing / invalid packets / little-endian / negative temperature | Kotlin `TelemetryParserTest` (16 tests); firmware `packetEncodingLittleEndian` |
| BLE framing | firmware `reassembler*`; Kotlin `framingRoundTrip`, `framingMatchesFirmwareLayout` |
| Stale telemetry / never-safe-when-disconnected | Kotlin `DeviceStatusTest` (10 tests); web `offline, stale, warmup, sensor error never show NORMAL` |
| Reconnection | Kotlin `backoffGrowsAndCaps`, `backoffJitterStaysWithinBounds`, `reconnectPolicy`, sequence/restart tests |
| Notification processing | Functions: dedupe/escalation, preferences, channel mapping, EN/AR text, offline wording, heartbeat expiry; Kotlin `AlertEngine` tests (rising edge, chatter, re-arm, escalation, connection lost once) |
| Database functionality (pure parts) | CSV export (Arabic locale), stats, history mapping, cloud snapshot → telemetry |

## B. Written but not executed here
| Suite | Why not run | How to run |
|---|---|---|
| **ESP32 firmware compilation** | Espressif / PlatformIO download hosts blocked | Arduino IDE or `pio run` (BUILD_INSTRUCTIONS.md). Expect possible small fixes in NimBLE 2.x callback signatures / DHTesp on core 3.x — the Arduino-specific modules have never been compiled. |
| **Android Gradle build + APK** | Google Maven / Maven Central blocked | `./gradlew assembleDebug` — **no APK was produced in this session**. The Android-specific Kotlin was only parse-checked; type-level compile errors are possible on first build. |
| Android instrumented tests (Room DAO ×3, Compose UI ×3) | no Android SDK/emulator | `./gradlew connectedDebugAndroidTest` |
| Firebase Security Rules (21 tests: ownership, claiming, device scope, commands, rate limit, invites, transfer) | Emulator JAR download blocked | `cd backend/tests && npm install && npm run test:emulator` |
| Configuration persistence on NVS, memory stability, offline operation, reconnection on real radios | need hardware | Hardware acceptance checklist |

## C. Physical hardware tests
**None performed in this session.** Use `docs/HARDWARE_ACCEPTANCE_CHECKLIST.md` and record real results there.

## Screenshots
`assets/screenshots/` contains real headless-Chrome captures of the **web dashboard Demo Mode** (English, Arabic RTL,
danger/critical, history). They show simulated data and are labelled as such. **No Android screenshots exist** — the
APK could not be built here; capture them from Android Studio after the first build.
