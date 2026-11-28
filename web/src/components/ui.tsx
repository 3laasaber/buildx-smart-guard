import type { ReactNode, ButtonHTMLAttributes } from "react";
import type { DisplayState } from "../lib/protocol";
import { useI18n } from "../lib/i18n";

export const stateColor: Record<DisplayState, string> = {
  NORMAL: "bg-emerald text-navy", WARMUP: "bg-amber text-navy", WARNING: "bg-amber text-navy", SENSOR_ERROR: "bg-amber text-navy",
  DANGER: "bg-danger text-white", CRITICAL: "bg-critical text-white pulse-crit",
  STALE: "bg-slate-400 text-navy dark:bg-bluegray", DISCONNECTED: "bg-slate-400 text-navy dark:bg-bluegray", CONNECTING: "bg-slate-400 text-navy dark:bg-bluegray",
};
export const stateText: Record<DisplayState, string> = {
  NORMAL: "text-emerald-600 dark:text-emerald", WARMUP: "text-amber-600 dark:text-amber", WARNING: "text-amber-600 dark:text-amber", SENSOR_ERROR: "text-amber-600 dark:text-amber",
  DANGER: "text-danger", CRITICAL: "text-critical", STALE: "text-slate-500 dark:text-bluegray", DISCONNECTED: "text-slate-500 dark:text-bluegray", CONNECTING: "text-slate-500 dark:text-bluegray",
};
export const sevText = (s: number) => (s >= 3 ? "text-critical" : s === 2 ? "text-danger" : s === 1 ? "text-amber-600 dark:text-amber" : "text-emerald-600 dark:text-emerald");
export const sevDot = (s: number) => (s >= 3 ? "bg-critical" : s === 2 ? "bg-danger" : s === 1 ? "bg-amber" : "bg-emerald");

export function Card({ children, className = "" }: { children: ReactNode; className?: string }) {
  return <div className={`rounded-2xl bg-white dark:bg-charcoal border border-slate-200 dark:border-transparent p-4 ${className}`}>{children}</div>;
}

export function Button({ variant = "primary", className = "", ...p }: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: "primary" | "secondary" | "danger" | "ghost" }) {
  const v = {
    primary: "bg-emerald-600 dark:bg-emerald text-white dark:text-navy hover:opacity-90",
    secondary: "border border-slate-300 dark:border-line hover:bg-slate-50 dark:hover:bg-charcoal-2",
    danger: "bg-danger text-white hover:opacity-90",
    ghost: "hover:bg-slate-100 dark:hover:bg-charcoal-2",
  }[variant];
  return <button {...p} className={`min-h-11 rounded-xl px-4 font-semibold text-sm transition disabled:opacity-40 disabled:cursor-not-allowed ${v} ${className}`} />;
}

export function Pill({ children, className = "" }: { children: ReactNode; className?: string }) {
  return <span className={`inline-flex items-center rounded-full px-2.5 py-1 text-xs font-semibold ${className}`}>{children}</span>;
}

export function SectionTitle({ children, action }: { children: ReactNode; action?: ReactNode }) {
  return (
    <div className="flex items-center mt-6 mb-2">
      <h3 className="flex-1 text-xs font-semibold uppercase tracking-wider text-slate-500 dark:text-bluegray">{children}</h3>
      {action}
    </div>
  );
}

export function StatusBanner({ state, title, subtitle }: { state: DisplayState; title: string; subtitle: string }) {
  return (
    <div role="status" aria-live="polite" className={`rounded-2xl px-5 py-4 flex items-center gap-4 ${stateColor[state]}`}>
      <ShieldIcon className="w-9 h-9 shrink-0" />
      <div>
        <div className="text-xl font-bold">{title}</div>
        <div className="text-sm opacity-85">{subtitle}</div>
      </div>
    </div>
  );
}

export function Metric({ label, value, unit, caption, dim, accent = "" }: { label: string; value: string; unit?: string; caption?: string; dim?: boolean; accent?: string }) {
  return (
    <Card className={dim ? "opacity-55" : ""}>
      <div className="text-xs font-medium uppercase tracking-wider text-slate-500 dark:text-bluegray">{label}</div>
      <div className={`mt-2 text-3xl font-semibold num ${accent}`}>{value}<span className="text-sm font-medium text-slate-500 dark:text-bluegray ms-1">{unit}</span></div>
      {caption && <div className="text-xs text-slate-500 dark:text-bluegray mt-1">{caption}</div>}
    </Card>
  );
}

export function Notice({ children, tone = "warn" }: { children: ReactNode; tone?: "warn" | "danger" | "ok" | "info" }) {
  const c = { warn: "bg-amber/15 border-amber/40", danger: "bg-danger/10 border-danger/40", ok: "bg-emerald/12 border-emerald/40", info: "bg-slate-200/50 dark:bg-charcoal-2 border-transparent" }[tone];
  return <div className={`rounded-xl border px-3 py-2.5 text-sm ${c}`}>{children}</div>;
}

export function Field({ label, children, hint }: { label: string; children: ReactNode; hint?: string }) {
  return (
    <label className="block">
      <span className="text-sm font-medium">{label}</span>
      <div className="mt-1">{children}</div>
      {hint && <span className="text-xs text-slate-500 dark:text-bluegray">{hint}</span>}
    </label>
  );
}

export const inputCls = "w-full min-h-11 rounded-xl border border-slate-300 dark:border-line bg-white dark:bg-navy px-3 text-sm outline-none focus:border-emerald";

export function DemoBanner() {
  const { t } = useI18n();
  return <div className="bg-amber text-navy text-center text-sm font-semibold py-1.5 px-3">{t("demoBanner")}</div>;
}

export function Spinner() {
  return <div className="w-6 h-6 rounded-full border-2 border-emerald border-t-transparent animate-spin" aria-label="loading" />;
}

/** Project-specific shield + X mark (not an official BuildX HUE / Horus University logo). */
export function ShieldIcon({ className = "" }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 24" className={className} fill="none" stroke="currentColor" strokeWidth={1.8} strokeLinecap="round" strokeLinejoin="round" aria-hidden>
      <path d="M12 2.8 19.5 5.6v5.6c0 4.7-3.2 8.4-7.5 10.1C7.7 19.6 4.5 15.9 4.5 11.2V5.6Z" />
      <path d="M9.4 9 14.6 14.2M14.6 9 9.4 14.2" />
    </svg>
  );
}
