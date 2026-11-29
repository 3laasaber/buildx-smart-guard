import { createContext, useContext, useEffect, useState, type ReactNode } from "react";

type Dict = Record<string, string>;

const en: Dict = {
  app: "BuildX Smart Guard", tagline: "Environmental monitoring · BuildX HUE, Horus University",
  signIn: "Sign in", signUp: "Create account", reset: "Reset password", email: "Email", password: "Password", name: "Your name",
  forgot: "Forgot password?", haveAccount: "I already have an account", createAccount: "Create a new account",
  resetSent: "If an account exists for this email, a reset link has been sent.", sendReset: "Send reset email",
  authError: "Sign-in failed. Check your email and password.", signOut: "Sign out",
  verifyTitle: "Verify your email", verifyBody: "We sent a verification link. Verification is required to claim or join devices.",
  resend: "Resend", iVerified: "I've verified",
  devices: "Devices", notifications: "Notifications", settings: "Settings", demo: "Demo",
  noDevices: "No devices yet", noDevicesBody: "Devices are added with the Android app (secure Bluetooth setup). Shared devices can be joined in Settings.",
  loading: "Loading…", offline: "Offline", online: "Online", owner: "Owner", viewer: "Viewer",
  NORMAL: "Normal", WARMUP: "Warmup", WARNING: "Warning", DANGER: "Danger", CRITICAL: "Critical", SENSOR_ERROR: "Sensor error",
  STALE: "Data stale", DISCONNECTED: "Disconnected", CONNECTING: "Connecting", systemNormal: "System normal",
  sub_WARMUP: "Smoke sensor stabilising — {s} s remaining. Water and climate alarms stay active.",
  sub_STALE: "No fresh data — status unknown. Do not assume safe.",
  sub_DISCONNECTED: "Device not reporting (heartbeat expired). Connectivity lost — cause not confirmed.",
  sub_CONNECTING: "Waiting for the first reading…", sub_SENSOR_ERROR: "A sensor reading is invalid. Check the device.",
  sub_live: "Updated {ago}", sub_muted: "Warning buzzer muted temporarily",
  smoke: "Smoke", water: "Water", temperature: "Temperature", humidity: "Humidity", rawNotPpm: "Raw ADC — not ppm", lastKnown: "last known",
  live: "Live", history: "History", controls: "Controls", alerts: "Alerts", manage: "Manage",
  lastUpdate: "Last update", uptime: "Uptime", wifiSignal: "Wi-Fi signal", firmware: "Firmware", method: "Connection", cloud: "Cloud",
  conditions: "Active conditions", noAlarms: "No active alarms.", unknownStale: "Unknown while data is not fresh.",
  c_smokeWarn: "Smoke warning", c_smokeAlarm: "Smoke alarm", c_water: "Water leak", c_humidity: "High humidity", c_temp: "High temperature", c_warmup: "MQ-2 warming up", c_dht: "Climate sensor invalid", c_muted: "Buzzer muted",
  muteWarning: "Mute warning", unmute: "Unmute", muteRule: "Only WARNING-level alarms can be muted. Danger and critical alarms can never be muted (enforced by the device).",
  hour: "Hour", day: "Day", week: "Week", month: "Month", from: "From", to: "To", apply: "Apply", min: "Min", avg: "Avg", max: "Max", samples: "samples",
  exportCsv: "Export CSV", shareReport: "Share report", noHistory: "No data for this period.", thresholdsNote: "Dashed lines show default demonstration thresholds; the device decides alarms using its own configuration and hysteresis.",
  alarmTimeline: "Alarm timeline", noAlarmsRecorded: "No alarms recorded.",
  controlsNote: "Changes are sent as validated, expiring commands and shown as applied only after the device acknowledges them.",
  ownerOnly: "Only the owner can change settings.", applyChanges: "Apply {n} change(s)", discard: "Discard",
  allowed: "Allowed {a}–{b}", ledTest: "LED test", buzzerTest: "Buzzer test", restoreDefaults: "Restore default thresholds",
  confirmDefaults: "Thresholds, buzzer and timing return to firmware defaults. Calibration and Wi-Fi are kept. Continue?",
  cmd_sending: "Sending…", cmd_pending: "Pending — waiting for device acknowledgment", cmd_applied: "Applied by the device", cmd_rejected: "Rejected by the device",
  cmd_offline: "Device offline — will apply if it reconnects before expiry", cmd_timeout: "Timed out without acknowledgment", cmd_failed: "Could not send",
  p_range: "A value is outside the allowed range.", p_smoke_order: "Smoke thresholds must increase (≥50 apart).", p_water_order: "Water thresholds must increase (≥5%).", p_recover: "\"Clear below\" must be below the warning level (by ≤400).", p_unknown: "Unknown setting.",
  calibrationNote: "Calibration is only available nearby over secure Bluetooth in the Android app.",
  g_smoke: "Smoke thresholds (RAW)", g_water: "Water thresholds", g_climate: "Humidity & temperature", g_buzzer: "Buzzer", g_sampling: "Sensor sampling", g_cloud: "Cloud reporting",
  rename: "Name & room", deviceName: "Device name", room: "Room / location", save: "Save", saved: "Saved", sharing: "Sharing",
  sharingDesc: "Invite a viewer (read-only). Invites expire after 24 hours.", createInvite: "Create invite code", inviteCode: "Invite code", deviceId: "Device ID",
  members: "Members", you: "You", makeOwner: "Make owner", remove: "Remove", removeDevice: "Remove device", leaveDevice: "Leave device",
  confirmRemove: "Delete this device's cloud data and unlink it? The device keeps monitoring locally.", confirmLeave: "Stop seeing this device?",
  confirmTransfer: "Transfer ownership to this member? You will become a viewer.", error: "Something went wrong.",
  markAllRead: "Mark all read", unread: "Unread", all: "All", recovery: "Recovery", noNotifications: "No notifications yet.",
  pushNote: "Server push notifications require the Cloud Functions backend (Firebase Blaze plan). History here is written by that backend.",
  language: "Language", theme: "Theme", dark: "Dark", light: "Light", system: "System", account: "Account", displayName: "Display name",
  joinShared: "Join a shared device", join: "Join", joined: "Joined as viewer.", joinFailed: "Could not join (wrong/expired code or unverified email).",
  about: "About", aboutText: "BuildX Smart Guard is developed by BuildX HUE — the student innovation community at Horus University, Egypt.",
  logoNote: "The shield-and-X icon is a project-specific mark, not an official BuildX HUE or Horus University logo.",
  disclaimer: "Educational prototype — not a certified fire alarm, gas detector or life-safety device. Smoke values are raw ADC readings, not gas concentrations.",
  notConfigured: "Cloud is not configured for this build (missing VITE_FIREBASE_* settings). You can explore Demo Mode.",
  demoBanner: "DEMO MODE — simulated data, not a real device", openDemo: "Open Demo Mode", back: "Back", justNow: "just now", sAgo: "{n} s ago", mAgo: "{n} min ago", hAgo: "{n} h ago", never: "never",
};

const ar: Dict = {
  app: "BuildX Smart Guard", tagline: "مراقبة بيئية · BuildX HUE، جامعة حورس",
  signIn: "تسجيل الدخول", signUp: "إنشاء حساب", reset: "إعادة تعيين كلمة المرور", email: "البريد الإلكتروني", password: "كلمة المرور", name: "اسمك",
  forgot: "نسيت كلمة المرور؟", haveAccount: "لدي حساب بالفعل", createAccount: "إنشاء حساب جديد",
  resetSent: "إذا كان هناك حساب بهذا البريد، فقد أُرسل رابط إعادة التعيين.", sendReset: "إرسال رسالة إعادة التعيين",
  authError: "فشل تسجيل الدخول. تحقق من البريد وكلمة المرور.", signOut: "تسجيل الخروج",
  verifyTitle: "أكّد بريدك الإلكتروني", verifyBody: "أرسلنا رابط تأكيد. التأكيد مطلوب لإضافة الأجهزة أو الانضمام إليها.",
  resend: "إعادة الإرسال", iVerified: "لقد أكّدت",
  devices: "الأجهزة", notifications: "الإشعارات", settings: "الإعدادات", demo: "عرض",
  noDevices: "لا توجد أجهزة بعد", noDevicesBody: "تُضاف الأجهزة عبر تطبيق أندرويد (إعداد آمن بالبلوتوث). يمكن الانضمام للأجهزة المشتركة من الإعدادات.",
  loading: "جارٍ التحميل…", offline: "غير متصل", online: "متصل", owner: "المالك", viewer: "مشاهد",
  NORMAL: "طبيعي", WARMUP: "تسخين", WARNING: "تحذير", DANGER: "خطر", CRITICAL: "حرج", SENSOR_ERROR: "خطأ في الحساس",
  STALE: "بيانات قديمة", DISCONNECTED: "غير متصل", CONNECTING: "جارٍ الاتصال", systemNormal: "النظام طبيعي",
  sub_WARMUP: "حساس الدخان يستقر — متبقٍ {s} ث. إنذارات الماء والمناخ تبقى فعّالة.",
  sub_STALE: "لا توجد بيانات حديثة — الحالة غير معروفة. لا تفترض الأمان.",
  sub_DISCONNECTED: "الجهاز لا يرسل (انتهت مهلة النبض). فُقد الاتصال — السبب غير مؤكد.",
  sub_CONNECTING: "بانتظار أول قراءة…", sub_SENSOR_ERROR: "إحدى قراءات الحساسات غير صالحة. افحص الجهاز.",
  sub_live: "حُدّث {ago}", sub_muted: "جرس التحذير مكتوم مؤقتًا",
  smoke: "الدخان", water: "الماء", temperature: "الحرارة", humidity: "الرطوبة", rawNotPpm: "قراءة ADC خام — ليست ppm", lastKnown: "آخر قيمة معروفة",
  live: "مباشر", history: "السجل", controls: "التحكم", alerts: "التنبيهات", manage: "الإدارة",
  lastUpdate: "آخر تحديث", uptime: "مدة التشغيل", wifiSignal: "إشارة Wi-Fi", firmware: "البرنامج الثابت", method: "الاتصال", cloud: "السحابة",
  conditions: "الحالات النشطة", noAlarms: "لا توجد إنذارات نشطة.", unknownStale: "غير معروفة طالما البيانات غير حديثة.",
  c_smokeWarn: "تحذير دخان", c_smokeAlarm: "إنذار دخان", c_water: "تسرب مياه", c_humidity: "رطوبة مرتفعة", c_temp: "حرارة مرتفعة", c_warmup: "تسخين MQ-2", c_dht: "حساس المناخ غير صالح", c_muted: "الجرس مكتوم",
  muteWarning: "كتم التحذير", unmute: "إلغاء الكتم", muteRule: "يمكن كتم إنذارات مستوى التحذير فقط. لا يمكن أبدًا كتم إنذارات الخطر والحرجة (يفرض الجهاز ذلك).",
  hour: "ساعة", day: "يوم", week: "أسبوع", month: "شهر", from: "من", to: "إلى", apply: "تطبيق", min: "الأدنى", avg: "المتوسط", max: "الأعلى", samples: "عينة",
  exportCsv: "تصدير CSV", shareReport: "مشاركة التقرير", noHistory: "لا توجد بيانات لهذه الفترة.", thresholdsNote: "الخطوط المتقطعة حدود العرض الافتراضية؛ يقرر الجهاز الإنذارات وفق إعداداته وهامش التخلف الخاص به.",
  alarmTimeline: "الخط الزمني للإنذارات", noAlarmsRecorded: "لا توجد إنذارات مسجلة.",
  controlsNote: "تُرسل التغييرات كأوامر موثَّقة ذات صلاحية محددة ولا تظهر كمطبّقة إلا بعد تأكيد الجهاز.",
  ownerOnly: "المالك فقط يمكنه تغيير الإعدادات.", applyChanges: "تطبيق {n} تغيير", discard: "تجاهل",
  allowed: "المسموح {a}–{b}", ledTest: "اختبار الأضواء", buzzerTest: "اختبار الجرس", restoreDefaults: "استعادة الحدود الافتراضية",
  confirmDefaults: "تعود الحدود والجرس والتوقيتات إلى القيم الافتراضية مع الإبقاء على المعايرة وWi-Fi. متابعة؟",
  cmd_sending: "جارٍ الإرسال…", cmd_pending: "قيد الانتظار — بانتظار تأكيد الجهاز", cmd_applied: "طبّقه الجهاز", cmd_rejected: "رفضه الجهاز",
  cmd_offline: "الجهاز غير متصل — سيطبّقه إذا عاد قبل انتهاء الصلاحية", cmd_timeout: "انتهت المهلة دون تأكيد", cmd_failed: "تعذّر الإرسال",
  p_range: "إحدى القيم خارج النطاق المسموح.", p_smoke_order: "يجب أن تتزايد حدود الدخان (بفارق 50 على الأقل).", p_water_order: "يجب أن تتزايد حدود الماء (بفارق 5% على الأقل).", p_recover: "قيمة \"يزول تحت\" يجب أن تكون أقل من التحذير (بفارق 400 كحد أقصى).", p_unknown: "إعداد غير معروف.",
  calibrationNote: "المعايرة متاحة فقط عن قرب عبر بلوتوث آمن في تطبيق أندرويد.",
  g_smoke: "حدود الدخان (خام)", g_water: "حدود الماء", g_climate: "الرطوبة والحرارة", g_buzzer: "الجرس", g_sampling: "أخذ العينات", g_cloud: "الإرسال للسحابة",
  rename: "الاسم والغرفة", deviceName: "اسم الجهاز", room: "الغرفة / الموقع", save: "حفظ", saved: "تم الحفظ", sharing: "المشاركة",
  sharingDesc: "ادعُ مشاهدًا (قراءة فقط). تنتهي الدعوات بعد 24 ساعة.", createInvite: "إنشاء رمز دعوة", inviteCode: "رمز الدعوة", deviceId: "معرّف الجهاز",
  members: "الأعضاء", you: "أنت", makeOwner: "نقل الملكية", remove: "إزالة", removeDevice: "إزالة الجهاز", leaveDevice: "مغادرة الجهاز",
  confirmRemove: "حذف بيانات هذا الجهاز في السحابة وفك ارتباطه؟ يستمر الجهاز بالمراقبة محليًا.", confirmLeave: "التوقف عن رؤية هذا الجهاز؟",
  confirmTransfer: "نقل الملكية لهذا العضو؟ ستصبح مشاهدًا.", error: "حدث خطأ ما.",
  markAllRead: "تعليم الكل كمقروء", unread: "غير مقروءة", all: "الكل", recovery: "التعافي", noNotifications: "لا توجد إشعارات بعد.",
  pushNote: "تتطلب إشعارات الخادم خادم Cloud Functions (خطة Firebase Blaze). يكتب ذلك الخادم السجل المعروض هنا.",
  language: "اللغة", theme: "المظهر", dark: "داكن", light: "فاتح", system: "النظام", account: "الحساب", displayName: "الاسم الظاهر",
  joinShared: "الانضمام إلى جهاز مشترك", join: "انضمام", joined: "انضممت كمشاهد.", joinFailed: "تعذّر الانضمام (رمز خاطئ/منتهٍ أو بريد غير مؤكَّد).",
  about: "حول", aboutText: "طوّر BuildX Smart Guard فريق BuildX HUE — مجتمع الابتكار الطلابي في جامعة حورس، مصر.",
  logoNote: "أيقونة الدرع وحرف X علامة خاصة بالمشروع، وليست شعارًا رسميًا لـ BuildX HUE أو جامعة حورس.",
  disclaimer: "نموذج تعليمي — ليس جهاز إنذار حريق أو كاشف غاز أو جهاز سلامة معتمدًا. قيم الدخان قراءات ADC خام وليست تركيزات غاز.",
  notConfigured: "السحابة غير مُهيّأة لهذا الإصدار (إعدادات VITE_FIREBASE_* غير موجودة). يمكنك تجربة وضع العرض.",
  demoBanner: "وضع العرض — بيانات محاكاة وليست من جهاز حقيقي", openDemo: "فتح وضع العرض", back: "رجوع", justNow: "الآن", sAgo: "منذ {n} ث", mAgo: "منذ {n} د", hAgo: "منذ {n} س", never: "أبدًا",
};

export type Lang = "en" | "ar";
const dicts: Record<Lang, Dict> = { en, ar };

interface I18n { lang: Lang; setLang: (l: Lang) => void; t: (k: string, vars?: Record<string, string | number>) => string }
const Ctx = createContext<I18n>({ lang: "en", setLang: () => {}, t: (k) => k });

export function I18nProvider({ children }: { children: ReactNode }) {
  const [lang, setLang] = useState<Lang>(() => {
    const fromUrl = new URLSearchParams(location.search).get("lang");
    if (fromUrl === "ar" || fromUrl === "en") return fromUrl;
    const saved = localStorageGet("sg.lang");
    if (saved === "ar" || saved === "en") return saved;
    return navigator.language.startsWith("ar") ? "ar" : "en";
  });
  useEffect(() => {
    document.documentElement.lang = lang;
    document.documentElement.dir = lang === "ar" ? "rtl" : "ltr";
    localStorageSet("sg.lang", lang);
  }, [lang]);
  const t = (k: string, vars?: Record<string, string | number>) => {
    let s = dicts[lang][k] ?? en[k] ?? k;
    if (vars) for (const [vk, vv] of Object.entries(vars)) s = s.replace(`{${vk}}`, String(vv));
    return s;
  };
  return <Ctx.Provider value={{ lang, setLang, t }}>{children}</Ctx.Provider>;
}
export const useI18n = () => useContext(Ctx);

export function localStorageGet(k: string): string | null { try { return localStorage.getItem(k); } catch { return null; } }
export function localStorageSet(k: string, v: string) { try { localStorage.setItem(k, v); } catch { /* storage unavailable */ } }

export function useAgo() {
  const { t } = useI18n();
  return (ms: number | null | undefined) => {
    if (ms === null || ms === undefined) return t("never");
    if (ms < 2000) return t("justNow");
    if (ms < 60_000) return t("sAgo", { n: Math.floor(ms / 1000) });
    if (ms < 3_600_000) return t("mAgo", { n: Math.floor(ms / 60_000) });
    return t("hAgo", { n: Math.floor(ms / 3_600_000) });
  };
}
