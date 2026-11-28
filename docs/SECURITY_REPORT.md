# Security Report — BuildX Smart Guard 2.0

Scope: ESP32-C3 firmware, Firebase backend (rules + functions), Android app, web dashboard. Educational prototype.

## Implemented controls
| Area | Control |
|---|---|
| Transport (cloud) | TLS with certificate **verification** against Google Trust Services roots (`root_ca.h`). If no CA is configured the firmware refuses to connect — there is no insecure fallback. Android/web use the Firebase SDKs (system TLS). `network_security_config.xml` blocks cleartext except `192.168.4.1` (device AP). |
| Device identity | ID derived from eFuse MAC; dedicated Firebase Auth account per device (uid `dev_<id>`, random 32-char password) created by the owner's local Admin script. No Admin/service-account key in firmware, app or web. |
| Database authorization | `backend/database.rules.json`: default deny; device can write only its own status/telemetry/config/alerts/history/acks/claims and delete its own commands; users can read only devices they are members of; only owners create commands, manage members, rename or remove devices. Tested by 21 emulator tests (`backend/tests`, not executed here). |
| Claiming | One-time 100-bit claim code generated on the device, uploaded write-only to `claims/`, delivered to the phone only over the MITM-authenticated BLE link. The claim write must reference a matching code through a write-only `claimAttempts` path; requires verified email; only possible while the device has no owner. The device rotates its code after removal. Users cannot claim arbitrary devices. |
| Sharing | Owner-created invites (≥ 10 chars, ≤ 24 h expiry), viewer role is read-only; ownership transfer only to an existing member. |
| BLE | LE Secure Connections, MITM, bonding; random per-attempt passkey shown on the TFT (proof of physical presence). Wi-Fi credentials, config writes, calibration and claim info only over authenticated links; responses sent only to the requesting connection. |
| Commands | Expiry ≤ 10 min, duplicate-ID ring + created-at high-water mark persisted in NVS (replay protection), clock-skew check, NTP required for cloud commands, 20/min device rate limit + 1 per 2 s per user (rules), schema + type allow-list in rules, revision check, atomic apply, validated ranges, audit log (client + trusted Functions entry). |
| Safety invariants | Danger/critical can't be muted or disabled; tests refused during alarms; calibration never auto-adopts hazardous readings; disconnected/stale devices are never shown as safe in any client. |
| Secrets hygiene | `.gitignore` excludes service accounts, `google-services.json`, `.env.local`, keystores, `keystore.properties`. Firmware never prints passwords, tokens, claim codes or Wi-Fi passwords. Release signing reads from untracked properties or env vars. Android backups disabled. |
| Web | Firebase config via env vars (public identifiers, protected by rules); security headers in `firebase.json` hosting. |

## Known limitations (be honest about these)
1. **NVS is not encrypted** by default. Anyone with physical access and a USB cable can dump flash and read the device
   password, Wi-Fi password and BLE bond keys. Mitigation for production: enable Flash Encryption + NVS Encryption +
   Secure Boot V2 (irreversible eFuse steps — not done for the prototype).
2. **Local unauthenticated surface**: BLE telemetry, the 1-byte legacy mute, and the local HTTP API (`/api`, `/config`
   read-only, `POST /mute`) on the device AP/LAN are unauthenticated. Impact is limited to reading readings and muting a
   *warning* for ≤ 5 minutes; danger/critical cannot be muted. The AP uses a unique per-device WPA2 password shown on the TFT.
3. **Cloud command authenticity relies on Firebase rules**, not end-to-end signatures. A compromised owner account can
   change thresholds within the safe ranges. Future: sign commands with a per-device key exchanged during BLE pairing.
4. **Passkey shown on screen**: anyone who can see the device screen can pair while it is advertising. Bonded peers
   persist until `SGBLE CLEARBONDS`.
5. **Root CA lifetime**: GTS roots are long-lived, but if Google changes PKI the firmware needs a rebuilt `root_ca.h`.
6. Device email/password sign-in uses the public Web API key (normal for Firebase). Abuse protection relies on Firebase
   Auth quotas; consider App Check for the apps.
7. No OTA update mechanism (partition scheme without OTA) — firmware fixes need USB flashing.
8. The in-app cloud monitoring fallback and all push delivery are best effort; this is not an emergency system.

## Things deliberately not done
No router port forwarding, no public database access, no disabled TLS verification, no hard-coded Wi-Fi credentials,
no universal production password, no billing enabled.
