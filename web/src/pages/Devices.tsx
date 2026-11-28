import { Link } from "react-router-dom";
import type { User } from "firebase/auth";
import { useNow, useValue } from "../lib/useDb";
import { useAgo, useI18n } from "../lib/i18n";
import { serverNow } from "../lib/firebase";
import { evaluate, isOnline, parseTelemetry } from "../lib/protocol";
import { Card, Pill, Spinner, stateColor } from "../components/ui";

export default function Devices({ user }: { user: User }) {
  const { t } = useI18n();
  const { value: ids, error } = useValue<Record<string, string>>(`userDevices/${user.uid}`);
  if (ids === undefined) return <div className="p-8 flex justify-center"><Spinner /></div>;
  const list = Object.entries(ids ?? {});
  return (
    <div className="p-4 md:p-8 max-w-5xl mx-auto">
      <h1 className="text-2xl font-semibold">{t("devices")}</h1>
      {error && <p className="text-danger text-sm">{error}</p>}
      {list.length === 0 ? (
        <Card className="mt-6 text-center py-10">
          <div className="text-lg font-semibold">{t("noDevices")}</div>
          <p className="text-sm text-slate-500 dark:text-bluegray mt-2 max-w-md mx-auto">{t("noDevicesBody")}</p>
          <Link to="/demo" className="inline-block mt-4 text-emerald-700 dark:text-emerald font-semibold">{t("openDemo")}</Link>
        </Card>
      ) : (
        <div className="grid gap-3 mt-4 sm:grid-cols-2 lg:grid-cols-3">
          {list.map(([id, role]) => <DeviceCard key={id} id={id} role={role} />)}
        </div>
      )}
    </div>
  );
}

function DeviceCard({ id, role }: { id: string; role: string }) {
  const { t } = useI18n(); const ago = useAgo(); useNow();
  const { value: d, error } = useValue<any>(`devices/${id}`);
  if (d === undefined) return <Card><Spinner /></Card>;
  if (!d || error) return <Card><div className="font-semibold">{id}</div><div className="text-sm text-slate-500">{error ?? t("error")}</div></Card>;
  const now = serverNow();
  const tel = parseTelemetry(d.telemetry?.latest);
  const online = isOnline(d.status?.online, d.status?.lastHeartbeat, d.status?.intervalS, now);
  const st = evaluate(tel, online, now, d.status?.intervalS);
  const show = st.fresh ? tel : null;
  return (
    <Link to={`/device/${id}`}>
      <Card className="hover:ring-2 ring-emerald/50 transition">
        <div className="flex items-start gap-3">
          <div className="flex-1">
            <div className="font-semibold">{d.meta?.name ?? id}</div>
            <div className="text-xs text-slate-500 dark:text-bluegray">{[d.meta?.location, t(role)].filter(Boolean).join(" · ")}</div>
          </div>
          <Pill className={stateColor[st.state]}>{t(st.state)}</Pill>
        </div>
        <div className="grid grid-cols-4 gap-2 mt-4 text-sm num">
          <div><div className="text-xs text-slate-500 dark:text-bluegray">{t("smoke")}</div>{show?.smokeRaw ?? "—"}</div>
          <div><div className="text-xs text-slate-500 dark:text-bluegray">{t("water")}</div>{show?.waterPct != null ? `${show.waterPct}%` : "—"}</div>
          <div><div className="text-xs text-slate-500 dark:text-bluegray">{t("temperature")}</div>{show?.temperature != null ? `${show.temperature.toFixed(1)}°` : "—"}</div>
          <div><div className="text-xs text-slate-500 dark:text-bluegray">{t("humidity")}</div>{show?.humidity != null ? `${Math.round(show.humidity)}%` : "—"}</div>
        </div>
        <div className="text-xs text-slate-500 dark:text-bluegray mt-3">{t("lastUpdate")}: {ago(tel?.serverTs ? now - tel.serverTs : null)}</div>
      </Card>
    </Link>
  );
}
