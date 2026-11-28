import { useEffect, useMemo, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import type { User } from "firebase/auth";
import { endAt, get, limitToLast, orderByChild, push, query, ref, remove, serverTimestamp, set, startAt, update } from "firebase/database";
import { db, serverNow } from "../lib/firebase";
import { useNow, useValue } from "../lib/useDb";
import { useAgo, useI18n } from "../lib/i18n";
import { useDemo } from "../lib/demo";
import {
  buildCommand, commandStatus, DEMO_THRESHOLDS, evaluate, FIELDS, FLAG, isOnline, mapHistory, parseTelemetry, stats, toCsv, validateConfig,
  type CommandType, type HistoryRow,
} from "../lib/protocol";
import { Button, Card, DemoBanner, Field, Metric, Notice, Pill, SectionTitle, Spinner, StatusBanner, inputCls, sevDot, sevText } from "../components/ui";
import { TimeChart } from "../components/Chart";

type Tab = "live" | "history" | "controls" | "alerts" | "manage";

export default function DeviceDetail({ user, demo = false }: { user: User | null; demo?: boolean }) {
  const { id = "demo" } = useParams();
  const { t } = useI18n();
  const [tab, setTab] = useState<Tab>(() => (new URLSearchParams(location.search).get("tab") as Tab) || "live");
  const demoRec = useDemo();
  const live = useValue<any>(demo ? null : `devices/${id}`);
  const d = demo ? demoRec : live.value;
  if (!demo && d === undefined) return <div className="p-8 flex justify-center"><Spinner /></div>;
  if (!d) return <div className="p-8"><Notice tone="danger">{live.error ?? t("error")}</Notice></div>;
  const isOwner = !demo && !!user && d.meta?.owner === user.uid;
  const tabs: Tab[] = demo ? ["live", "history"] : ["live", "history", "controls", "alerts", "manage"];
  return (
    <div>
      {demo && <DemoBanner />}
      <div className="p-4 md:p-8 max-w-5xl mx-auto">
        <Link to="/" className="text-sm text-slate-500 dark:text-bluegray">← {t("back")}</Link>
        <h1 className="text-2xl font-semibold mt-1">{d.meta?.name ?? id}</h1>
        <div className="text-sm text-slate-500 dark:text-bluegray">{[d.meta?.location, id].filter(Boolean).join(" · ")}</div>
        <div className="flex gap-1 mt-4 overflow-x-auto border-b border-slate-200 dark:border-line" role="tablist">
          {tabs.map((x) => (
            <button key={x} role="tab" aria-selected={tab === x} onClick={() => setTab(x)}
              className={`min-h-11 px-4 text-sm font-semibold border-b-2 -mb-px ${tab === x ? "border-emerald text-emerald-700 dark:text-emerald" : "border-transparent text-slate-500 dark:text-bluegray"}`}>{t(x)}</button>
          ))}
        </div>
        <div className="mt-4">
          {tab === "live" && <LiveTab d={d} id={id} user={user} isOwner={isOwner} demo={demo} />}
          {tab === "history" && <HistoryTab id={id} demo={demo} name={d.meta?.name ?? id} />}
          {tab === "controls" && user && <ControlsTab d={d} id={id} user={user} isOwner={isOwner} />}
          {tab === "alerts" && <AlertsTab id={id} />}
          {tab === "manage" && user && <ManageTab d={d} id={id} user={user} isOwner={isOwner} />}
        </div>
        <p className="text-xs text-slate-500 dark:text-bluegray mt-8">{t("disclaimer")}</p>
      </div>
    </div>
  );
}

// ------------------------------------------------------------------ live
function LiveTab({ d, id, user, isOwner, demo }: { d: any; id: string; user: User | null; isOwner: boolean; demo: boolean }) {
  const { t } = useI18n(); const ago = useAgo(); useNow();
  const now = demo ? Date.now() : serverNow();
  const tel = parseTelemetry(d.telemetry?.latest);
  const online = isOnline(d.status?.online, d.status?.lastHeartbeat, d.status?.intervalS, now);
  const { state, fresh } = evaluate(tel, online, now, d.status?.intervalS);
  const age = tel?.serverTs ? now - tel.serverTs : null;
  const title = state === "NORMAL" ? t("systemNormal") : t(state);
  const sub = state === "WARMUP" ? t("sub_WARMUP", { s: tel?.warmupRemaining ?? 0 })
    : ["STALE", "DISCONNECTED", "CONNECTING", "SENSOR_ERROR"].includes(state) ? t(`sub_${state}`)
    : tel?.muted ? t("sub_muted") : t("sub_live", { ago: ago(age) });
  const conds: string[] = [];
  if (tel) {
    if (tel.flags & FLAG.SMOKE_WARNING) conds.push("c_smokeWarn");
    if (tel.flags & FLAG.SMOKE_ALARM) conds.push("c_smokeAlarm");
    if (tel.flags & FLAG.WATER_ALARM) conds.push("c_water");
    if (tel.flags & FLAG.HUMIDITY_ALARM) conds.push("c_humidity");
    if (tel.v >= 2 && tel.flags & FLAG.TEMP_ALARM) conds.push("c_temp");
    if (tel.flags & FLAG.WARMUP) conds.push("c_warmup");
    if (!tel.dhtValid) conds.push("c_dht");
    if (tel.muted) conds.push("c_muted");
  }
  const [cmd, setCmd] = useState<{ id: string; expiresAt: number; written: boolean | null; error?: boolean; online: boolean } | null>(null);
  const ack = useValue<any>(cmd && !demo ? `acks/${id}/${cmd.id}` : null, [cmd?.id]);
  async function sendMute(type: CommandType) {
    if (!db || !user) return;
    const c = buildCommand(id, type, serverNow(), user.uid);
    setCmd({ id: c.id, expiresAt: c.expiresAt, written: null, online });
    try {
      await update(ref(db), { [`commands/${id}/${c.id}`]: c, [`rateLimits/${user.uid}/lastCommand`]: serverTimestamp() });
      setCmd((x) => (x ? { ...x, written: true } : x));
    } catch { setCmd((x) => (x ? { ...x, error: true } : x)); }
  }
  const status = cmd ? commandStatus({ written: cmd.written, error: cmd.error, deviceOnlineAtSend: cmd.online, ack: ack.value, now, expiresAt: cmd.expiresAt }) : null;
  return (
    <div>
      <StatusBanner state={state} title={title} subtitle={sub} />
      <div className="grid grid-cols-2 md:grid-cols-4 gap-3 mt-4">
        <Metric label={t("smoke")} value={tel?.smokeRaw?.toString() ?? "—"} unit="RAW" caption={fresh ? t("rawNotPpm") : t("lastKnown")} dim={!fresh}
          accent={fresh && tel && tel.flags & FLAG.SMOKE_ALARM ? "text-danger" : fresh && tel && tel.flags & (FLAG.SMOKE_WARNING | FLAG.WARMUP) ? "text-amber-600 dark:text-amber" : ""} />
        <Metric label={t("water")} value={tel?.waterPct?.toString() ?? "—"} unit="%" dim={!fresh} accent={fresh && tel && tel.flags & FLAG.WATER_ALARM ? sevText(tel.severity) : ""} />
        <Metric label={t("temperature")} value={tel?.temperature != null ? tel.temperature.toFixed(1) : "—"} unit="°C" dim={!fresh} />
        <Metric label={t("humidity")} value={tel?.humidity != null ? Math.round(tel.humidity).toString() : "—"} unit="%" dim={!fresh} />
      </div>
      <SectionTitle>{t("conditions")}</SectionTitle>
      {!fresh ? <p className="text-sm text-slate-500 dark:text-bluegray">{t("unknownStale")}</p>
        : conds.length === 0 ? <p className="text-sm text-slate-500 dark:text-bluegray">{t("noAlarms")}</p>
        : <div className="flex flex-wrap gap-2">{conds.map((c) => <Pill key={c} className={c === "c_smokeAlarm" || c === "c_water" ? "bg-danger/20 text-danger" : c === "c_muted" ? "bg-slate-500/20" : "bg-amber/20 text-amber-700 dark:text-amber"}>{t(c)}</Pill>)}</div>}
      {!demo && isOwner && (
        <>
          <SectionTitle>{t("muteWarning")}</SectionTitle>
          <Card>
            <p className="text-sm text-slate-500 dark:text-bluegray">{t("muteRule")}</p>
            <div className="flex gap-2 mt-3">
              <Button disabled={!fresh || tel?.severity !== 1 || tel?.muted} onClick={() => sendMute("mute")}>{t("muteWarning")}</Button>
              <Button variant="secondary" disabled={!fresh || !tel?.muted} onClick={() => sendMute("unmute")}>{t("unmute")}</Button>
            </div>
            {status && <p className="text-sm mt-2">{t(`cmd_${status}`)}{ack.value?.reason ? ` · ${ack.value.reason}` : ""}</p>}
          </Card>
        </>
      )}
      <SectionTitle>{t("method")}</SectionTitle>
      <Card className="grid grid-cols-2 gap-y-2 text-sm">
        <span className="text-slate-500 dark:text-bluegray">{t("cloud")}</span><span>{online ? t("online") : t("offline")}</span>
        <span className="text-slate-500 dark:text-bluegray">{t("lastUpdate")}</span><span>{ago(age)}</span>
        <span className="text-slate-500 dark:text-bluegray">{t("wifiSignal")}</span><span className="num" dir="ltr">{d.status?.rssi != null ? `${d.status.rssi} dBm` : "—"}</span>
        <span className="text-slate-500 dark:text-bluegray">{t("uptime")}</span><span className="num" dir="ltr">{tel?.uptime != null ? fmtUptime(tel.uptime) : "—"}</span>
        <span className="text-slate-500 dark:text-bluegray">{t("firmware")}</span><span dir="ltr">{d.status?.fw ?? "—"}</span>
      </Card>
    </div>
  );
}

function fmtUptime(s: number) {
  const d = Math.floor(s / 86400), h = Math.floor((s % 86400) / 3600), m = Math.floor((s % 3600) / 60), x = s % 60;
  const hms = [h, m, x].map((n) => String(n).padStart(2, "0")).join(":");
  return d ? `${d}d ${hms}` : hms;
}

// ------------------------------------------------------------------ history
const dateCls = "min-h-11 rounded-xl border border-slate-300 dark:border-line bg-white dark:bg-navy px-3 text-sm";
const RANGES = { hour: 3_600_000, day: 86_400_000, week: 7 * 86_400_000, month: 30 * 86_400_000 } as const;

function HistoryTab({ id, demo, name }: { id: string; demo: boolean; name: string }) {
  const { t } = useI18n();
  const [range, setRange] = useState<keyof typeof RANGES>("day");
  const [custom, setCustom] = useState<{ from: string; to: string }>({ from: "", to: "" });
  const [rows, setRows] = useState<HistoryRow[] | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [span, setSpan] = useState<[number, number]>([0, 0]);

  async function load(from: number, to: number) {
    setRows(null); setErr(null); setSpan([from, to]);
    if (demo || !db) { setRows(demoHistory(from, to)); return; }
    try {
      const out: HistoryRow[] = [];
      const days: number[] = [];
      for (let day = Math.floor(from / 86_400_000); day <= Math.floor(to / 86_400_000); day++) days.push(day);
      for (const day of days.slice(-30)) {
        const snap = await get(query(ref(db, `telemetryHistory/${id}/d${day % 30}`), orderByChild("t"), startAt(from), endAt(to)));
        snap.forEach((c) => { const r = mapHistory(c.val()); if (r && r.t >= from && r.t <= to) out.push(r); });
      }
      setRows(out.sort((a, b) => a.t - b.t));
    } catch (e: any) { setErr(e?.message ?? "error"); setRows([]); }
  }
  useEffect(() => { const now = demo ? Date.now() : serverNow(); load(now - RANGES[range], now); /* eslint-disable-next-line */ }, [range, id]);

  const s = useMemo(() => rows ? { smoke: stats(rows.map((r) => r.s)), water: stats(rows.map((r) => r.w)), temp: stats(rows.map((r) => r.tc)), hum: stats(rows.map((r) => r.h)) } : null, [rows]);
  function download() {
    if (!rows) return;
    const blob = new Blob([toCsv(rows)], { type: "text/csv" });
    const a = document.createElement("a"); a.href = URL.createObjectURL(blob);
    a.download = `smartguard-${id}-${new Date().toISOString().slice(0, 10)}.csv`; a.click(); URL.revokeObjectURL(a.href);
  }
  async function share() {
    if (!rows || !s) return;
    const text = `BuildX Smart Guard — ${name}\n${new Date(span[0]).toLocaleString()} → ${new Date(span[1]).toLocaleString()}\nSamples: ${rows.length}\nSmoke RAW: ${s.smoke ? `${s.smoke.min}–${s.smoke.max} (avg ${Math.round(s.smoke.avg)})` : "—"}\nAlarm samples: ${rows.filter((r) => r.sev > 0).length}\n${t("disclaimer")}`;
    const file = new File([toCsv(rows)], `smartguard-${id}.csv`, { type: "text/csv" });
    if (navigator.canShare?.({ files: [file] })) await navigator.share({ title: "BuildX Smart Guard report", text, files: [file] }).catch(() => {});
    else { await navigator.clipboard?.writeText(text).catch(() => {}); download(); }
  }
  return (
    <div>
      <div className="flex flex-wrap gap-2 items-end">
        {(Object.keys(RANGES) as (keyof typeof RANGES)[]).map((r) => (
          <Button key={r} variant={range === r ? "primary" : "secondary"} onClick={() => setRange(r)}>{t(r)}</Button>
        ))}
        <input type="date" className={dateCls} aria-label={t("from")} value={custom.from} onChange={(e) => setCustom({ ...custom, from: e.target.value })} />
        <input type="date" className={dateCls} aria-label={t("to")} value={custom.to} onChange={(e) => setCustom({ ...custom, to: e.target.value })} />
        <Button variant="secondary" disabled={!custom.from || !custom.to} onClick={() => load(new Date(custom.from).getTime(), new Date(custom.to).getTime() + 86_399_999)}>{t("apply")}</Button>
        <div className="flex-1" />
        <Button variant="secondary" disabled={!rows?.length} onClick={download}>{t("exportCsv")}</Button>
        <Button variant="secondary" disabled={!rows?.length} onClick={share}>{t("shareReport")}</Button>
      </div>
      {err && <div className="mt-3"><Notice tone="danger">{err}</Notice></div>}
      {rows === null ? <div className="p-8 flex justify-center"><Spinner /></div> : rows.length === 0 ? <p className="mt-6 text-slate-500 dark:text-bluegray">{t("noHistory")}</p> : (
        <div className="grid md:grid-cols-2 gap-3 mt-4">
          <ChartCard title={`${t("smoke")} (RAW)`} data={rows.map((r) => ({ t: r.t, v: r.s }))} color="#FFB547" st={s!.smoke}
            thresholds={[{ v: DEMO_THRESHOLDS.smoke[0], color: "#FFB547" }, { v: DEMO_THRESHOLDS.smoke[1], color: "#EF4444" }, { v: DEMO_THRESHOLDS.smoke[2], color: "#DC2626" }]} />
          <ChartCard title={`${t("water")} (%)`} data={rows.map((r) => ({ t: r.t, v: r.w }))} color="#35D6A6" st={s!.water} domain={[0, 100]}
            thresholds={DEMO_THRESHOLDS.water.map((v, i) => ({ v, color: ["#FFB547", "#EF4444", "#DC2626"][i] }))} />
          <ChartCard title={`${t("temperature")} (°C)`} data={rows.map((r) => ({ t: r.t, v: r.tc }))} color="#6EA8FE" st={s!.temp} thresholds={[{ v: DEMO_THRESHOLDS.temperature, color: "#FFB547" }]} />
          <ChartCard title={`${t("humidity")} (%)`} data={rows.map((r) => ({ t: r.t, v: r.h }))} color="#9B8CFF" st={s!.hum} domain={[0, 100]} thresholds={[{ v: DEMO_THRESHOLDS.humidity, color: "#FFB547" }]} />
        </div>
      )}
      <p className="text-xs text-slate-500 dark:text-bluegray mt-3">{t("thresholdsNote")}</p>
    </div>
  );
}

function ChartCard({ title, data, color, st, thresholds, domain }: { title: string; data: { t: number; v: number | null }[]; color: string; st: ReturnType<typeof stats>; thresholds: { v: number; color: string }[]; domain?: [number, number] }) {
  const { t } = useI18n();
  return (
    <Card>
      <div className="font-semibold mb-2">{title}</div>
      <TimeChart data={data} color={color} thresholds={thresholds} domain={domain} />
      <div className="flex gap-5 text-sm mt-2 num">
        <span><span className="text-xs text-slate-500 dark:text-bluegray">{t("min")} </span>{st ? st.min.toFixed(1) : "—"}</span>
        <span><span className="text-xs text-slate-500 dark:text-bluegray">{t("avg")} </span>{st ? st.avg.toFixed(1) : "—"}</span>
        <span><span className="text-xs text-slate-500 dark:text-bluegray">{t("max")} </span>{st ? st.max.toFixed(1) : "—"}</span>
        <span className="text-xs text-slate-500 dark:text-bluegray ms-auto">{st?.count ?? 0} {t("samples")}</span>
      </div>
    </Card>
  );
}

function demoHistory(from: number, to: number): HistoryRow[] {
  const out: HistoryRow[] = []; const step = Math.max(60_000, Math.floor((to - from) / 300));
  for (let x = from; x <= to; x += step) {
    const k = x / step;
    const s = 660 + Math.round(Math.sin(k / 9) * 30) + (k % 97 < 6 ? 900 : 0);
    out.push({ t: x, sev: s >= 1100 ? 2 : s >= 850 ? 1 : 0, s, w: k % 150 < 4 ? 40 : 2, tc: 24 + Math.sin(k / 40) * 2, h: 46 + Math.sin(k / 25) * 6 });
  }
  return out;
}

// ------------------------------------------------------------------ controls
function ControlsTab({ d, id, user, isOwner }: { d: any; id: string; user: User; isOwner: boolean }) {
  const { t } = useI18n(); useNow();
  const current: Record<string, number> = Object.fromEntries(Object.entries(d.config?.actual ?? {}).filter(([k, v]) => typeof v === "number" && k !== "revision" && k !== "updatedAt")) as any;
  const revision: number | undefined = d.config?.actual?.revision;
  const [edits, setEdits] = useState<Record<string, string>>({});
  const [cmd, setCmd] = useState<{ id: string; type: string; expiresAt: number; written: boolean | null; error?: boolean; online: boolean } | null>(null);
  const ack = useValue<any>(cmd ? `acks/${id}/${cmd.id}` : null, [cmd?.id]);
  const now = serverNow();
  const online = isOnline(d.status?.online, d.status?.lastHeartbeat, d.status?.intervalS, now);
  const changes: Record<string, number> = {};
  for (const [k, v] of Object.entries(edits)) { const n = Number(v); if (v !== "" && Number.isFinite(n) && current[k] !== n) changes[k] = Math.trunc(n); }
  const problem = validateConfig(current, changes);
  const status = cmd ? commandStatus({ written: cmd.written, error: cmd.error, deviceOnlineAtSend: cmd.online, ack: ack.value, now, expiresAt: cmd.expiresAt }) : null;
  const busy = status === "sending" || status === "pending";

  async function send(type: CommandType, payload?: Record<string, number>) {
    if (!db) return;
    const c = buildCommand(id, type, serverNow(), user.uid, payload, type === "config_set" ? revision : undefined);
    setCmd({ id: c.id, type, expiresAt: c.expiresAt, written: null, online });
    try {
      const auditKey = push(ref(db, `audit/${id}`)).key!;
      await update(ref(db), {
        [`commands/${id}/${c.id}`]: c, [`rateLimits/${user.uid}/lastCommand`]: serverTimestamp(),
        [`audit/${id}/${auditKey}`]: { by: user.uid, action: `send:${type}`, at: serverTimestamp() },
      });
      setCmd((x) => (x ? { ...x, written: true } : x));
    } catch { setCmd((x) => (x ? { ...x, error: true } : x)); }
  }
  if (!isOwner) return <Notice tone="info">{t("ownerOnly")}</Notice>;
  return (
    <div>
      <Notice tone="info">{t("controlsNote")}</Notice>
      {status && (
        <div className="mt-3"><Notice tone={status === "applied" ? "ok" : status === "rejected" || status === "failed" || status === "timeout" ? "danger" : "warn"}>
          <b>{t(`cmd_${status}`)}</b> · {cmd?.type}{ack.value?.reason ? ` · ${ack.value.reason}` : ""}
        </Notice></div>
      )}
      {revision !== undefined && <p className="text-xs text-slate-500 dark:text-bluegray mt-2">rev {revision}</p>}
      {(["smoke", "water", "climate", "buzzer", "sampling", "cloud"] as const).map((g) => (
        <div key={g}>
          <SectionTitle>{t(`g_${g}`)}</SectionTitle>
          <Card className="grid sm:grid-cols-2 gap-3">
            {FIELDS.filter((f) => f.group === g).map((f) => {
              const val = edits[f.key] ?? (current[f.key] !== undefined ? String(current[f.key]) : "");
              const n = Number(val); const bad = val !== "" && (!Number.isFinite(n) || n < f.min || n > f.max);
              return (
                <Field key={f.key} label={`${f.key} (${f.unit})`} hint={t("allowed", { a: f.min, b: f.max })}>
                  <input className={`${inputCls} ${bad || problem?.field === f.key ? "border-danger" : ""}`} inputMode="numeric" value={val}
                    onChange={(e) => setEdits({ ...edits, [f.key]: e.target.value.replace(/[^0-9]/g, "").slice(0, 5) })} />
                </Field>
              );
            })}
          </Card>
        </div>
      ))}
      {problem && Object.keys(changes).length > 0 && <div className="mt-3"><Notice tone="danger">{t(`p_${problem.problem}`)}</Notice></div>}
      <div className="flex gap-2 mt-4 flex-wrap">
        <Button disabled={!Object.keys(changes).length || !!problem || busy} onClick={() => send("config_set", changes)}>{t("applyChanges", { n: Object.keys(changes).length })}</Button>
        <Button variant="secondary" onClick={() => setEdits({})}>{t("discard")}</Button>
        <div className="flex-1" />
        <Button variant="secondary" disabled={busy} onClick={() => send("led_test")}>{t("ledTest")}</Button>
        <Button variant="secondary" disabled={busy} onClick={() => send("buzzer_test")}>{t("buzzerTest")}</Button>
        <Button variant="secondary" disabled={busy} onClick={() => { if (confirm(t("confirmDefaults"))) { setEdits({}); send("config_defaults"); } }}>{t("restoreDefaults")}</Button>
      </div>
      <p className="text-xs text-slate-500 dark:text-bluegray mt-3">{t("calibrationNote")}</p>
    </div>
  );
}

// ------------------------------------------------------------------ alerts
function AlertsTab({ id }: { id: string }) {
  const { t } = useI18n();
  const q = useMemo(() => (db ? query(ref(db, `alerts/${id}`), orderByChild("ts"), limitToLast(200)) : null), [id]);
  const { value, error } = useValue<Record<string, any>>(q, [id]);
  if (value === undefined) return <Spinner />;
  const list = Object.entries(value ?? {}).map(([k, v]) => ({ k, ...v })).sort((a, b) => b.ts - a.ts);
  return (
    <div>
      <SectionTitle>{t("alarmTimeline")}</SectionTitle>
      {error && <Notice tone="danger">{error}</Notice>}
      {list.length === 0 && <p className="text-sm text-slate-500 dark:text-bluegray">{t("noAlarmsRecorded")}</p>}
      <Card className="divide-y divide-slate-200 dark:divide-line p-0">
        {list.map((a) => (
          <div key={a.k} className="flex items-center gap-3 px-4 py-3">
            <span className={`w-2.5 h-2.5 rounded-full ${sevDot(a.severity)}`} />
            <div className="flex-1">
              <div className="text-sm font-medium">{a.type.replace(/_/g, " ")}</div>
              <div className="text-xs text-slate-500 dark:text-bluegray">{new Date(a.ts).toLocaleString()}{a.smokeRaw != null && a.type.startsWith("smoke") ? ` · RAW ${a.smokeRaw}` : ""}{a.waterPct != null && a.type === "water_leak" ? ` · ${a.waterPct}%` : ""}</div>
            </div>
            <span className={`text-xs font-semibold ${sevText(a.severity)}`}>{t(["NORMAL", "WARNING", "DANGER", "CRITICAL"][a.severity] ?? "NORMAL")}</span>
          </div>
        ))}
      </Card>
    </div>
  );
}

// ------------------------------------------------------------------ manage
function ManageTab({ d, id, user, isOwner }: { d: any; id: string; user: User; isOwner: boolean }) {
  const { t } = useI18n();
  const nav = useNavigate();
  const [name, setName] = useState(d.meta?.name ?? "");
  const [room, setRoom] = useState(d.meta?.location ?? "");
  const [msg, setMsg] = useState<string | null>(null);
  const [invite, setInvite] = useState<string | null>(null);
  const run = async (f: () => Promise<unknown>, ok = t("saved")) => { try { await f(); setMsg(ok); } catch { setMsg(t("error")); } };
  async function createInvite() {
    const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    const bytes = crypto.getRandomValues(new Uint8Array(12));
    const code = Array.from(bytes, (b) => alphabet[b % alphabet.length]).join("");
    await run(() => set(ref(db!, `shareInvites/${id}/${code}`), { role: "viewer", createdBy: user.uid, expiresAt: serverNow() + 86_400_000 }));
    setInvite(code);
  }
  return (
    <div className="space-y-4">
      {msg && <Notice tone="ok">{msg}</Notice>}
      {isOwner && (
        <Card className="space-y-3">
          <div className="font-semibold">{t("rename")}</div>
          <Field label={t("deviceName")}><input className={inputCls} value={name} maxLength={40} onChange={(e) => setName(e.target.value)} /></Field>
          <Field label={t("room")}><input className={inputCls} value={room} maxLength={40} onChange={(e) => setRoom(e.target.value)} /></Field>
          <Button disabled={!name.trim()} onClick={() => run(() => update(ref(db!, `devices/${id}/meta`), { name: name.trim(), location: room.trim() }))}>{t("save")}</Button>
        </Card>
      )}
      {isOwner && (
        <Card className="space-y-3">
          <div className="font-semibold">{t("sharing")}</div>
          <p className="text-sm text-slate-500 dark:text-bluegray">{t("sharingDesc")}</p>
          <Button variant="secondary" onClick={createInvite}>{t("createInvite")}</Button>
          {invite && <div className="text-sm num">{t("deviceId")}: <b>{id}</b><br />{t("inviteCode")}: <b>{invite}</b></div>}
        </Card>
      )}
      <Card>
        <div className="font-semibold mb-2">{t("members")}</div>
        {Object.entries(d.members ?? {}).map(([uid, role]) => (
          <div key={uid} className="flex items-center gap-2 py-2">
            <div className="flex-1 text-sm">{uid === user.uid ? t("you") : `${uid.slice(0, 10)}…`} <span className="text-slate-500 dark:text-bluegray">· {t(String(role))}</span></div>
            {isOwner && uid !== user.uid && (
              <>
                <Button variant="ghost" onClick={() => confirm(t("confirmTransfer")) && run(() => update(ref(db!), {
                  [`devices/${id}/meta/owner`]: uid, [`devices/${id}/members/${uid}`]: "owner", [`devices/${id}/members/${user.uid}`]: "viewer", [`userDevices/${user.uid}/${id}`]: "viewer",
                }))}>{t("makeOwner")}</Button>
                <Button variant="ghost" onClick={() => run(() => update(ref(db!), { [`devices/${id}/members/${uid}`]: null, [`userDevices/${uid}/${id}`]: null }))}>{t("remove")}</Button>
              </>
            )}
          </div>
        ))}
      </Card>
      {isOwner ? (
        <Button variant="danger" onClick={async () => {
          if (!confirm(t("confirmRemove"))) return;
          await run(async () => {
            await remove(ref(db!, `alerts/${id}`)).catch(() => {});
            await remove(ref(db!, `telemetryHistory/${id}`)).catch(() => {});
            await remove(ref(db!, `devices/${id}`));
            await remove(ref(db!, `userDevices/${user.uid}/${id}`));
          });
          nav("/");
        }}>{t("removeDevice")}</Button>
      ) : (
        <Button variant="danger" onClick={async () => {
          if (!confirm(t("confirmLeave"))) return;
          await run(() => update(ref(db!), { [`devices/${id}/members/${user.uid}`]: null, [`userDevices/${user.uid}/${id}`]: null }));
          nav("/");
        }}>{t("leaveDevice")}</Button>
      )}
    </div>
  );
}
