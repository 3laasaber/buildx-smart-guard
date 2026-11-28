import { useState } from "react";
import { reload, sendEmailVerification, signOut, updateProfile, type User } from "firebase/auth";
import { ref, set, update } from "firebase/database";
import { auth, db } from "../lib/firebase";
import { useI18n, type Lang } from "../lib/i18n";
import { Button, Card, Field, Notice, inputCls } from "../components/ui";

export type ThemeChoice = "system" | "dark" | "light";

export default function Settings({ user, theme, setTheme }: { user: User; theme: ThemeChoice; setTheme: (t: ThemeChoice) => void }) {
  const { t, lang, setLang } = useI18n();
  const [name, setName] = useState(user.displayName ?? "");
  const [devId, setDevId] = useState(""); const [code, setCode] = useState("");
  const [msg, setMsg] = useState<{ text: string; tone: "ok" | "danger" } | null>(null);
  const changeLang = (l: Lang) => { setLang(l); if (db) set(ref(db, `users/${user.uid}/language`), l).catch(() => {}); };
  async function join() {
    if (!db) return;
    try {
      await reload(user); await user.getIdToken(true);
      await update(ref(db), { [`devices/${devId}/members/${user.uid}`]: "viewer", [`devices/${devId}/inviteUse/${user.uid}`]: code.trim().toUpperCase(), [`userDevices/${user.uid}/${devId}`]: "viewer" });
      setMsg({ text: t("joined"), tone: "ok" });
    } catch { setMsg({ text: t("joinFailed"), tone: "danger" }); }
  }
  return (
    <div className="p-4 md:p-8 max-w-2xl mx-auto space-y-4">
      <h1 className="text-2xl font-semibold">{t("settings")}</h1>
      {msg && <Notice tone={msg.tone}>{msg.text}</Notice>}
      <Card className="space-y-3">
        <div className="font-semibold">{t("language")}</div>
        <div className="flex gap-2"><Button variant={lang === "en" ? "primary" : "secondary"} onClick={() => changeLang("en")}>English</Button>
          <Button variant={lang === "ar" ? "primary" : "secondary"} onClick={() => changeLang("ar")}>العربية</Button></div>
        <div className="font-semibold pt-2">{t("theme")}</div>
        <div className="flex gap-2">{(["system", "dark", "light"] as ThemeChoice[]).map((x) => <Button key={x} variant={theme === x ? "primary" : "secondary"} onClick={() => setTheme(x)}>{t(x)}</Button>)}</div>
      </Card>
      <Card className="space-y-3">
        <div className="font-semibold">{t("account")}</div>
        <div className="text-sm">{user.email} · {user.emailVerified ? "✓" : t("verifyTitle")}</div>
        {!user.emailVerified && <div className="flex gap-2"><Button variant="secondary" onClick={() => sendEmailVerification(user)}>{t("resend")}</Button><Button variant="secondary" onClick={() => reload(user).then(() => location.reload())}>{t("iVerified")}</Button></div>}
        <Field label={t("displayName")}><input className={inputCls} value={name} maxLength={60} onChange={(e) => setName(e.target.value)} /></Field>
        <Button variant="secondary" onClick={async () => { await updateProfile(user, { displayName: name.trim() }); if (db) await set(ref(db, `users/${user.uid}/displayName`), name.trim()).catch(() => {}); setMsg({ text: t("saved"), tone: "ok" }); }}>{t("save")}</Button>
        <Button variant="danger" onClick={() => auth && signOut(auth)}>{t("signOut")}</Button>
      </Card>
      <Card className="space-y-3">
        <div className="font-semibold">{t("joinShared")}</div>
        <Field label={t("deviceId")}><input className={inputCls} value={devId} placeholder="sg-xxxxxxxxxxxx" onChange={(e) => setDevId(e.target.value.trim().toLowerCase())} /></Field>
        <Field label={t("inviteCode")}><input className={inputCls} value={code} onChange={(e) => setCode(e.target.value.toUpperCase())} /></Field>
        <Button disabled={!/^sg-[0-9a-f]{12}$/.test(devId) || code.trim().length < 10} onClick={join}>{t("join")}</Button>
      </Card>
      <Card className="space-y-2 text-sm">
        <div className="font-semibold">{t("about")}</div>
        <p>{t("aboutText")}</p>
        <a className="text-emerald-700 dark:text-emerald font-semibold" href="https://buildxhue.com" target="_blank" rel="noreferrer">https://buildxhue.com</a>
        <p className="text-xs text-slate-500 dark:text-bluegray">{t("logoNote")}</p>
        <p className="text-xs text-slate-500 dark:text-bluegray">{t("disclaimer")}</p>
        <p className="text-xs text-slate-500 dark:text-bluegray">Web v2.0.0</p>
      </Card>
    </div>
  );
}
