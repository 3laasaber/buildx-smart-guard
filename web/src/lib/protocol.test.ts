import { describe, expect, it } from "vitest";
import { buildCommand, commandStatus, evaluate, FLAG, heartbeatLimitMs, isOnline, mapHistory, parseTelemetry, stats, toCsv, validateConfig } from "./protocol";

const NOW = 1_795_000_000_000;
const base = (o: any = {}) => ({
  v: 2, deviceId: "sg-1", seq: 3, severity: 0, state: "NORMAL", flags: FLAG.DHT_VALID, warmupRemaining: 0, muted: false,
  smoke: { raw: 665 }, water: { pct: 3 }, climate: { valid: true, temperature: 24.5, humidity: 45 }, serverTs: NOW - 2000, ...o,
});

describe("parseTelemetry", () => {
  it("parses the firmware cloud document", () => {
    const t = parseTelemetry(base())!;
    expect(t.smokeRaw).toBe(665); expect(t.temperature).toBe(24.5); expect(t.dhtValid).toBe(true);
  });
  it("fails closed without a valid severity", () => {
    expect(parseTelemetry(base({ severity: undefined }))).toBeNull();
    expect(parseTelemetry(base({ severity: 7 }))).toBeNull();
    expect(parseTelemetry(base({ v: 9 }))).toBeNull();
  });
  it("never turns invalid readings into zeros", () => {
    const t = parseTelemetry(base({ flags: 0, climate: { valid: false, temperature: null, humidity: null }, smoke: { raw: 5000 } }))!;
    expect(t.temperature).toBeNull(); expect(t.humidity).toBeNull(); expect(t.smokeRaw).toBeNull();
  });
});

describe("evaluate", () => {
  it("NORMAL only when online, fresh and healthy", () => {
    expect(evaluate(parseTelemetry(base()), true, NOW).state).toBe("NORMAL");
  });
  it("offline, stale, warmup, sensor error never show NORMAL", () => {
    expect(evaluate(parseTelemetry(base()), false, NOW).state).toBe("DISCONNECTED");
    expect(evaluate(parseTelemetry(base({ serverTs: NOW - 200_000 })), true, NOW).state).toBe("STALE");
    expect(evaluate(parseTelemetry(base({ flags: FLAG.DHT_VALID | FLAG.WARMUP, warmupRemaining: 50 })), true, NOW).state).toBe("WARMUP");
    expect(evaluate(parseTelemetry(base({ flags: 0, climate: { valid: false } })), true, NOW).state).toBe("SENSOR_ERROR");
    expect(evaluate(null, true, NOW).state).toBe("CONNECTING");
  });
  it("firmware severity wins", () => {
    expect(evaluate(parseTelemetry(base({ severity: 3, flags: FLAG.SMOKE_ALARM | FLAG.WARMUP })), true, NOW).state).toBe("CRITICAL");
    expect(evaluate(parseTelemetry(base({ severity: 1 })), true, NOW).state).toBe("WARNING");
  });
});

describe("heartbeat", () => {
  it("matches backend limits", () => {
    expect(heartbeatLimitMs(10)).toBe(90_000); expect(heartbeatLimitMs(60)).toBe(210_000);
    expect(isOnline(true, NOW - 89_000, 10, NOW)).toBe(true);
    expect(isOnline(true, NOW - 91_000, 10, NOW)).toBe(false);
    expect(isOnline(false, NOW, 10, NOW)).toBe(false);
  });
});

describe("config + commands", () => {
  it("validates like the firmware", () => {
    expect(validateConfig({}, { smokeWarn: 900, smokeRecover: 850 })).toBeNull();
    expect(validateConfig({}, { smokeDanger: 1300, smokeCritical: 1320 })?.problem).toBe("smoke_order");
    expect(validateConfig({}, { tempWarn: 60 })?.problem).toBe("range");
    expect(validateConfig({}, { waterDryRaw: 10 })?.problem).toBe("unknown");
  });
  it("builds expiring commands within rule limits", () => {
    const c = buildCommand("sg-1", "config_set", NOW, "uid", { smokeWarn: 900 }, 4, 3_600_000);
    expect(c.id.length).toBeGreaterThanOrEqual(8); expect(c.id.length).toBeLessThanOrEqual(23);
    expect(c.expiresAt - NOW).toBe(600_000);
    expect(c.baseRevision).toBe(4);
  });
  it("status needs a device ack", () => {
    expect(commandStatus({ written: true, deviceOnlineAtSend: true, now: NOW, expiresAt: NOW + 1 })).toBe("pending");
    expect(commandStatus({ written: true, deviceOnlineAtSend: false, now: NOW, expiresAt: NOW + 1 })).toBe("offline");
    expect(commandStatus({ written: true, deviceOnlineAtSend: true, now: NOW + 2, expiresAt: NOW + 1 })).toBe("timeout");
    expect(commandStatus({ written: true, deviceOnlineAtSend: true, ack: { status: "applied" }, now: NOW, expiresAt: NOW + 1 })).toBe("applied");
    expect(commandStatus({ written: true, deviceOnlineAtSend: true, ack: { status: "rejected" }, now: NOW, expiresAt: NOW + 1 })).toBe("rejected");
    expect(commandStatus({ written: null, error: true, deviceOnlineAtSend: true, now: NOW, expiresAt: NOW + 1 })).toBe("failed");
  });
});

describe("history", () => {
  it("maps and summarises", () => {
    expect(mapHistory({ t: 1, sev: 9 })).toBeNull();
    const rows = [mapHistory({ t: 1, sev: 0, s: 600, w: 1 })!, mapHistory({ t: 2, sev: 1, s: 900, w: 2, tc: 20, h: 40 })!];
    expect(stats(rows.map((r) => r.s))).toEqual({ min: 600, max: 900, avg: 750, count: 2 });
    expect(stats(rows.map((r) => r.tc))?.count).toBe(1);
    expect(toCsv(rows).split("\r\n")[1]).toBe("1970-01-01T00:00:00.001Z,1,0,600,1,,");
  });
});
