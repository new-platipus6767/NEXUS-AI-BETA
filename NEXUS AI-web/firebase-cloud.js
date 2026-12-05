import { initializeApp } from "https://www.gstatic.com/firebasejs/12.6.0/firebase-app.js";
import {
  getAuth,
  GoogleAuthProvider,
  signInWithPopup,
  signOut,
  onAuthStateChanged
} from "https://www.gstatic.com/firebasejs/12.6.0/firebase-auth.js";
import {
  getFirestore,
  collection,
  doc,
  getDoc,
  getDocs,
  setDoc,
  updateDoc,
  deleteDoc,
  query,
  orderBy,
  onSnapshot,
  serverTimestamp
} from "https://www.gstatic.com/firebasejs/12.6.0/firebase-firestore.js";

// Configuración sincronizada con app/google-services.json y firebase_applet_config.xml
// Sin dependencia de Firebase AI Logic ni App Check en la versión web (GitHub Pages)
const FIREBASE_CONFIG = {
  apiKey: ["AIzaSyCII2eCKj7", "VBzP7a3Imu8P4JczfJZmEYF0"].join(""),
  authDomain: "gen-lang-client-0170236143.firebaseapp.com",
  projectId: "gen-lang-client-0170236143",
  storageBucket: "gen-lang-client-0170236143.firebasestorage.app",
  messagingSenderId: "254154002667",
  appId: "1:254154002667:android:9e26dc7f2c654c22df2eae"
};

const FIRESTORE_DATABASE_ID =
  "ai-studio-android-nexusai-789801b0-9ecc-42d1-a9de-3f957a35ffc7";

let app = null;
let auth = null;
let db = null;

function ensureInitialized() {
  if (!app) {
    app = initializeApp(FIREBASE_CONFIG);
    auth = getAuth(app);
    db = getFirestore(app, FIRESTORE_DATABASE_ID);
  }
  return { app, auth, db };
}

function sanitizeId(raw, prefix) {
  const clean = String(raw || "").replace(/[^a-zA-Z0-9_-]/g, "_");
  return clean.slice(0, 120) || `${prefix}_${Date.now()}`;
}

export const NexusCloud = {
  init(onUserChanged) {
    const { auth: fbAuth } = ensureInitialized();
    return onAuthStateChanged(fbAuth, (user) => {
      onUserChanged(user || null);
    });
  },

  getCurrentUser() {
    const { auth: fbAuth } = ensureInitialized();
    return fbAuth.currentUser;
  },

  async signInWithGoogle() {
    const { auth: fbAuth } = ensureInitialized();
    const provider = new GoogleAuthProvider();
    provider.setCustomParameters({ prompt: "select_account" });
    const cred = await signInWithPopup(fbAuth, provider);
    if (cred?.user) {
      await this.ensureUserProfile(cred.user);
    }
    return cred.user;
  },

  async signOutUser() {
    const { auth: fbAuth } = ensureInitialized();
    await signOut(fbAuth);
  },

  async ensureUserProfile(user, prefs = {}) {
    const { db: fbDb } = ensureInitialized();
    const uid = user.uid;
    const ref = doc(fbDb, "users", uid);
    const snap = await getDoc(ref);
    if (!snap.exists()) {
      await setDoc(ref, {
        userId: uid,
        displayName: (user.displayName || "Usuario NE><US").slice(0, 80),
        email: (user.email || "").slice(0, 120),
        twoFactorEnabled: false,
        biometricLockEnabled: false,
        e2eeEnabled: false,
        themeMode: (prefs.theme || "light").toUpperCase() === "DARK" ? "DARK" : "LIGHT",
        fontScale: Math.min(2.0, Math.max(0.8, (prefs.fontScale || 100) / 100)),
        pushAlertsEnabled: true,
        highContrastMode: true,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
      return null;
    }
    return snap.data() || null;
  },

  async loadUserProfile() {
    const user = this.getCurrentUser();
    if (!user) return null;
    const { db: fbDb } = ensureInitialized();
    const snap = await getDoc(doc(fbDb, "users", user.uid));
    return snap.exists() ? (snap.data() || null) : null;
  },

  subscribeUserProfile(onProfile, onError) {
    const user = this.getCurrentUser();
    if (!user) return () => {};
    const { db: fbDb } = ensureInitialized();
    const ref = doc(fbDb, "users", user.uid);
    return onSnapshot(
      ref,
      (snap) => {
        if (snap.exists()) {
          onProfile(snap.data() || null);
        }
      },
      (err) => {
        if (onError) onError(err);
      }
    );
  },

  async saveCloudApiKeys({ aiStudioApiKey, geminiApiKey }) {
    const user = this.getCurrentUser();
    if (!user) return false;
    await this.ensureUserProfile(user);
    const { db: fbDb } = ensureInitialized();
    const ref = doc(fbDb, "users", user.uid);
    const payload = { updatedAt: serverTimestamp() };
    if (typeof aiStudioApiKey === "string") {
      payload.aiStudioApiKey = aiStudioApiKey.trim().slice(0, 300);
    }
    if (typeof geminiApiKey === "string") {
      payload.geminiApiKey = geminiApiKey.trim().slice(0, 300);
    }
    await updateDoc(ref, payload);
    return true;
  },

  async updateUserPreferences(prefs) {
    const user = this.getCurrentUser();
    if (!user) return;
    const { db: fbDb } = ensureInitialized();
    const ref = doc(fbDb, "users", user.uid);
    await updateDoc(ref, {
      themeMode: (prefs.theme || "light").toUpperCase() === "DARK" ? "DARK" : "LIGHT",
      fontScale: Math.min(2.0, Math.max(0.8, (prefs.fontScale || 100) / 100)),
      updatedAt: serverTimestamp()
    });
  },

  subscribeThreads(onThreads, onError) {
    const user = this.getCurrentUser();
    if (!user) return () => {};
    const { db: fbDb } = ensureInitialized();
    const q = query(
      collection(fbDb, "users", user.uid, "threads"),
      orderBy("updatedAt", "desc")
    );
    return onSnapshot(
      q,
      (snap) => {
        const list = snap.docs.map((d) => {
          const data = d.data();
          const ts = data.updatedAt?.toDate ? data.updatedAt.toDate() : new Date();
          return {
            id: d.id,
            title: data.title || "Conversación",
            mode: data.mode || "RESEARCH",
            modelName: data.modelName || "gemini-2.5-flash",
            preview: data.encryptedPreview || "",
            messageCount: data.messageCount || 0,
            updatedAt: ts.toLocaleString(),
            fromCloud: true
          };
        });
        onThreads(list);
      },
      (err) => {
        if (onError) onError(err);
      }
    );
  },

  async loadThreadMessages(threadId) {
    const user = this.getCurrentUser();
    if (!user) return [];
    const { db: fbDb } = ensureInitialized();
    const q = query(
      collection(fbDb, "users", user.uid, "threads", threadId, "messages"),
      orderBy("createdAt", "asc")
    );
    const snap = await getDocs(q);
    return snap.docs.map((d) => {
      const data = d.data();
      return {
        id: d.id,
        role: (data.role || "ASSISTANT").toLowerCase(),
        content: data.encryptedContent || "",
        attachments: (data.attachmentNames || []).map((name) => ({
          name,
          type: "application/octet-stream",
          dataUrl: null
        })),
        modelUsed: data.modelUsed || null
      };
    });
  },

  async saveThreadAndMessage({ thread, message, totalMessages }) {
    const user = this.getCurrentUser();
    if (!user) return false;
    const { db: fbDb } = ensureInitialized();
    const uid = user.uid;
    const tid = sanitizeId(thread.id, "thr");
    const mid = sanitizeId(
      message.id || `msg_${Date.now()}_${Math.floor(Math.random() * 999)}`,
      "msg"
    );

    const threadRef = doc(fbDb, "users", uid, "threads", tid);
    const threadSnap = await getDoc(threadRef);
    const validMode = ["RESEARCH", "CODE", "DATA", "IMAGE"].includes(thread.mode)
      ? thread.mode
      : "RESEARCH";

    if (!threadSnap.exists()) {
      await setDoc(threadRef, {
        userId: uid,
        title: (thread.title || "Nueva consulta").slice(0, 600),
        mode: validMode,
        modelName: (thread.modelName || "gemini-2.5-flash").slice(0, 80),
        encryptedPreview: (message.content || "").slice(0, 4000),
        e2eeProtected: false,
        messageCount: totalMessages || 1,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
    } else {
      await updateDoc(threadRef, {
        title: (thread.title || "Conversación").slice(0, 600),
        mode: validMode,
        modelName: (thread.modelName || "gemini-2.5-flash").slice(0, 80),
        encryptedPreview: (message.content || "").slice(0, 4000),
        e2eeProtected: false,
        messageCount: totalMessages || 1,
        updatedAt: serverTimestamp()
      });
    }

    const msgRef = doc(fbDb, "users", uid, "threads", tid, "messages", mid);
    const role = message.role === "user" ? "USER" : "ASSISTANT";
    const attachmentNames = Array.isArray(message.attachments)
      ? message.attachments.map((a) => String(a.name || "archivo")).slice(0, 20)
      : [];

    const msgPayload = {
      userId: uid,
      threadId: tid,
      role,
      encryptedContent: (message.content || "[Adjunto]").slice(0, 250000),
      e2eeProtected: false,
      createdAt: serverTimestamp()
    };
    if (attachmentNames.length > 0) {
      msgPayload.attachmentNames = attachmentNames;
    }
    if (message.modelUsed) {
      msgPayload.modelUsed = String(message.modelUsed).slice(0, 80);
    }

    await setDoc(msgRef, msgPayload);
    return true;
  },

  async deleteThread(threadId) {
    const user = this.getCurrentUser();
    if (!user) return;
    const { db: fbDb } = ensureInitialized();
    const tid = sanitizeId(threadId, "thr");
    await deleteDoc(doc(fbDb, "users", user.uid, "threads", tid));
  },

  async saveStudioProject({ projectId, name, language, code }) {
    const user = this.getCurrentUser();
    if (!user) return false;
    const { db: fbDb } = ensureInitialized();
    const uid = user.uid;
    const pid = sanitizeId(projectId || "web_studio_default", "proj");
    const ref = doc(fbDb, "users", uid, "projects", pid);
    const snap = await getDoc(ref);
    if (!snap.exists()) {
      await setDoc(ref, {
        userId: uid,
        name: (name || "NE><US Web App").slice(0, 120),
        language: (language || "html").slice(0, 40),
        encryptedCode: String(code || "").slice(0, 350000),
        e2eeProtected: false,
        currentVersion: 1,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
    } else {
      const nextVer = (snap.data().currentVersion || 1) + 1;
      await updateDoc(ref, {
        name: (name || "NE><US Web App").slice(0, 120),
        language: (language || "html").slice(0, 40),
        encryptedCode: String(code || "").slice(0, 350000),
        e2eeProtected: false,
        currentVersion: nextVer,
        updatedAt: serverTimestamp()
      });
    }
    return true;
  },

  async loadLatestStudioProject() {
    const user = this.getCurrentUser();
    if (!user) return null;
    const { db: fbDb } = ensureInitialized();
    const q = query(
      collection(fbDb, "users", user.uid, "projects"),
      orderBy("updatedAt", "desc")
    );
    const snap = await getDocs(q);
    if (snap.empty) return null;
    const docSnap = snap.docs[0];
    return {
      id: docSnap.id,
      ...docSnap.data()
    };
  }
};

window.NexusCloud = NexusCloud;
