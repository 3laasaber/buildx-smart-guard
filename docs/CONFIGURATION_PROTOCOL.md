# Configuration & Remote Command Protocol

The same JSON command format is used over the cloud (`commands/{deviceId}/{cmdId}`) and over authenticated BLE
(characteristic `0006`, framed). The device is the authority: it validates, applies atomically, persists, acknowledges
and reports the actual configuration.

## Command
```json
{"id":"c7kq2m9x4tz8hb3d","deviceId":"sg-a1b2c3d4e5f6","type":"config_set",
 "createdAt":1795000000000,"expiresAt":1795000120000,"baseRevision":7,"by":"<uid>",
 "payload":{"smokeWarn":900,"smokeRecover":850}}
```
| Type | Payload | Where allowed |
|---|---|---|
| `config_set` | integer fields (below) | cloud (owner) or BLE |
| `config_defaults` | — | cloud or BLE (keeps calibration + AP mode) |
| `mute` / `unmute` | — | cloud or BLE (mute only at WARNING level) |
| `led_test` / `buzzer_test` | — | cloud or BLE; **refused while any alarm is active** |
| `calibrate` | `{"step":"water_dry|water_wet|smoke_baseline","confirm":true}` | **BLE only** (authenticated nearby) |
| `wifi_forget` | — | **BLE only** |

## Device processing order
1. **Authorization** — cloud: only the owner can create commands (database rules) and only the device reads them;
   BLE: encrypted + MITM-authenticated bond.
2. **Validation** (`sg::CommandGuard`, unit tested): id 8–23 chars · `deviceId` matches · lifetime ≤ 10 min ·
   not expired · not created > 5 min in the future · **not a duplicate** (ring of last 16 ids, persisted in NVS) ·
   **not a replay** (created > 60 s before the newest processed command) · ≤ 20 commands/min · cloud commands require a
   synced clock (NTP), so commands are never executed after expiry when a device reconnects.
3. **Revision check** — `config_set` with `baseRevision` ≠ current → `revision_conflict` (prevents lost updates).
4. **Atomic apply** — all fields are applied to a copy; every field range and cross-field rule is checked; only then
   does the copy replace the live config with `revision+1` (`sg::applyUpdates`).
5. **Persist** — one NVS blob with CRC. If the write fails the previous config stays active (`persist_failed`).
6. **Acknowledge** — `acks/{id}/{cmdId}` `{status: applied|rejected|pending, reason, revision}` (or BLE notify on `0007`).
7. **Report** — `devices/{id}/config/actual` is rewritten with the real values.
Processed cloud commands are deleted by the device; duplicates are re-acknowledged only by cleanup, never re-run.

Clients show **pending → applied / rejected / offline / timeout** and never show a change as successful before the ack.

## Fields and device-enforced limits
| Field | Default | Range | Notes |
|---|---|---|---|
| smokeWarn / smokeDanger / smokeCritical | 850 / 1100 / 2000 | 400–1500 / 500–2500 / 600–3200 | must increase by ≥ 50 |
| smokeRecover | 800 | 300–1450 | < smokeWarn and ≥ smokeWarn − 400 |
| recoveryMs | 5000 | 2000–30000 | time below recovery threshold before stepping down |
| waterWarn / waterDanger / waterCritical | 30 / 70 / 90 % | 10–60 / 30–85 / 50–98 | must increase by ≥ 5 |
| waterHyst | 5 % | 2–15 | |
| humidityAlarm / humidityHyst | 75 / 5 % | 50–90 / 2–10 | DHT11 range 20–90 %RH; WARNING level |
| tempWarn / tempHyst | 40 / 2 °C | 25–50 / 1–5 | DHT11 range 0–50 °C; WARNING level |
| warnBeepPeriodMs | 3000 | 1000–10000 | WARNING = 150 ms beep every period |
| muteSeconds | 30 | 10–300 | warning mute duration |
| smokeSampleMs / waterSampleMs / dhtSampleMs | 200 / 250 / 2000 | 100–1000 / 100–1000 / 1000–10000 | |
| cloudIntervalS / historyIntervalS / commandPollS | 10 / 60 / 5 | 5–60 / 30–3600 / 3–30 | |
| waterDryRaw / waterWetRaw | 150 / 2600 | 0–3500 / 300–4095 | **local only**, wet ≥ dry + 300 |
| smokeBaselineRaw | 665 | 0–1500 | **local only**, informational — never shifts thresholds |
| apAlwaysOn | 0 | 0–1 | **local only** |

There is **no field that disables danger/critical alarms**, and danger/critical buzzer patterns ignore mute.
Display brightness is not offered: the ST7735 backlight is not on a GPIO in this hardware.

## Calibration safeguards
Calibration needs an authenticated BLE link and `confirm:true` (the app shows a confirmation dialog). The device samples
for 3 s and rejects a smoke baseline during warmup, during any alarm, or when the reading is not plausibly clean air
(≥ smokeWarn − 100 or < 100). Water calibration must keep a ≥ 300 RAW span. Nothing is adopted silently.
