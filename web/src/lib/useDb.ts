import { useEffect, useState } from "react";
import { onAuthStateChanged, type User } from "firebase/auth";
import { onValue, query, ref, type Query } from "firebase/database";
import { auth, db } from "./firebase";

export function useAuth() {
  const [user, setUser] = useState<User | null | undefined>(auth ? undefined : null);
  useEffect(() => (auth ? onAuthStateChanged(auth, setUser) : undefined), []);
  return user; // undefined = loading
}

/** Live value of a database path or query. `undefined` while loading; `error` on permission problems. */
export function useValue<T = any>(pathOrQuery: string | Query | null, deps: unknown[] = []) {
  const [state, setState] = useState<{ value: T | null | undefined; error: string | null }>({ value: undefined, error: null });
  useEffect(() => {
    if (!db || !pathOrQuery) { setState({ value: null, error: null }); return; }
    setState({ value: undefined, error: null });
    const q = typeof pathOrQuery === "string" ? query(ref(db, pathOrQuery)) : pathOrQuery;
    return onValue(q, (s) => setState({ value: s.val() as T, error: null }), (e) => setState({ value: null, error: e.message }));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [typeof pathOrQuery === "string" ? pathOrQuery : "q", ...deps]);
  return state;
}

export function useNow(intervalMs = 1000) {
  const [now, setNow] = useState(Date.now());
  useEffect(() => { const t = setInterval(() => setNow(Date.now()), intervalMs); return () => clearInterval(t); }, [intervalMs]);
  return now;
}
