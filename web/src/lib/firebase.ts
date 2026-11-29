import { initializeApp, type FirebaseApp } from "firebase/app";
import { getAuth, type Auth } from "firebase/auth";
import { getDatabase, type Database, ref, onValue } from "firebase/database";

const cfg = {
  apiKey: import.meta.env.VITE_FIREBASE_API_KEY,
  authDomain: import.meta.env.VITE_FIREBASE_AUTH_DOMAIN,
  databaseURL: import.meta.env.VITE_FIREBASE_DATABASE_URL,
  projectId: import.meta.env.VITE_FIREBASE_PROJECT_ID,
  appId: import.meta.env.VITE_FIREBASE_APP_ID,
  messagingSenderId: import.meta.env.VITE_FIREBASE_MESSAGING_SENDER_ID,
};

/** Cloud features are enabled only when the build has a Firebase web config (.env.local). */
export const cloudConfigured = Boolean(cfg.apiKey && cfg.databaseURL && cfg.projectId);

export const app: FirebaseApp | null = cloudConfigured ? initializeApp(cfg) : null;
export const auth: Auth | null = app ? getAuth(app) : null;
export const db: Database | null = app ? getDatabase(app) : null;

let serverOffset = 0;
if (db) onValue(ref(db, ".info/serverTimeOffset"), (s) => { serverOffset = Number(s.val()) || 0; });
/** Server-corrected clock (a wrong computer clock must not make stale data look fresh). */
export const serverNow = () => Date.now() + serverOffset;
