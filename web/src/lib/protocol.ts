// Shared device protocol logic for the web dashboard (mirrors the Android core and firmware).

export type DisplayState = "NORMAL" | "WARMUP" | "WARNING" | "DANGER" | "CRITICAL" | "SENSOR_ERROR" | "STALE" | "DISCONNECTED" | "CONNECTING";

export interface Telemetry {
  v: number;
  seq?: number;
  uptime?: number;
  severity: 0 | 1 | 2 | 3;
  flags: number;
  warmupRemaining: number;
  muted: boolean;
  smokeRaw: number | null;
  waterPct: number | null;
  temperature: number | null;
  humidity: number | null;
  dhtValid: boolean;
  smokeSuspect: boolean;
  serverTs: number | null;
}

export const FLAG = { WARMUP: 1, DHT_VALID: 2, SMOKE_WARNING: 4, SMOKE_ALARM: 8, WATER_ALARM: 16, HUMIDITY_ALARM: 32, MUTED: 64, TEMP_ALARM: 128 } as const;

const num = (v: unknown): number | null => (typeof v === "number" && Number.isFinite(v) ? v : null);

/** Parses devices/{id}/telemetry/latest. Returns null when severity is missing/invalid (fail closed). */
export function parseTelemetry(raw: any): Telemetry | null {
  if (!raw || typeof raw !== "object") return null;
  const sev = raw.severity;
  if (sev !== 0 && sev !== 1 && sev !== 2 && sev !== 3) return null;
  const v = num(raw.v) ?? 1;
  if (v !== 1 && v !== 2) return null;
  const flags = num(raw.flags) ?? 0;
  const climate = raw.climate ?? {};
  const dhtValid = climate.valid === true && (flags & FLAG.DHT_VALID) !== 0;
  const smoke = num(raw.smoke?.raw);
  const water = num(raw.water?.pct);
  const t = num(climate.temperature);
  const h = num(climate.humidity);
  return {
    v, seq: num(raw.seq) ?? undefined, uptime: num(raw.uptime) ?? undefined,
    severity: sev, flags, warmupRemaining: Math.max(0, num(raw.warmupRemaining) ?? 0), muted: raw.muted === true,
    smokeRaw: smoke !== null && smoke >= 0 && smoke <= 4095 ? smoke : null,
    waterPct: water !== null && water >= 0 && water <= 100 ? water : null,
    temperature: dhtValid && t !== null && t >= -40 && t <= 85 ? t : null,
    humidity: dhtValid && h !== null && h >= 0 && h <= 100 ? h : null,
    dhtValid, smokeSuspect: raw.smoke?.suspect === true, serverTs: num(raw.serverTs),
  };
}

/** Heartbeat expiry, same rule as backend + Android. */
export function heartbeatLimitMs(intervalS?: number | null): number {
  const i = Math.min(Math.max(intervalS ?? 10, 5), 60);
  return Math.max(3 * i * 1000 + 30_000, 90_000);
}
export function isOnline(statusOnline: boolean | undefined, lastHeartbeat: number | undefined | null, intervalS: number | undefined | null, now: number): boolean {
  if (!lastHeartbeat || statusOnline === false) return false;
  return now - lastHeartbeat <= heartbeatLimitMs(intervalS);
}

/** Decides what the UI shows. NORMAL only for fresh data from an online device, warmed up, sensors valid. */
export function evaluate(t: Telemetry | null, online: boolean, now: number, intervalS?: number | null): { state: DisplayState; fresh: boolean } {
  if (!online) return { state: "DISCONNECTED", fresh: false };
  if (!t || t.serverTs === null) return { state: "CONNECTING", fresh: false };
  if (now - t.serverTs > heartbeatLimitMs(intervalS)) return { state: "STALE", fresh: false };
  if (t.severity === 3) return { state: "CRITICAL", fresh: true };
  if (t.severity === 2) return { state: "DANGER", fresh: true };
  if (t.severity === 1) return { state: "WARNING", fresh: true };
  if (t.flags & FLAG.WARMUP) return { state: "WARMUP", fresh: true };
  if (!t.dhtValid || t.smokeSuspect) return { state: "SENSOR_ERROR", fresh: true };
  return { state: "NORMAL", fresh: true };
}

// ---------------------------------------------------------------- configuration
export interface Field { key: string; min: number; max: number; def: number; group: "smoke" | "water" | "climate" | "buzzer" | "sampling" | "cloud"; unit: string }
export const FIELDS: Field[] = [
  { key: "smokeWarn", min: 400, max: 1500, def: 850, group: "smoke", unit: "RAW" },
  { key: "smokeDanger", min: 500, max: 2500, def: 1100, group: "smoke", unit: "RAW" },
  { key: "smokeCritical", min: 600, max: 3200, def: 2000, group: "smoke", unit: "RAW" },
  { key: "smokeRecover", min: 300, max: 1450, def: 800, group: "smoke", unit: "RAW" },
  { key: "recoveryMs", min: 2000, max: 30000, def: 5000, group: "smoke", unit: "ms" },
  { key: "waterWarn", min: 10, max: 60, def: 30, group: "water", unit: "%" },
  { key: "waterDanger", min: 30, max: 85, def: 70, group: "water", unit: "%" },
  { key: "waterCritical", min: 50, max: 98, def: 90, group: "water", unit: "%" },
  { key: "waterHyst", min: 2, max: 15, def: 5, group: "water", unit: "%" },
  { key: "humidityAlarm", min: 50, max: 90, def: 75, group: "climate", unit: "%" },
  { key: "humidityHyst", min: 2, max: 10, def: 5, group: "climate", unit: "%" },
  { key: "tempWarn", min: 25, max: 50, def: 40, group: "climate", unit: "°C" },
  { key: "tempHyst", min: 1, max: 5, def: 2, group: "climate", unit: "°C" },
  { key: "warnBeepPeriodMs", min: 1000, max: 10000, def: 3000, group: "buzzer", unit: "ms" },
  { key: "muteSeconds", min: 10, max: 300, def: 30, group: "buzzer", unit: "s" },
  { key: "smokeSampleMs", min: 100, max: 1000, def: 200, group: "sampling", unit: "ms" },
  { key: "waterSampleMs", min: 100, max: 1000, def: 250, group: "sampling", unit: "ms" },
  { key: "dhtSampleMs", min: 1000, max: 10000, def: 2000, group: "sampling", unit: "ms" },
  { key: "cloudIntervalS", min: 5, max: 60, def: 10, group: "cloud", unit: "s" },
  { key: "historyIntervalS", min: 30, max: 3600, def: 60, group: "cloud", unit: "s" },
  { key: "commandPollS", min: 3, max: 30, def: 5, group: "cloud", unit: "s" },
];

export type ConfigProblem = "range" | "smoke_order" | "water_order" | "recover" | "unknown";

export function validateConfig(current: Record<string, number>, changes: Record<string, number>): { problem: ConfigProblem; field?: string } | null {
  for (const [k, v] of Object.entries(changes)) {
    const f = FIELDS.find((x) => x.key === k);
    if (!f) return { problem: "unknown", field: k };
    if (!Number.isInteger(v) || v < f.min || v > f.max) return { problem: "range", field: k };
  }
  const c: Record<string, number> = { ...Object.fromEntries(FIELDS.map((f) => [f.key, f.def])), ...current, ...changes };
  if (!(c.smokeWarn + 50 <= c.smokeDanger && c.smokeDanger + 50 <= c.smokeCritical)) return { problem: "smoke_order" };
  if (!(c.waterWarn + 5 <= c.waterDanger && c.waterDanger + 5 <= c.waterCritical)) return { problem: "water_order" };
  if (!(c.smokeRecover < c.smokeWarn && c.smokeRecover + 400 >= c.smokeWarn)) return { problem: "recover", field: "smokeRecover" };
  return null;
}

// ---------------------------------------------------------------- commands
export type CommandType = "config_set" | "config_defaults" | "mute" | "unmute" | "led_test" | "buzzer_test";
export type CommandStatus = "sending" | "pending" | "applied" | "rejected" | "offline" | "timeout" | "failed";

const ID_CHARS = "abcdefghijkmnpqrstuvwxyz23456789";
export function newCommandId(rand: () => number = Math.random): string {
  let s = "w";
  for (let i = 0; i < 15; i++) s += ID_CHARS[Math.floor(rand() * ID_CHARS.length)];
  return s;
}

export function buildCommand(deviceId: string, type: CommandType, nowServer: number, by: string, payload?: Record<string, number>, baseRevision?: number, lifetimeMs = 120_000) {
  const id = newCommandId();
  const cmd: Record<string, unknown> = {
    id, deviceId, type, createdAt: nowServer, expiresAt: nowServer + Math.min(Math.max(lifetimeMs, 10_000), 600_000), by,
  };
  if (payload && Object.keys(payload).length) cmd.payload = payload;
  if (baseRevision !== undefined && baseRevision !== null) cmd.baseRevision = baseRevision;
  return cmd as { id: string; expiresAt: number } & Record<string, unknown>;
}

/** Status from write result + ack + clock. Never "applied" without a device ack. */
export function commandStatus(opts: { written: boolean | null; error?: boolean; deviceOnlineAtSend: boolean; ack?: { status?: string } | null; now: number; expiresAt: number }): CommandStatus {
  const { written, error, deviceOnlineAtSend, ack, now, expiresAt } = opts;
  if (error) return "failed";
  if (ack?.status === "applied") return "applied";
  if (ack?.status === "rejected") return "rejected";
  if (written === null) return "sending";
  if (now >= expiresAt) return "timeout";
  return deviceOnlineAtSend ? "pending" : "offline";
}

// ---------------------------------------------------------------- history
export interface HistoryRow { t: number; sev: number; s: number | null; w: number | null; tc: number | null; h: number | null }
export function mapHistory(v: any): HistoryRow | null {
  if (!v || typeof v.t !== "number" || typeof v.sev !== "number" || v.sev < 0 || v.sev > 3) return null;
  return { t: v.t, sev: v.sev, s: num(v.s), w: num(v.w), tc: num(v.tc), h: num(v.h) };
}

export function stats(values: (number | null)[]) {
  const xs = values.filter((x): x is number => x !== null && Number.isFinite(x));
  if (!xs.length) return null;
  return { min: Math.min(...xs), max: Math.max(...xs), avg: xs.reduce((a, b) => a + b, 0) / xs.length, count: xs.length };
}

export function toCsv(rows: HistoryRow[]): string {
  const head = "timestamp_iso,timestamp_ms,severity,smoke_raw_adc,water_percent,temperature_c,humidity_pct";
  const lines = rows.map((r) => [new Date(r.t).toISOString(), r.t, r.sev, r.s ?? "", r.w ?? "", r.tc ?? "", r.h ?? ""].join(","));
  return [head, ...lines].join("\r\n") + "\r\n";
}

export const DEMO_THRESHOLDS = { smoke: [850, 1100, 2000], water: [30, 70, 90], humidity: 75, temperature: 40 };
