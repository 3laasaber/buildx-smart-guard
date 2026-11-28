import { useMemo, useState } from "react";
import { Link } from "react-router-dom";
import type { User } from "firebase/auth";
import { limitToLast, orderByChild, query, ref, update } from "firebase/database";
import { db } from "../lib/firebase";
import { useValue } from "../lib/useDb";
import { useI18n } from "../lib/i18n";
import { Button, Card, Notice, Spinner, sevDot, sevText } from "../components/ui";

export default function Notifications({ user }: { user: User }) {
  const { t } = useI18n();
  const q = useMemo(() => (db ? query(ref(db, `notifications/${user.uid}`), orderByChild("ts"), limitToLast(300)) : null), [user.uid]);
  const { value, error } = useValue<Record<string, any>>(q, [user.uid]);
  const [sev, setSev] = useState(-1);
  const [sensor, setSensor] = useState("all");
  const [unreadOnly, setUnreadOnly] = useState(false);
  if (value === undefined) return <div className="p-8 flex justify-center"><Spinner /></div>;
  const all = Object.entries(value ?? {}).map(([k, v]) => ({ k, ...v })).sort((a, b) => b.ts - a.ts);
  const sensorOf = (type: string) => type.startsWith("smoke") ? "smoke" : type === "water_leak" ? "water" : type.startsWith("high_") ? "climate" : type.startsWith("device_") ? "connectivity" : "system";
  const isRecovery = (type: string) => type === "recovered" || type === "device_reconnected";
  const list = all.filter((n) => (!unreadOnly || !n.read) && (sensor === "all" || sensorOf(n.type) === sensor) &&
    (sev === -1 || (sev === 0 ? isRecovery(n.type) : n.severity === sev && !isRecovery(n.type))));
  const unread = all.filter((n) => !n.read).length;
  const markAll = () => db && update(ref(db), Object.fromEntries(all.filter((n) => !n.read).map((n) => [`notifications/${user.uid}/${n.k}/read`, true])));
  return (
    <div className="p-4 md:p-8 max-w-3xl mx-auto">
      <div className="flex items-center"><h1 className="text-2xl font-semibold flex-1">{t("notifications")}</h1>
        {unread > 0 && <Button variant="ghost" onClick={markAll}>{t("markAllRead")}</Button>}</div>
      <div className="mt-2"><Notice tone="info">{t("pushNote")}</Notice></div>
      {error && <Notice tone="danger">{error}</Notice>}
      <div className="flex flex-wrap gap-2 mt-3">
        <Button variant={unreadOnly ? "primary" : "secondary"} onClick={() => setUnreadOnly(!unreadOnly)}>{t("unread")} ({unread})</Button>
        {[[-1, "all"], [3, "CRITICAL"], [2, "DANGER"], [1, "WARNING"], [0, "recovery"]].map(([v, l]) => (
          <Button key={String(v)} variant={sev === v ? "primary" : "secondary"} onClick={() => setSev(v as number)}>{t(String(l))}</Button>
        ))}
        <select className="min-h-11 rounded-xl border border-slate-300 dark:border-line bg-transparent px-3 text-sm" value={sensor} onChange={(e) => setSensor(e.target.value)} aria-label="sensor">
          {["all", "smoke", "water", "climate", "connectivity", "system"].map((s) => <option key={s} value={s}>{s}</option>)}
        </select>
      </div>
      <div className="space-y-2 mt-4">
        {list.length === 0 && <p className="text-slate-500 dark:text-bluegray">{t("noNotifications")}</p>}
        {list.map((n) => (
          <Link key={n.k} to={`/device/${n.deviceId}`} onClick={() => db && !n.read && update(ref(db, `notifications/${user.uid}/${n.k}`), { read: true })}>
            <Card className="flex gap-3 hover:ring-2 ring-emerald/40">
              <span className={`mt-1.5 w-2.5 h-2.5 rounded-full shrink-0 ${isRecovery(n.type) ? "bg-emerald" : sevDot(n.severity)}`} />
              <div className="flex-1">
                <div className={`text-sm ${n.read ? "" : "font-bold"}`}>{n.title}</div>
                <div className="text-xs text-slate-500 dark:text-bluegray">{n.deviceName} · {new Date(n.ts).toLocaleString()}</div>
                <div className="text-sm whitespace-pre-line mt-1">{n.body}</div>
              </div>
              {!isRecovery(n.type) && <span className={`text-xs font-semibold ${sevText(n.severity)}`}>{t(["NORMAL", "WARNING", "DANGER", "CRITICAL"][n.severity] ?? "")}</span>}
            </Card>
          </Link>
        ))}
      </div>
    </div>
  );
}
