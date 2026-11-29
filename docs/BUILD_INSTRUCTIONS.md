# Build Instructions

Order: **Firebase project → firmware → provision device → Android app → web**. Everything works locally first;
cloud steps are optional until you want remote access.

## 0. Prerequisites
Git · Node.js 20+ · Java 17 · Android Studio (Ladybug or newer, Android SDK 35) · Arduino IDE 2.3+ or PlatformIO ·
Python 3 (Arduino core) · `npm i -g firebase-tools` (only for deploy/emulator).

## 1. Firebase (see FIREBASE_SETUP.md for screenshots-level detail)
Create the project, enable Email/Password auth and Realtime Database (Europe-west1 recommended), deploy rules:
```
cp .firebaserc.example .firebaserc     # put your project id
firebase deploy --only database
```

## 2. Firmware
```
./scripts/make-root-ca.sh             # writes firmware/BuildX_Smart_Guard/root_ca.h (needed for cloud)
```
**Arduino IDE**: Boards Manager → *esp32 by Espressif Systems* 3.x (3.1+, not 4.x) · Board **ESP32C3 Dev Module** · USB CDC On Boot
**Enabled** · Partition **Huge APP (3MB No OTA)** · install libraries listed in `firmware/README.md` · open
`firmware/BuildX_Smart_Guard/BuildX_Smart_Guard.ino` · Upload · Serial Monitor 115200.

**PlatformIO**: `cd firmware && pio run -e esp32c3 -t upload && pio device monitor -b 115200`

Host tests: `cd firmware/tests && g++ -std=c++17 -I../BuildX_Smart_Guard test_logic.cpp -o t && ./t`

> First compile note: this firmware has not been compiled against the real ESP32 core yet. If NimBLE-Arduino reports
> signature mismatches, check its 2.x migration guide (callbacks take `NimBLEConnInfo&`; `onPassKeyDisplay()` returns
> the passkey). Report the exact error and it is a small fix.

## 3. Provision the device (once per device)
1. Read the device ID from the serial monitor (`[ID] device id sg-xxxxxxxxxxxx`) or the TFT footer.
2. In Firebase console → Project settings → Service accounts → *Generate new private key*. Keep it **outside** the repo.
3. ```
   cd scripts && npm install
   export GOOGLE_APPLICATION_CREDENTIALS=/secure/place/service-account.json
   node provision-device.mjs --device-id sg-xxxxxxxxxxxx \
     --db-url https://<project>-default-rtdb.europe-west1.firebasedatabase.app --api-key <Web API key>
   ```
4. Paste the printed `SGPROV {...}` line into the serial monitor. The device stores it and connects once it has Wi-Fi.

## 4. Android app
1. Firebase console → add Android app with package **`com.buildxhue.smartguard`** (and `com.buildxhue.smartguard.debug`
   for debug builds) → download `google-services.json` → put it in `android/app/` (git-ignored).
   Without it the app still builds and runs in Bluetooth / local Wi-Fi / Demo mode.
2. ```
   cd android
   ./gradlew testDebugUnitTest        # JVM unit tests
   ./gradlew assembleDebug            # → app/build/outputs/apk/debug/app-debug.apk
   ./gradlew connectedDebugAndroidTest   # with a device/emulator attached
   ```
3. Release: copy `keystore.properties.example` → `keystore.properties` (git-ignored) or set `SG_KEYSTORE_FILE`,
   `SG_KEYSTORE_PASSWORD`, `SG_KEY_ALIAS`, `SG_KEY_PASSWORD`, then `./gradlew assembleRelease` (R8 + resource shrinking on).
   Create a keystore with `keytool -genkeypair -v -keystore release.jks -alias buildx-smart-guard -keyalg RSA -keysize 4096 -validity 10000`.

## 5. Web dashboard
```
cd web
cp .env.example .env.local   # fill VITE_FIREBASE_* from Firebase console → Web app
npm install && npm test && npm run build
npm run dev                  # local
firebase deploy --only hosting   # only when you decide to publish
```
Without `.env.local` the site shows a "cloud not configured" page and the labelled Demo Mode at `/demo`.

## 6. Cloud Functions (optional, requires Blaze billing)
```
cd backend/functions && npm install && npm test
firebase deploy --only functions
```
Then in the Android app: Settings → Monitoring → "Push backend is deployed (Blaze)" to avoid duplicate alerts.
No billing is needed for anything else.

## 7. Rules tests (Emulator Suite)
```
cd backend/tests && npm install && npm run test:emulator
```
