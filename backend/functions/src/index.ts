/**
 * BuildX Smart Guard — trusted backend (Cloud Functions for Firebase, 2nd gen).
 *
 * REQUIRES the Blaze (pay-as-you-go) plan. Nothing here is deployed automatically.
 * Without Blaze the system still works (telemetry, remote config, claiming, sharing) but there is no
 * server-side push; the Android app then only shows in-app/foreground-service notifications.
 */
import { initializeApp } from "firebase-admin/app";
import { getDatabase, ServerValue } from "firebase-admin/database";
import { getMessaging } from "firebase-admin/messaging";
import { onValueCreated, onValueUpdated } from "firebase-functions/v2/database";
import { onSchedule } from "firebase-functions/v2/scheduler";
import { logger } from "firebase-functions/v2";
import { AlertRecord, AlertType, channelFor, formatMessage, isHeartbeatExpired, prefsAllow, shouldSend, NotifyState, Prefs } from "./notify";

initializeApp();
const REGION = "europe-west1";

interface Member { uid: string; role: string }

async function membersOf(deviceId: string): Promise<Member[]> {
  const snap = await getDatabase().ref(`devices/${deviceId}/members`).get();
  const out: Member[] = [];
  snap.forEach((c) => { out.push({ uid: c.key as string, role: c.val() as string }); });
  return out;
}

/** Fan out one alert to every authorised member: notification history + FCM. */
async function deliver(deviceId: string, alertId: string, alert: AlertRecord): Promise<void> {
  const db = getDatabase();
  // Trusted de-duplication / escalation handling per device and type.
  const stateRef = db.ref(`notifyState/${deviceId}/${alert.type}`);
  const now = Date.now();
  let send = false;
  await stateRef.transaction((cur: NotifyState | null) => {
    send = shouldSend(cur, alert, now);
    return send ? { lastAt: now, lastSeverity: alert.severity } : cur;
  });
  const metaSnap = await db.ref(`devices/${deviceId}/meta`).get();
  const meta = metaSnap.val() ?? {};
  const deviceName: string = meta.name ?? deviceId;
  const members = await membersOf(deviceId);

  for (const m of members) {
    const [prefsSnap, userSnap, tokensSnap] = await Promise.all([
      db.ref(`notificationPrefs/${m.uid}`).get(),
      db.ref(`users/${m.uid}/language`).get(),
      db.ref(`fcmTokens/${m.uid}`).get(),
    ]);
    const lang = userSnap.val() === "ar" ? "ar" : "en";
    const msg = formatMessage(alert, deviceName, lang);
    // History is always recorded (even if push is suppressed) so the Notifications Center is complete.
    await db.ref(`notifications/${m.uid}/${deviceId}_${alertId}`).set({
      deviceId, deviceName, type: alert.type, severity: alert.severity, title: msg.title, body: msg.body,
      smokeRaw: alert.smokeRaw ?? null, waterPct: alert.waterPct ?? null,
      ts: alert.ts ?? now, read: false, pushed: send && prefsAllow(prefsSnap.val() as Prefs, alert),
    });
    if (!send || !prefsAllow(prefsSnap.val() as Prefs, alert)) continue;

    const tokens: { key: string; token: string }[] = [];
    tokensSnap.forEach((t) => { const v = t.val(); if (v?.token) tokens.push({ key: t.key as string, token: v.token }); });
    if (tokens.length === 0) continue;

    const res = await getMessaging().sendEachForMulticast({
      tokens: tokens.map((t) => t.token),
      notification: { title: msg.title, body: msg.body },
      data: { deviceId, alertId, type: alert.type, severity: String(alert.severity), deepLink: `buildxsg://device/${deviceId}` },
      android: {
        priority: alert.severity >= 2 ? "high" : "normal",
        collapseKey: `${deviceId}_${alert.type}`,
        notification: { channelId: channelFor(alert), tag: `${deviceId}_${alert.type}`, defaultSound: true, defaultVibrateTimings: true },
      },
      webpush: { fcmOptions: { link: `/devices/${deviceId}` } },
    });
    // Remove tokens FCM reports as no longer valid.
    await Promise.all(res.responses.map(async (r, i) => {
      const code = r.error?.code ?? "";
      if (code === "messaging/registration-token-not-registered" || code === "messaging/invalid-registration-token") {
        await db.ref(`fcmTokens/${m.uid}/${tokens[i].key}`).remove();
      }
    }));
    logger.info("alert delivered", { deviceId, type: alert.type, recipient: m.uid, ok: res.successCount, failed: res.failureCount });
  }
}

/** Genuine device events written by the device itself to /alerts/{deviceId}/{alertId}. */
export const onAlertCreated = onValueCreated(
  { ref: "/alerts/{deviceId}/{alertId}", region: REGION },
  async (event) => {
    const a = event.data.val() as AlertRecord;
    if (!a || typeof a.type !== "string") return;
    await deliver(event.params.deviceId, event.params.alertId, a);
  },
);

/** Heartbeat expiry: marks devices offline and notifies members (connectivity loss, not confirmed power failure). */
export const heartbeatMonitor = onSchedule({ schedule: "every 5 minutes", region: REGION }, async () => {
  const db = getDatabase();
  const devices = await db.ref("devices").orderByChild("status/online").equalTo(true).get();
  const now = Date.now();
  const jobs: Promise<void>[] = [];
  devices.forEach((d) => {
    const st = d.child("status").val() ?? {};
    if (isHeartbeatExpired(st.lastHeartbeat, st.intervalS, now)) {
      const deviceId = d.key as string;
      jobs.push((async () => {
        await db.ref(`devices/${deviceId}/status`).update({ online: false, offlineSince: st.lastHeartbeat });
        const id = `offline_${st.lastHeartbeat}`;
        await deliver(deviceId, id, { type: "device_offline" as AlertType, severity: 1, ts: now });
      })());
    }
  });
  await Promise.all(jobs);
});

/** Device came back after being marked offline. */
export const onDeviceOnline = onValueUpdated(
  { ref: "/devices/{deviceId}/status/online", region: REGION },
  async (event) => {
    if (event.data.before.val() === false && event.data.after.val() === true) {
      await deliver(event.params.deviceId, `online_${Date.now()}`, { type: "device_reconnected", severity: 0, ts: Date.now() });
    }
  },
);

/** Trusted audit trail of every remote command. */
export const onCommandCreated = onValueCreated(
  { ref: "/commands/{deviceId}/{cmdId}", region: REGION },
  async (event) => {
    const c = event.data.val() ?? {};
    await getDatabase().ref(`audit/${event.params.deviceId}`).push({
      by: c.by ?? "unknown", action: `command:${c.type ?? "?"}`, cmdId: event.params.cmdId, at: ServerValue.TIMESTAMP, source: "functions",
    });
  },
);
