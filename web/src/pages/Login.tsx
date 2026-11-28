import { useState } from "react";
import { createUserWithEmailAndPassword, sendEmailVerification, sendPasswordResetEmail, signInWithEmailAndPassword, updateProfile } from "firebase/auth";
import { ref, set } from "firebase/database";
import { Link } from "react-router-dom";
import { auth, db } from "../lib/firebase";
import { useI18n } from "../lib/i18n";
import { Button, Card, Field, Notice, ShieldIcon, inputCls } from "../components/ui";

export default function Login() {
  const { t } = useI18n();
  const [mode, setMode] = useState<"in" | "up" | "reset">("in");
  const [email, setEmail] = useState(""); const [pw, setPw] = useState(""); const [name, setName] = useState("");
  const [busy, setBusy] = useState(false); const [err, setErr] = useState<string | null>(null); const [info, setInfo] = useState<string | null>(null);

  async function submit(e: React.FormEvent) {
    e.preventDefault(); if (!auth) return;
    setBusy(true); setErr(null); setInfo(null);
    try {
      if (mode === "in") await signInWithEmailAndPassword(auth, email.trim(), pw);
      else if (mode === "up") {
        const c = await createUserWithEmailAndPassword(auth, email.trim(), pw);
        await updateProfile(c.user, { displayName: name.trim() });
        await sendEmailVerification(c.user);
        if (db) await set(ref(db, `users/${c.user.uid}`), { displayName: name.trim(), email: c.user.email, createdAt: Date.now() });
      } else { await sendPasswordResetEmail(auth, email.trim()); setInfo(t("resetSent")); }
    } catch { setErr(mode === "reset" ? t("error") : t("authError")); }
    finally { setBusy(false); }
  }

  return (
    <div className="min-h-full flex items-center justify-center p-4">
      <Card className="w-full max-w-sm p-6">
        <ShieldIcon className="w-10 h-10 text-emerald-600 dark:text-emerald" />
        <h1 className="text-2xl font-semibold mt-3">{t(mode === "in" ? "signIn" : mode === "up" ? "signUp" : "reset")}</h1>
        <p className="text-sm text-slate-500 dark:text-bluegray">{t("tagline")}</p>
        <form onSubmit={submit} className="mt-5 space-y-3">
          {mode === "up" && <Field label={t("name")}><input className={inputCls} value={name} onChange={(e) => setName(e.target.value)} required maxLength={60} /></Field>}
          <Field label={t("email")}><input className={inputCls} type="email" autoComplete="email" value={email} onChange={(e) => setEmail(e.target.value)} required /></Field>
          {mode !== "reset" && <Field label={t("password")}><input className={inputCls} type="password" autoComplete={mode === "up" ? "new-password" : "current-password"} minLength={mode === "up" ? 8 : 6} value={pw} onChange={(e) => setPw(e.target.value)} required /></Field>}
          {err && <Notice tone="danger">{err}</Notice>}
          {info && <Notice tone="ok">{info}</Notice>}
          <Button type="submit" className="w-full" disabled={busy}>{busy ? "…" : t(mode === "in" ? "signIn" : mode === "up" ? "signUp" : "sendReset")}</Button>
        </form>
        <div className="mt-3 flex flex-col text-sm">
          {mode !== "in" && <Button variant="ghost" onClick={() => setMode("in")}>{t("haveAccount")}</Button>}
          {mode !== "up" && <Button variant="ghost" onClick={() => setMode("up")}>{t("createAccount")}</Button>}
          {mode === "in" && <Button variant="ghost" onClick={() => setMode("reset")}>{t("forgot")}</Button>}
          <Link to="/demo" className="text-center text-emerald-700 dark:text-emerald py-2">{t("openDemo")}</Link>
        </div>
        <p className="mt-3 text-xs text-slate-500 dark:text-bluegray">{t("disclaimer")}</p>
      </Card>
    </div>
  );
}
