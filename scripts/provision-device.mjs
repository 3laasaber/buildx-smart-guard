#!/usr/bin/env node
/**
 * Factory provisioning for one BuildX Smart Guard device. Run by the project owner on their own PC.
 *
 *   export GOOGLE_APPLICATION_CREDENTIALS=/secure/path/service-account.json   # NEVER commit this file
 *   node scripts/provision-device.mjs --device-id sg-a1b2c3d4e5f6 \
 *        --db-url https://<project>-default-rtdb.europe-west1.firebasedatabase.app --api-key <web api key>
 *
 * It creates a dedicated Firebase Auth account (uid "dev_<deviceId>") with a random 32-char password,
 * registers the device in /deviceRegistry, and prints a single "SGPROV {...}" line that you paste into
 * the device's USB serial monitor. The admin credential never leaves your PC and is never put on the device.
 * Re-running for the same device rotates the device password.
 */
import { initializeApp, applicationDefault } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getDatabase, ServerValue } from "firebase-admin/database";
import { randomBytes } from "node:crypto";

const args = Object.fromEntries(process.argv.slice(2).reduce((acc, v, i, a) => (v.startsWith("--") ? [...acc, [v.slice(2), a[i + 1]]] : acc), []));
const deviceId = args["device-id"], dbUrl = (args["db-url"] || "").replace(/\/+$/, ""), apiKey = args["api-key"];
if (!/^sg-[0-9a-f]{12}$/.test(deviceId || "") || !dbUrl.startsWith("https://") || !apiKey) {
  console.error("usage: provision-device.mjs --device-id sg-xxxxxxxxxxxx --db-url https://... --api-key KEY");
  process.exit(1);
}
initializeApp({ credential: applicationDefault(), databaseURL: dbUrl });

const uid = `dev_${deviceId}`;
const email = `${deviceId}@devices.smartguard.invalid`;
const password = randomBytes(24).toString("base64url"); // 32 chars

try {
  await getAuth().updateUser(uid, { email, password, disabled: false });
  console.error(`updated existing device account ${uid} (password rotated)`);
} catch (e) {
  if (e.code !== "auth/user-not-found") throw e;
  await getAuth().createUser({ uid, email, password, emailVerified: false, displayName: `Device ${deviceId}` });
  console.error(`created device account ${uid}`);
}
await getAuth().setCustomUserClaims(uid, { device: true, deviceId });
await getDatabase().ref(`deviceRegistry/${deviceId}`).set({ model: "SG-C3-1", registeredAt: ServerValue.TIMESTAMP });
console.error("registered in /deviceRegistry. Paste the next line into the device serial monitor (115200 baud):\n");
console.log(`SGPROV ${JSON.stringify({ apiKey, dbUrl, email, password })}`);
console.error("\nThis line contains the device secret — do not save it in chat logs or commit it.");
process.exit(0);
