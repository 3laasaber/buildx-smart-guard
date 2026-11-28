# Firebase Setup

Never share or commit: service-account JSON, `google-services.json`, `.env.local`, device passwords (`SGPROV` lines).
The Web API key / project id are identifiers, not secrets — access is enforced by Auth + rules.

1. **Create project** at https://console.firebase.google.com → *Add project* (Google Analytics optional/off).
2. **Authentication** → *Get started* → enable **Email/Password**. (Templates → set the sender name for verification and
   password-reset emails.)
3. **Realtime Database** → *Create database* → location **europe-west1 (Belgium)** (closest to Egypt) → start in
   **locked mode**. Copy the database URL (`https://<project>-default-rtdb.europe-west1.firebasedatabase.app`).
4. **Deploy rules**: `cp .firebaserc.example .firebaserc` (set project id) → `firebase login` → `firebase deploy --only database`.
5. **Apps**
   * Android: *Add app* → package `com.buildxhue.smartguard` (+ `.debug`) → download `google-services.json` → `android/app/`.
     Re-download it after creating the database so it contains `firebase_url`.
   * Web: *Add app* → Web → copy the config into `web/.env.local` (see `.env.example`).
6. **Cloud Messaging**: nothing to configure for Android; FCM tokens are stored by the app under `fcmTokens/{uid}`.
7. **Device accounts**: one per device with `scripts/provision-device.mjs` (uses your service account locally).
8. **Optional — Blaze + Functions** (needed only for real server push and heartbeat-expiry notifications): upgrade to
   Blaze, set a budget alert (e.g. $1), then `firebase deploy --only functions`. Functions run in europe-west1.
   Typical student usage stays within the free quota, but billing must be enabled by the project owner. Until then,
   the app's in-app monitoring fallback is used and labelled as such.
9. **Optional — Hosting**: `cd web && npm run build && cd .. && firebase deploy --only hosting`.

Information I would need from you to finish deployment (nothing else): the Firebase **project id**, and whether you
want to enable **Blaze** for push notifications. Keep the service-account file on your own PC.
