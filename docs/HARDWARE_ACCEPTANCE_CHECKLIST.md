# Hardware Acceptance Checklist (record REAL results only)

Tester: ________  Date: ________  Firmware: 2.0.0  App: ________  Device ID: ________

| # | Step | Expected | Result (pass/fail + notes) |
|---|---|---|---|
| 1 | Flash firmware | Boots, splash, then dashboard; serial shows `[SYS] BuildX Smart Guard fw 2.0.0 — device id …` | |
| 2 | Verify sensors on TFT + USB serial | Smoke RAW ≈ baseline, water %, T/H; WARMUP countdown 120 s; green LED after warmup | |
| 2a | Smoke test (safely, e.g. extinguished match in ventilated area) | WARNING ≥ 850 (yellow, 150 ms beep / 3 s) → DANGER ≥ 1100 (red, 250/250) → CRITICAL ≥ 2000 (flashing red, 900/100); clears only after < 800 for 5 s | |
| 2b | Water test (wet probe) | water % rises; 30/70/90 % levels | |
| 2c | Unplug DHT11 | SENSOR ERROR within ~6 s; humidity/temp show "--" | |
| 3 | Android → Add device → scan | Device listed with RSSI | |
| 3a | Pair | Android asks for code; TFT shows 6 digits; pairing succeeds only with that code | |
| 4 | Configure home Wi-Fi via app | Device reports `connected` with IP; footer shows IP | |
| 4a | Provisioning done earlier (`SGPROV`) | `[CLOUD] device authenticated` in serial | |
| 5 | Cloud connected | TFT "C" indicator green; serial `claim code registered` | |
| 5a | Claim in app (verified email) | Wizard reaches "All set"; device appears in Home | |
| 6 | Phone on **mobile data** (Wi-Fi off) | Device online in app/web | |
| 7 | Remote live telemetry | Values update every ~10 s (immediately on alarm change) | |
| 8 | Change a setting remotely (e.g. warnBeepPeriodMs 3000→5000) | Status pending → applied; `config/actual` rev+1 | |
| 8a | Send invalid setting via rules-bypassing attempt (e.g. web devtools) | Rejected by rules or device (`out_of_range`) | |
| 9 | Device acknowledges and persists | Serial `[CFG] saved configuration rev N`; ack in app | |
| 10 | Safe, labelled test alarm (water probe or `buzzer_test` when NORMAL) | Alert event in `alerts/` | |
| 11 | Push notification (Blaze only) | Notification on locked phone with channel per severity; otherwise in-app monitoring notice labelled "not a server push" | |
| 12 | Disconnect home internet | TFT/LEDs/buzzer keep working; cloud indicator red/grey; app shows DISCONNECTED (never NORMAL) after heartbeat expiry | |
| 13 | Reconnect internet | Cloud resumes; buffered alert events uploaded; "Device reconnected" (Blaze) | |
| 14 | Restart ESP32 (power switch) | Config revision unchanged; Wi-Fi rejoins; warmup restarts; app detects restart | |
| 15 | Local Wi-Fi mode (no internet) | AP "BuildX-SmartGuard" with password from TFT; app/browser `http://192.168.4.1` shows live data | |
| 16 | Mute rules | Mute accepted only at WARNING, auto-ends after 30 s, refused at DANGER/CRITICAL | |
| 17 | 24 h soak | `[SYS] heap free … min …` stable; no resets (check uptime) | |

Notes / measured values (BLE RSSI, smoke baseline after burn-in, etc.):

____________________________________________________________________________
