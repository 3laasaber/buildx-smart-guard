// Pure notification logic (no Firebase imports) so it can be unit tested with node:test.

export type AlertType =
  | "smoke_warning" | "smoke_danger" | "smoke_critical" | "water_leak" | "high_humidity"
  | "high_temperature" | "sensor_error" | "recovered" | "device_offline" | "device_reconnected";

export interface AlertRecord {
  type: AlertType;
  severity: number; // 0..3
  ts: number;
  smokeRaw?: number;
  waterPct?: number;
  temperature?: number;
  humidity?: number;
}

export interface Prefs {
  enabled?: boolean; warnings?: boolean; danger?: boolean; critical?: boolean;
  connectivity?: boolean; recovery?: boolean; sensorErrors?: boolean;
}

export interface NotifyState { lastAt: number; lastSeverity: number }

export const SEVERITY_NAMES = ["NORMAL", "WARNING", "DANGER", "CRITICAL"] as const;

/** Notification channel IDs — must match the Android app (NotificationChannels.kt). */
export function channelFor(a: AlertRecord): string {
  if (a.type === "device_offline" || a.type === "device_reconnected") return "connectivity";
  if (a.type === "recovered") return "recovery";
  if (a.severity >= 3) return "critical";
  if (a.severity === 2) return "danger";
  return "warning";
}

/** De-duplication: same device + type within the window is suppressed unless severity increased. */
export function shouldSend(prev: NotifyState | null, a: AlertRecord, now: number, windowMs = 120_000): boolean {
  if (!prev) return true;
  if (a.severity > prev.lastSeverity) return true; // escalation always goes through
  return now - prev.lastAt >= windowMs;
}

/** Whether a recipient's preferences allow this alert. Critical alarms can only be disabled with `enabled=false`. */
export function prefsAllow(p: Prefs | null | undefined, a: AlertRecord): boolean {
  const prefs = p ?? {};
  if (prefs.enabled === false) return false;
  switch (a.type) {
    case "device_offline": case "device_reconnected": return prefs.connectivity !== false;
    case "recovered": return prefs.recovery !== false;
    case "sensor_error": return prefs.sensorErrors !== false;
  }
  if (a.severity >= 3) return true;
  if (a.severity === 2) return prefs.danger !== false;
  return prefs.warnings !== false;
}

const TITLES: Record<AlertType, { en: string; ar: string }> = {
  smoke_warning: { en: "Smoke warning", ar: "تحذير دخان" },
  smoke_danger: { en: "SMOKE DANGER", ar: "خطر دخان" },
  smoke_critical: { en: "CRITICAL SMOKE ALERT", ar: "إنذار دخان حرج" },
  water_leak: { en: "Water leakage detected", ar: "تم اكتشاف تسرب مياه" },
  high_humidity: { en: "High humidity", ar: "رطوبة مرتفعة" },
  high_temperature: { en: "High temperature", ar: "درجة حرارة مرتفعة" },
  sensor_error: { en: "Sensor error", ar: "خطأ في الحساس" },
  recovered: { en: "Back to normal", ar: "عاد الوضع طبيعيًا" },
  device_offline: { en: "Device offline", ar: "الجهاز غير متصل" },
  device_reconnected: { en: "Device reconnected", ar: "أُعيد اتصال الجهاز" },
};

/** Builds the user-facing notification text. Never claims power failure for connectivity loss. */
export function formatMessage(a: AlertRecord, deviceName: string, lang: "en" | "ar" = "en"): { title: string; body: string } {
  const t = TITLES[a.type] ?? { en: a.type, ar: a.type };
  let title = lang === "ar" ? t.ar : t.en;
  if (a.type === "water_leak" && a.severity >= 2) title = (lang === "ar" ? "خطر: " : "") + (lang === "ar" ? t.ar : t.en.toUpperCase());
  const lines: string[] = [];
  if (lang === "ar") {
    switch (a.type) {
      case "device_offline": lines.push(`${deviceName}: انقطع الاتصال بالجهاز (لم يصل نبض منذ فترة). قد يكون السبب الشبكة أو الطاقة — غير مؤكد.`); break;
      case "device_reconnected": lines.push(`${deviceName} متصل مرة أخرى.`); break;
      case "recovered": lines.push(`${deviceName}: انتهت جميع الإنذارات.`); break;
      default: lines.push(`${deviceName} — المستوى: ${SEVERITY_NAMES[a.severity] ?? a.severity}`);
    }
    if (a.smokeRaw != null && a.type.startsWith("smoke")) lines.push(`قراءة الدخان الخام: ${a.smokeRaw}`);
    if (a.waterPct != null && a.type === "water_leak") lines.push(`مستوى الماء: ${a.waterPct}%`);
    if (a.humidity != null && a.type === "high_humidity") lines.push(`الرطوبة: ${Math.round(a.humidity)}%`);
    if (a.temperature != null && a.type === "high_temperature") lines.push(`الحرارة: ${a.temperature.toFixed(1)}°م`);
    lines.push("اضغط لعرض تفاصيل الجهاز.");
  } else {
    switch (a.type) {
      case "device_offline": lines.push(`${deviceName} stopped reporting (heartbeat expired). This may be a network or power issue — not confirmed.`); break;
      case "device_reconnected": lines.push(`${deviceName} is reporting again.`); break;
      case "recovered": lines.push(`${deviceName}: all alarms have cleared.`); break;
      case "smoke_critical": case "smoke_danger": case "smoke_warning":
        lines.push(`${deviceName} detected elevated smoke activity.`); break;
      default: lines.push(`${deviceName} — severity ${SEVERITY_NAMES[a.severity] ?? a.severity}.`);
    }
    if (a.smokeRaw != null && a.type.startsWith("smoke")) lines.push(`Smoke RAW: ${a.smokeRaw}.`);
    if (a.waterPct != null && a.type === "water_leak") lines.push(`Water level: ${a.waterPct}%.`);
    if (a.humidity != null && a.type === "high_humidity") lines.push(`Humidity: ${Math.round(a.humidity)}%.`);
    if (a.temperature != null && a.type === "high_temperature") lines.push(`Temperature: ${a.temperature.toFixed(1)}°C.`);
    lines.push("Tap to view device details.");
  }
  return { title, body: lines.join("\n") };
}

/** Heartbeat expiry: offline when no heartbeat for max(3 × interval + 30 s, 90 s). */
export function isHeartbeatExpired(lastHeartbeat: number | undefined, intervalS: number | undefined, now: number): boolean {
  if (!lastHeartbeat) return false;
  const interval = Math.min(Math.max(intervalS ?? 10, 5), 60);
  const limit = Math.max(3 * interval * 1000 + 30_000, 90_000);
  return now - lastHeartbeat > limit;
}

/** Stable FCM token key (RTDB keys cannot contain . # $ [ ] /). */
export function tokenKey(token: string): string {
  let h = 0x811c9dc5;
  for (let i = 0; i < token.length; i++) { h ^= token.charCodeAt(i); h = Math.imul(h, 0x01000193) >>> 0; }
  return "t" + h.toString(16) + token.length.toString(16);
}
