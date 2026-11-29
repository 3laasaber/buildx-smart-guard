// DEMO MODE — simulated device in the same shape as the cloud data. Always labelled in the UI.
import { useEffect, useState } from "react";
import { FLAG } from "./protocol";

export function demoRecord(t: number, now: number) {
  const k = t % 200;
  const wob = Math.round(Math.sin(k / 3) * 12);
  const warm = k < 20 ? 20 - k : 0;
  const smoke = k < 40 ? 660 + wob : k < 60 ? 660 + (k - 40) * 25 + wob : k < 70 ? 1180 + (k - 60) * 100 : k < 85 ? 2550 - (k - 70) * 100 : 665 + wob;
  const sLvl = warm ? 0 : smoke >= 2000 ? 3 : smoke >= 1100 ? 2 : smoke >= 850 ? 1 : 0;
  const water = k >= 110 && k < 120 ? (k - 110) * 9 : k >= 120 && k < 130 ? 85 : 2;
  const wLvl = water >= 90 ? 3 : water >= 70 ? 2 : water >= 30 ? 1 : 0;
  const hum = k >= 145 && k <= 165 ? 78 : 46 + Math.sin(k / 10) * 2;
  const sev = Math.max(sLvl, wLvl, hum >= 75 ? 1 : 0);
  let flags = FLAG.DHT_VALID;
  if (warm) flags |= FLAG.WARMUP;
  if (sLvl === 1) flags |= FLAG.SMOKE_WARNING;
  if (sLvl >= 2) flags |= FLAG.SMOKE_ALARM;
  if (water >= 30) flags |= FLAG.WATER_ALARM;
  if (hum >= 75) flags |= FLAG.HUMIDITY_ALARM;
  return {
    meta: { name: "Demo device", location: "Simulated", owner: "demo" },
    members: { demo: "owner" },
    status: { online: true, lastHeartbeat: now, intervalS: 10, rssi: -58, fw: "2.0.0-demo", uptime: t },
    telemetry: { latest: { v: 2, deviceId: "demo", seq: t, uptime: t, severity: sev, flags, warmupRemaining: warm, muted: false,
      smoke: { raw: smoke }, water: { pct: water }, climate: { valid: true, temperature: Math.round((24.5 + Math.sin(k / 20)) * 10) / 10, humidity: Math.round(hum) }, serverTs: now } },
    config: { actual: { revision: 1, smokeWarn: 850, smokeDanger: 1100, smokeCritical: 2000 } },
  };
}

export function useDemo() {
  const [t, setT] = useState(0);
  useEffect(() => { const i = setInterval(() => setT((x) => x + 1), 1000); return () => clearInterval(i); }, []);
  return demoRecord(t, Date.now());
}
