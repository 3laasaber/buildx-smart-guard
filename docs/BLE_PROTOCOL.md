# BLE Protocol — BuildX Smart Guard (protocol v2, firmware 2.0.0)

Device name: **`BuildX-SmartGuard`** · Custom 128-bit service, all UUIDs `b7a1000X-6e3a-4df2-a891-2d7701b00001`.

| UUID suffix | Characteristic | Properties | Security | Payload |
|---|---|---|---|---|
| `0001` | **Service** | — | — | — |
| `0002` | Telemetry | READ, NOTIFY (~1 Hz) | open | 20-byte binary packet (below) |
| `0003` | Legacy command | WRITE (with response) | open | 1 byte: `0x00` unmute, `0x01` request warning mute |
| `0004` | Device information | READ | open | JSON `{"id","fw","proto","model","hw","cloudProvisioned"}` |
| `0005` | Configuration read | READ (long read) | **encrypted + MITM** | JSON: current config incl. `revision` |
| `0006` | Configuration write / commands | WRITE | **encrypted + MITM** | framed JSON command (see CONFIGURATION_PROTOCOL.md) |
| `0007` | Command acknowledgment | NOTIFY, READ | **encrypted + MITM** | framed JSON ack |
| `0008` | Wi-Fi provisioning | WRITE, NOTIFY | **encrypted + MITM** | framed JSON (below) |
| `0009` | Connection status | READ, NOTIFY | open | 8 bytes (below) |

Telemetry/connection status stay readable without pairing so a nearby phone can always see the alarm state
(this also keeps compatibility with the earlier nRF Connect / iPhone test of `0002`/`0003`).

## Security: LE Secure Connections with passkey on the TFT
* `NimBLEDevice::setSecurityAuth(bond=true, mitm=true, sc=true)`, IO capability **DisplayOnly**.
* On the first access to an authenticated characteristic Android shows its pairing dialog; the firmware generates a
  **random 6-digit passkey per pairing attempt** and shows it full-screen on the TFT. Typing it proves physical
  presence and yields an encrypted, MITM-protected, bonded link (AES-CCM, ECDH P-256 key agreement in the controller).
* The firmware additionally checks `isEncrypted() && isAuthenticated()` in every sensitive write callback and sends
  sensitive responses (claim code, AP password, Wi-Fi status) **only to the requesting, authenticated connection**.
* Bonds are stored in NVS; `SGBLE CLEARBONDS` over USB serial removes them.

## Telemetry packet (20 bytes, little-endian)
| Offset | Type | Field |
|---|---|---|
| 0 | uint8 | protocol version (2; app also accepts 1) |
| 1 | uint8 | status flags |
| 2 | uint8 | overall severity 0 NORMAL · 1 WARNING · 2 DANGER · 3 CRITICAL |
| 3 | uint8 | water % (0–100) |
| 4–5 | uint16 | smoke ADC raw (filtered, 0–4095) — **not ppm** |
| 6–7 | uint16 | water ADC raw (filtered) |
| 8–9 | int16 | temperature × 100 (°C); `0x8000` = invalid |
| 10–11 | uint16 | humidity × 100 (%RH); `0xFFFF` = invalid |
| 12–15 | uint32 | uptime seconds |
| 16–17 | uint16 | sequence number (wraps) |
| 18–19 | uint16 | MQ-2 warmup seconds remaining |

Flags: bit0 MQ-2 warming up · bit1 DHT valid · bit2 smoke warning · bit3 smoke alarm (≥ danger) · bit4 water alarm ·
bit5 humidity alarm · bit6 buzzer muted · bit7 **v2: temperature warning** (v1: Wi-Fi AP ready).

Client rules (implemented in `android/.../core`): reject wrong length/version/severity; out-of-range fields become
"unavailable" (never 0); duplicates (same seq) do **not** refresh freshness; gaps are counted as missed packets; an
uptime decrease marks a device restart; > 3.5 s without a new packet = STALE; NORMAL is shown only for fresh data,
severity 0, warmup finished and valid sensors.

## Framing (characteristics 0006, 0007, 0008)
Each write/notification is one chunk: `byte0` message id, `byte1` = `0x80` if last chunk | chunk index (0–127),
then payload. Max message 1024 bytes. The app requests MTU 247 (firmware `setMTU(247)`), so most messages fit in one
chunk; 20-byte chunks still work at the default MTU. Out-of-order or interleaved chunks reset the reassembler.

## Wi-Fi provisioning messages (0008)
App → device: `{"op":"scan"}` · `{"op":"set","ssid":"…","pass":"…"}` (8–64 chars or empty for open) · `{"op":"forget"}` · `{"op":"claim_info"}`
Device → app: `{"op":"scan","networks":[{"ssid","rssi","secure"}]}` · `{"op":"status","state":"connecting|connected|failed|invalid","ip","rssi"}` ·
`{"op":"claim_info","deviceId","fw","cloudProvisioned","claimRegistered","claimCode","apPass"}`.
Wi-Fi passwords and claim codes are never logged by the firmware or the app.

## Connection status (0009, 8 bytes)
`[0]` Wi-Fi state (0 not configured, 1 connecting, 2 connected, 3 disconnected) · `[1]` RSSI (int8) · `[2]` cloud state
(0 off, 1 not provisioned, 2 no root CA, 3 wait Wi-Fi, 4 wait time, 5 authenticating, 6 online, 7 error) · `[3]` AP active ·
`[4]` time synced · `[5]` cloud provisioned · `[6]` any BLE client authenticated · `[7]` bit0 DHT fault, bit1 smoke suspect.

## Legacy one-byte command (0003)
`0x01` requests a warning-level mute (firmware accepts only when overall severity is WARNING; lasts `muteSeconds`,
default 30 s; cancelled immediately if severity changes). `0x00` unmutes. A successful write is **not** confirmation —
clients wait for flag bit6 in telemetry.

## Known limitations
* Telemetry and the legacy mute byte are readable/writable without pairing (deliberate: safety visibility; mute can
  only silence a warning for ≤ 5 min and never danger/critical).
* Passkey entry protects against MITM during pairing; NVS (bond keys, credentials) is not encrypted unless flash/NVS
  encryption is enabled — see SECURITY_REPORT.md.
