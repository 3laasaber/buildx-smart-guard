import { test } from "node:test";
import assert from "node:assert/strict";
import { channelFor, formatMessage, isHeartbeatExpired, prefsAllow, shouldSend, tokenKey, AlertRecord } from "../src/notify";

const crit: AlertRecord = { type: "smoke_critical", severity: 3, ts: 0, smokeRaw: 2571 };

test("formats the critical smoke example", () => {
  const m = formatMessage(crit, "Living Room Device");
  assert.equal(m.title, "CRITICAL SMOKE ALERT");
  assert.match(m.body, /Living Room Device detected elevated smoke activity\./);
  assert.match(m.body, /Smoke RAW: 2571\./);
  assert.match(m.body, /Tap to view device details\./);
});

test("arabic message", () => {
  const m = formatMessage(crit, "غرفة المعيشة", "ar");
  assert.equal(m.title, "إنذار دخان حرج");
  assert.match(m.body, /2571/);
});

test("offline message never claims power failure", () => {
  const m = formatMessage({ type: "device_offline", severity: 1, ts: 0 }, "Kitchen");
  assert.match(m.body, /not confirmed/);
  assert.doesNotMatch(m.body, /power (failure|outage) (detected|confirmed)/i);
});

test("dedupe within window unless escalation", () => {
  const warn: AlertRecord = { type: "water_leak", severity: 1, ts: 0 };
  assert.equal(shouldSend(null, warn, 1000), true);
  assert.equal(shouldSend({ lastAt: 1000, lastSeverity: 1 }, warn, 60_000), false);
  assert.equal(shouldSend({ lastAt: 1000, lastSeverity: 1 }, { ...warn, severity: 2 }, 2000), true);
  assert.equal(shouldSend({ lastAt: 1000, lastSeverity: 1 }, warn, 1000 + 120_000), true);
});

test("preferences", () => {
  assert.equal(prefsAllow(null, crit), true);
  assert.equal(prefsAllow({ critical: false }, crit), true, "critical cannot be silenced individually");
  assert.equal(prefsAllow({ enabled: false }, crit), false);
  assert.equal(prefsAllow({ warnings: false }, { type: "smoke_warning", severity: 1, ts: 0 }), false);
  assert.equal(prefsAllow({ connectivity: false }, { type: "device_offline", severity: 1, ts: 0 }), false);
});

test("channels match Android", () => {
  assert.equal(channelFor(crit), "critical");
  assert.equal(channelFor({ type: "smoke_danger", severity: 2, ts: 0 }), "danger");
  assert.equal(channelFor({ type: "high_humidity", severity: 1, ts: 0 }), "warning");
  assert.equal(channelFor({ type: "device_offline", severity: 1, ts: 0 }), "connectivity");
  assert.equal(channelFor({ type: "recovered", severity: 0, ts: 0 }), "recovery");
});

test("heartbeat expiry", () => {
  assert.equal(isHeartbeatExpired(undefined, 10, 1e9), false);
  assert.equal(isHeartbeatExpired(1_000_000, 10, 1_000_000 + 89_000), false);
  assert.equal(isHeartbeatExpired(1_000_000, 10, 1_000_000 + 91_000), true);
  assert.equal(isHeartbeatExpired(1_000_000, 60, 1_000_000 + 200_000), false); // 3*60+30 = 210 s
});

test("token keys are RTDB-safe and stable", () => {
  const k = tokenKey("abc:def/ghi.jkl#$[]");
  assert.match(k, /^[a-z0-9]+$/);
  assert.equal(k, tokenKey("abc:def/ghi.jkl#$[]"));
});
