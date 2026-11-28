import { CartesianGrid, Line, LineChart, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { useI18n } from "../lib/i18n";

export interface Point { t: number; v: number | null }

export function TimeChart({ data, color, thresholds = [], unit = "", domain }: { data: Point[]; color: string; thresholds?: { v: number; color: string }[]; unit?: string; domain?: [number, number] }) {
  const { lang } = useI18n();
  const fmt = (t: number) => new Date(t).toLocaleString(lang === "ar" ? "ar-EG" : undefined, { month: "short", day: "numeric", hour: "2-digit", minute: "2-digit" });
  return (
    <div className="h-48 w-full" dir="ltr">
      <ResponsiveContainer>
        <LineChart data={data} margin={{ top: 8, right: 8, bottom: 0, left: -12 }}>
          <CartesianGrid strokeDasharray="3 3" stroke="currentColor" strokeOpacity={0.12} />
          <XAxis dataKey="t" type="number" domain={["dataMin", "dataMax"]} tickFormatter={fmt} tick={{ fontSize: 11 }} stroke="currentColor" strokeOpacity={0.4} reversed={lang === "ar"} />
          <YAxis domain={domain ?? ["auto", "auto"]} tick={{ fontSize: 11 }} stroke="currentColor" strokeOpacity={0.4} orientation={lang === "ar" ? "right" : "left"} />
          <Tooltip labelFormatter={(t) => fmt(Number(t))} formatter={(v) => [`${v}${unit}`, ""]} contentStyle={{ borderRadius: 12, fontSize: 12 }} />
          {thresholds.map((th) => <ReferenceLine key={th.v} y={th.v} stroke={th.color} strokeDasharray="6 5" />)}
          <Line type="monotone" dataKey="v" stroke={color} strokeWidth={2.2} dot={false} connectNulls={false} isAnimationActive={false} />
        </LineChart>
      </ResponsiveContainer>
    </div>
  );
}
