// Security rules tests for backend/database.rules.json.
// Run with the emulator:  npm run test:emulator   (requires firebase-tools + Java)
import { before, after, beforeEach, test } from "node:test";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { initializeTestEnvironment, assertFails, assertSucceeds, RulesTestEnvironment } from "@firebase/rules-unit-testing";
import { ref, set, get, update, remove, serverTimestamp, push } from "firebase/database";

const DEV = "sg-aabbccddeeff";
const OTHER_DEV = "sg-001122334455";
const CODE = "ABCDEFGHJKLMNPQRSTUV";
let env: RulesTestEnvironment;

const user = (uid: string, verified = true) =>
  env.authenticatedContext(uid, { email: `${uid}@example.com`, email_verified: verified }).database();
const device = (id = DEV) => env.authenticatedContext(`dev_${id}`, { email: `${id}@devices.smartguard.invalid` }).database();

before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-buildx-sg",
    database: { rules: readFileSync(resolve(__dirname, "../../database.rules.json"), "utf8"), host: "127.0.0.1", port: 9000 },
  });
});
after(async () => { await env.cleanup(); });

beforeEach(async () => {
  await env.clearDatabase();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.database();
    await set(ref(db, `deviceRegistry/${DEV}`), { model: "SG-C3-1", registeredAt: 1 });
    await set(ref(db, `deviceRegistry/${OTHER_DEV}`), { model: "SG-C3-1", registeredAt: 1 });
    await set(ref(db, `claims/${DEV}/${CODE}`), true);
  });
});

function claimUpdate(uid: string, code = CODE, dev = DEV) {
  return {
    [`claimAttempts/${dev}/${uid}`]: code,
    [`devices/${dev}/meta`]: { owner: uid, name: "Living Room", location: "Home", registeredAt: serverTimestamp() },
    [`devices/${dev}/members/${uid}`]: "owner",
    [`userDevices/${uid}/${dev}`]: "owner",
  };
}

async function seedClaimed(owner = "alice") {
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.database();
    await update(ref(db), {
      [`devices/${DEV}/meta`]: { owner, name: "Living Room", location: "Home", registeredAt: 1 },
      [`devices/${DEV}/members/${owner}`]: "owner",
      [`devices/${DEV}/members/victor`]: "viewer",
      [`userDevices/${owner}/${DEV}`]: "owner",
    });
  });
}

// ---------------------------------------------------------------- claiming
test("verified user claims an unclaimed device with the correct one-time code", async () => {
  await assertSucceeds(update(ref(user("alice")), claimUpdate("alice")));
});

test("wrong claim code is rejected", async () => {
  await assertFails(update(ref(user("mallory")), claimUpdate("mallory", "ZZZZZZZZZZZZZZZZZZZZ")));
});

test("unverified email cannot claim", async () => {
  await assertFails(update(ref(user("alice", false)), claimUpdate("alice")));
});

test("cannot claim an unregistered device or an already claimed device", async () => {
  await assertFails(update(ref(user("alice")), claimUpdate("alice", CODE, "sg-ffffffffffff")));
  await seedClaimed("alice");
  await assertFails(update(ref(user("mallory")), claimUpdate("mallory")));
});

test("claim codes are never readable", async () => {
  await assertFails(get(ref(user("alice"), `claims/${DEV}`)));
  await assertFails(get(ref(device(), `claims/${DEV}`)));
});

test("device can rotate only its own claim code", async () => {
  await assertSucceeds(set(ref(device(), `claims/${DEV}`), { QRSTUVWXYZ23456789AB: true }));
  await assertFails(set(ref(device(), `claims/${OTHER_DEV}`), { QRSTUVWXYZ23456789AB: true }));
});

// ---------------------------------------------------------------- device scope
const latest = () => ({
  v: 2, deviceId: DEV, seq: 1, severity: 0, state: "NORMAL", flags: 2,
  smoke: { raw: 665 }, water: { pct: 0 }, climate: { valid: true }, serverTs: serverTimestamp(),
});

test("device writes its own telemetry and heartbeat in one multi-path update", async () => {
  await assertSucceeds(update(ref(device()), {
    [`devices/${DEV}/telemetry/latest`]: latest(),
    [`devices/${DEV}/status`]: { online: true, lastHeartbeat: serverTimestamp(), rssi: -63, fw: "2.0.0", uptime: 10, intervalS: 10 },
  }));
});

test("device cannot write another device or forge ownership", async () => {
  await assertFails(set(ref(device(OTHER_DEV), `devices/${DEV}/telemetry/latest`), latest()));
  await assertFails(set(ref(device(), `devices/${DEV}/meta`), { owner: `dev_${DEV}`, name: "x", registeredAt: serverTimestamp() }));
  await assertFails(set(ref(device(), `devices/${DEV}/members/dev_${DEV}`), "owner"));
});

test("telemetry with invalid severity or wrong deviceId is rejected", async () => {
  await assertFails(set(ref(device(), `devices/${DEV}/telemetry/latest`), { ...latest(), severity: 7 }));
  await assertFails(set(ref(device(), `devices/${DEV}/telemetry/latest`), { ...latest(), deviceId: OTHER_DEV }));
});

test("device alerts are append-only and validated", async () => {
  const r = push(ref(device(), `alerts/${DEV}`));
  await assertSucceeds(set(r, { type: "smoke_critical", severity: 3, ts: serverTimestamp(), smokeRaw: 2571 }));
  await assertFails(set(r, { type: "smoke_critical", severity: 3, ts: serverTimestamp(), smokeRaw: 1 }));
  await assertFails(set(push(ref(device(), `alerts/${DEV}`)), { type: "made_up", severity: 1, ts: serverTimestamp() }));
  await assertFails(set(push(ref(user("alice"), `alerts/${DEV}`)), { type: "smoke_warning", severity: 1, ts: serverTimestamp() }));
});

test("history buckets are bounded to d0..d29", async () => {
  await assertSucceeds(set(push(ref(device(), `telemetryHistory/${DEV}/d12`)), { t: serverTimestamp(), sev: 0, s: 665, w: 0 }));
  await assertFails(set(push(ref(device(), `telemetryHistory/${DEV}/d30`)), { t: serverTimestamp(), sev: 0, s: 665, w: 0 }));
  await assertSucceeds(remove(ref(device(), `telemetryHistory/${DEV}/d12`)));
});

// ---------------------------------------------------------------- access
test("members read the device, strangers do not", async () => {
  await seedClaimed();
  await assertSucceeds(get(ref(user("alice"), `devices/${DEV}`)));
  await assertSucceeds(get(ref(user("victor"), `devices/${DEV}`)));
  await assertFails(get(ref(user("mallory"), `devices/${DEV}`)));
  await assertFails(get(ref(user("mallory"), `alerts/${DEV}`)));
  await assertFails(get(ref(user("mallory"), `telemetryHistory/${DEV}`)));
});

test("users only see their own profile, tokens and notifications", async () => {
  await assertSucceeds(set(ref(user("alice"), "users/alice"), { displayName: "Alice", email: "alice@example.com", createdAt: 1, language: "ar" }));
  await assertFails(get(ref(user("mallory"), "users/alice")));
  await assertSucceeds(set(ref(user("alice"), "fcmTokens/alice/t1"), { token: "abc", platform: "android", updatedAt: serverTimestamp() }));
  await assertFails(set(ref(user("mallory"), "fcmTokens/alice/t1"), { token: "evil", platform: "android", updatedAt: serverTimestamp() }));
  await assertFails(set(ref(user("alice"), "notifications/alice/n1"), { title: "fake" }));
});

// ---------------------------------------------------------------- commands
function cmd(by: string, extra: Record<string, unknown> = {}) {
  const now = Date.now();
  return { id: "cmd-000000001", deviceId: DEV, type: "config_set", createdAt: now, expiresAt: now + 120_000, by, payload: { smokeWarn: 900 }, baseRevision: 1, ...extra };
}
const cmdUpdate = (by: string, c = cmd(by)) => ({
  [`commands/${DEV}/${c.id}`]: c,
  [`rateLimits/${by}/lastCommand`]: serverTimestamp(),
});

test("owner sends a valid, expiring command", async () => {
  await seedClaimed();
  await assertSucceeds(update(ref(user("alice")), cmdUpdate("alice")));
});

test("viewer and stranger cannot send commands", async () => {
  await seedClaimed();
  await assertFails(update(ref(user("victor")), cmdUpdate("victor")));
  await assertFails(update(ref(user("mallory")), cmdUpdate("mallory")));
});

test("commands without rate-limit stamp, with long expiry, spoofed author or local-only types are rejected", async () => {
  await seedClaimed();
  const db = user("alice");
  await assertFails(set(ref(db, `commands/${DEV}/cmd-000000001`), cmd("alice")));
  await assertFails(update(ref(db), cmdUpdate("alice", cmd("alice", { expiresAt: Date.now() + 3_600_000 }))));
  await assertFails(update(ref(db), cmdUpdate("alice", cmd("victor"))));
  await assertFails(update(ref(db), cmdUpdate("alice", cmd("alice", { type: "calibrate", payload: null }))));
  await assertFails(update(ref(db), cmdUpdate("alice", cmd("alice", { payload: { waterDryRaw: 10 } }))));
  await assertFails(update(ref(db), cmdUpdate("alice", cmd("alice", { createdAt: Date.now() - 3_600_000, expiresAt: Date.now() - 3_000_000 }))));
});

test("rate limit: second command within 2 s fails", async () => {
  await seedClaimed();
  const db = user("alice");
  await assertSucceeds(update(ref(db), cmdUpdate("alice")));
  await assertFails(update(ref(db), cmdUpdate("alice", cmd("alice", { id: "cmd-000000002" }))));
});

test("only the device acknowledges; device may delete processed commands", async () => {
  await seedClaimed();
  await assertSucceeds(update(ref(user("alice")), cmdUpdate("alice")));
  await assertSucceeds(set(ref(device(), `acks/${DEV}/cmd-000000001`), { status: "applied", reason: "", revision: 2, ts: serverTimestamp() }));
  await assertFails(set(ref(user("alice"), `acks/${DEV}/cmd-000000001`), { status: "applied", ts: serverTimestamp() }));
  await assertSucceeds(remove(ref(device(), `commands/${DEV}/cmd-000000001`)));
});

// ---------------------------------------------------------------- sharing & ownership
test("viewer joins with a valid invite; expired or missing invite fails", async () => {
  await seedClaimed();
  await assertSucceeds(set(ref(user("alice"), `shareInvites/${DEV}/INVITE12345`), { role: "viewer", createdBy: "alice", expiresAt: Date.now() + 3_600_000 }));
  await assertSucceeds(update(ref(user("bob")), {
    [`devices/${DEV}/members/bob`]: "viewer",
    [`devices/${DEV}/inviteUse/bob`]: "INVITE12345",
    [`userDevices/bob/${DEV}`]: "viewer",
  }));
  await assertFails(update(ref(user("carol")), {
    [`devices/${DEV}/members/carol`]: "viewer",
    [`devices/${DEV}/inviteUse/carol`]: "NOSUCHCODE1",
  }));
  await assertFails(set(ref(user("dave"), `devices/${DEV}/members/dave`), "owner"));
});

test("only the owner manages members, renames or removes the device", async () => {
  await seedClaimed();
  await assertFails(set(ref(user("victor"), `devices/${DEV}/meta/name`), "Hacked"));
  await assertSucceeds(set(ref(user("alice"), `devices/${DEV}/meta/name`), "Kitchen"));
  await assertFails(remove(ref(user("victor"), `devices/${DEV}/members/alice`)));
  await assertSucceeds(remove(ref(user("victor"), `devices/${DEV}/members/victor`)));  // viewer may leave
  await assertFails(remove(ref(user("victor"), `devices/${DEV}`)));
  await assertSucceeds(remove(ref(user("alice"), `devices/${DEV}`)));
});

test("ownership transfer only to an existing member", async () => {
  await seedClaimed();
  await assertFails(set(ref(user("alice"), `devices/${DEV}/meta/owner`), "mallory"));
  await assertSucceeds(update(ref(user("alice")), {
    [`devices/${DEV}/meta/owner`]: "victor",
    [`devices/${DEV}/members/victor`]: "owner",
    [`devices/${DEV}/members/alice`]: "viewer",
  }));
});
