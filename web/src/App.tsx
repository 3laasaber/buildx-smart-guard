import { useEffect, useState } from "react";
import { BrowserRouter, NavLink, Navigate, Route, Routes } from "react-router-dom";
import { reload, sendEmailVerification } from "firebase/auth";
import { cloudConfigured } from "./lib/firebase";
import { useAuth } from "./lib/useDb";
import { localStorageGet, localStorageSet, useI18n } from "./lib/i18n";
import Login from "./pages/Login";
import Devices from "./pages/Devices";
import DeviceDetail from "./pages/DeviceDetail";
import Notifications from "./pages/Notifications";
import Settings, { type ThemeChoice } from "./pages/Settings";
import { Button, Card, Notice, ShieldIcon, Spinner } from "./components/ui";

function useTheme(): [ThemeChoice, (t: ThemeChoice) => void] {
  const [theme, setTheme] = useState<ThemeChoice>(() => (localStorageGet("sg.theme") as ThemeChoice) || "dark");
  useEffect(() => {
    const dark = theme === "dark" || (theme === "system" && window.matchMedia("(prefers-color-scheme: dark)").matches);
    document.documentElement.classList.toggle("dark", dark);
    localStorageSet("sg.theme", theme);
  }, [theme]);
  return [theme, setTheme];
}

export default function App() {
  const user = useAuth();
  const { t } = useI18n();
  const [theme, setTheme] = useTheme();
  if (!cloudConfigured) return (
    <BrowserRouter><Routes>
      <Route path="/demo" element={<DeviceDetail user={null} demo />} />
      <Route path="*" element={<div className="min-h-full flex items-center justify-center p-4"><Card className="max-w-md space-y-3"><ShieldIcon className="w-10 h-10 text-emerald" /><h1 className="text-xl font-semibold">{t("app")}</h1><Notice>{t("notConfigured")}</Notice><a className="text-emerald font-semibold" href="/demo">{t("openDemo")}</a></Card></div>} />
    </Routes></BrowserRouter>
  );
  if (user === undefined) return <div className="h-full flex items-center justify-center"><Spinner /></div>;
  return (
    <BrowserRouter>
      {!user ? (
        <Routes>
          <Route path="/demo" element={<DeviceDetail user={null} demo />} />
          <Route path="*" element={<Login />} />
        </Routes>
      ) : (
        <div className="min-h-full md:flex">
          <nav className="md:w-60 md:min-h-screen md:border-e border-slate-200 dark:border-line bg-white dark:bg-charcoal fixed bottom-0 inset-x-0 md:static z-10 flex md:flex-col">
            <div className="hidden md:flex items-center gap-2 p-5 font-semibold"><ShieldIcon className="w-7 h-7 text-emerald-600 dark:text-emerald" />{t("app")}</div>
            {[["/", "devices"], ["/notifications", "notifications"], ["/demo", "demo"], ["/settings", "settings"]].map(([to, l]) => (
              <NavLink key={to} to={to} end className={({ isActive }) => `flex-1 md:flex-none text-center md:text-start min-h-12 px-5 py-3 text-sm font-semibold ${isActive ? "text-emerald-700 dark:text-emerald" : "text-slate-500 dark:text-bluegray"}`}>{t(l)}</NavLink>
            ))}
          </nav>
          <main className="flex-1 pb-20 md:pb-0">
            {!user.emailVerified && (
              <div className="p-4 max-w-5xl mx-auto"><Notice><b>{t("verifyTitle")}</b> — {t("verifyBody")}{" "}
                <Button variant="ghost" onClick={() => sendEmailVerification(user)}>{t("resend")}</Button>
                <Button variant="ghost" onClick={() => reload(user).then(() => location.reload())}>{t("iVerified")}</Button></Notice></div>
            )}
            <Routes>
              <Route path="/" element={<Devices user={user} />} />
              <Route path="/device/:id" element={<DeviceDetail user={user} />} />
              <Route path="/devices/:id" element={<DeviceDetail user={user} />} />
              <Route path="/demo" element={<DeviceDetail user={user} demo />} />
              <Route path="/notifications" element={<Notifications user={user} />} />
              <Route path="/settings" element={<Settings user={user} theme={theme} setTheme={setTheme} />} />
              <Route path="*" element={<Navigate to="/" />} />
            </Routes>
          </main>
        </div>
      )}
    </BrowserRouter>
  );
}
