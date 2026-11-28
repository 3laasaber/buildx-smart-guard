# Cloud Protocol — Firebase Realtime Database

```
ESP32 ──TLS (verified)──▶ Identity Toolkit (device sign-in) ─▶ ID token (1 h, refreshed)
ESP32 ──TLS (verified)──▶ Realtime Database REST  ?auth=<idToken>
Android / Web ──Firebase SDK──▶ Realtime Database + Auth (+ FCM)
Cloud Functions (Blaze only) ──▶ FCM push, heartbeat expiry, audit
```
No port forwarding, no public IP, no home server. The phone does not need to be on the same network.

## Identities
| Who | Firebase identity | How it is created |
|---|---|---|
| User | email/password account, **email must be verified** to claim/join | app or web sign-up |
| Device | email/password account with uid **`dev_<deviceId>`** | `scripts/provision-device.mjs` (Admin SDK on the owner's PC) |

The Admin credential stays on the owner's PC. The device only holds its own account password (NVS) — it can do
nothing outside the paths granted to `dev_<deviceId>` by `backend/database.rules.json`.

## Database layout
| Path | Writer | Readers | Notes |
|---|---|---|---|
| `deviceRegistry/{id}` | admin script | nobody | marks a genuine device |
| `claims/{id}/{code}: true` | device | nobody | one-time claim code, rotated after removal |
| `claimAttempts/{id}/{uid}` | user (verified, unclaimed device) | nobody | write-only proof used by the claim rule |
| `devices/{id}/meta` | claimer / owner | members, device (owner field) | `{owner,name,location,registeredAt}` |
| `devices/{id}/members/{uid}` | owner / self (claim, invite, leave) | members | `"owner"` \| `"viewer"` |
| `devices/{id}/status` | device | members | `{online, lastHeartbeat(server ts), rssi, fw, uptime, intervalS}` |
| `devices/{id}/telemetry/latest` | device | members | telemetry JSON (below) + `serverTs` |
| `devices/{id}/config/actual` | device | members | applied configuration + `revision`, `updatedAt` |
| `telemetryHistory/{id}/d{0..29}/{push}` | device | members | `{t,sev,f,s,w,tc?,h?}`; bucket = epochDay % 30 → bounded 30-day retention without a server |
| `alerts/{id}/{push}` | device (append-only) | members | edge-triggered events (below) |
| `commands/{id}/{cmdId}` | owner (create) · device (delete) | owner, device | see CONFIGURATION_PROTOCOL.md |
| `acks/{id}/{cmdId}` | device | members | `{status, reason, revision, type, ts}` |
| `rateLimits/{uid}/lastCommand` | user | user | must equal `now`, ≥ 2 s since last |
| `shareInvites/{id}/{code}` | owner | nobody | `{role:"viewer", createdBy, expiresAt ≤ 24 h}` |
| `userDevices/{uid}/{id}` | user (must match membership) | user | index for device lists |
| `users/{uid}`, `fcmTokens/{uid}/{key}`, `notificationPrefs/{uid}` | user | user | |
| `notifications/{uid}/{id}` | Cloud Functions | user (may mark read / delete) | notification history |
| `audit/{id}/{push}` | members (append-only) + Functions | owner | |
| `notifyState/…` | Functions only | nobody | dedupe state |

## Device traffic (all from a separate FreeRTOS task)
* Every `cloudIntervalS` (default 10 s) and **immediately on any severity / sensor-error change**: one multi-path
  `PATCH /.json` writing `devices/{id}/telemetry/latest` and `devices/{id}/status` (server timestamps).
* Every `historyIntervalS` (default 60 s): `POST telemetryHistory/{id}/d{day%30}`; on a new day the reused bucket is
  deleted first.
* Alarm transitions: `POST alerts/{id}` (`smoke_warning|smoke_danger|smoke_critical|water_leak|high_humidity|high_temperature|sensor_error|recovered`).
  Up to 12 events are buffered while offline (bounded queue).
* Every `commandPollS` (default 5 s): `GET commands/{id}` (tiny when empty), then acks + `DELETE` of processed commands.
* Every 5 min: claim state check (uploads or rotates the claim code).
* Failures back off exponentially (2 s → 120 s). Sensor sampling, alarms, TFT, LEDs and buzzer never wait on the network.

## Telemetry JSON (also served locally at `GET http://192.168.4.1/api`)
```json
{"v":2,"deviceId":"sg-a1b2c3d4e5f6","fw":"2.0.0","seq":812,"uptime":3600,"ts":1795000000000,
 "severity":1,"state":"WARNING","flags":6,"warmupRemaining":0,"muted":false,
 "smoke":{"raw":912,"instant":930,"level":1,"suspect":false},
 "water":{"pct":4,"raw":260,"level":0},
 "climate":{"valid":true,"temperature":26.4,"humidity":48.0,"tempLevel":0,"humLevel":0},
 "net":{"wifi":true,"rssi":-61,"ap":false,"cloud":true,"ble":0},
 "serverTs":{".sv":"timestamp"}}
```
Clients treat a document without a valid `severity` as unusable (fail closed) and treat the device as **offline** when
`now − lastHeartbeat > max(3 × intervalS + 30 s, 90 s)` (server-time corrected).

## Notifications
* **With Blaze** (`backend/functions`): `onAlertCreated` fans out to every member — writes `notifications/{uid}/…` and
  sends FCM with channel = `critical|danger|warning|connectivity|recovery`, dedupe per device+type (120 s unless
  escalation), EN/AR text, deep link `buildxsg://device/{id}`, invalid-token cleanup. `heartbeatMonitor` (every
  5 min) marks expired devices offline and sends "Device offline — not confirmed power failure"; `onDeviceOnline`
  sends "Device reconnected".
* **Without Blaze**: no server push exists. The Android app can watch `alerts/` from a foreground service and post
  local notifications explicitly labelled "In-app cloud monitoring (not a server push)". The notification history
  page is only filled by the Functions backend.
* Delivery is never guaranteed (internet outages, force-stop, Doze/OEM restrictions).

## Cost notes (Spark/free tier friendly)
Latest every 10 s ≈ 8 640 small writes/day; history every 60 s ≈ 1 440/day (~200 KB/day/device, 30-day cap ≈ 6 MB);
command polling every 5 s downloads ~4 bytes when idle. No paid service is used unless you deploy Functions.
