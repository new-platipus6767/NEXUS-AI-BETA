import { NexusCloud } from "./firebase-cloud.js?v=15";

const STORAGE_KEY = "nexus_ai_web_state_v2";
const GEMINI_KEY_STORAGE = "nexus_gemini_api_key";
const GEMINI_KEY2_STORAGE = "nexus_gemini_api_key_secondary";
const COMPAT_KEY_STORAGE = "nexus_compat_api_key";
const DEFAULT_GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";

const DEFAULT_STUDIO_HTML = `<!DOCTYPE html>
<html lang="es">
<head>
  <meta charset="UTF-8" />
  <style>
    body {
      margin: 0;
      min-height: 100vh;
      display: grid;
      place-items: center;
      font-family: system-ui, sans-serif;
      background: linear-gradient(135deg, #eff6ff, #dbeafe);
      color: #0f172a;
    }
    .card {
      padding: 28px;
      border-radius: 24px;
      background: rgba(255,255,255,0.78);
      backdrop-filter: blur(18px);
      border: 1px solid rgba(255,255,255,0.9);
      box-shadow: 0 18px 40px rgba(37,99,235,0.18);
      text-align: center;
    }
    button {
      margin-top: 12px;
      padding: 10px 18px;
      border-radius: 999px;
      border: none;
      background: #2563eb;
      color: white;
      font-weight: 600;
      cursor: pointer;
    }
  </style>
</head>
<body>
  <div class="card">
    <h2>NE&gt;&lt;US Web Studio</h2>
    <p>Edita el código HTML/CSS/JS y observa el resultado en vivo.</p>
    <button onclick="document.querySelector('p').textContent='¡Liquid Glass funcionando en vivo!'">
      Probar interactividad
    </button>
  </div>
</body>
</html>`;

const state = loadState();
let pendingAttachments = [];
let recognition = null;
let isListening = false;
let cloudUser = null;
let unsubscribeCloudThreads = null;
let nodeServerInfo = { available: false, serverAiReady: false, baseUrl: "" };

let activeChatAbortController = null;

function stripThinkingMessages(threads) {
  if (!Array.isArray(threads)) return [];
  return threads.map((t) => ({
    ...t,
    messages: Array.isArray(t.messages)
      ? t.messages.filter((m) => m && !String(m.id || "").startsWith("msg_thinking_"))
      : []
  }));
}

function msIconHtml(name, extraClass = "ms-icon-sm") {
  return `<span class="ms-icon ${extraClass}" aria-hidden="true">${name}</span>`;
}

function loadState() {
  const defaults = {
    authenticated: false,
    devMode: false,
    userLabel: "Usuario",
    theme: "light",
    accent: "blue",
    fontScale: 100,
    highContrast: false,
    forcedOffline: false,
    sendOnEnter: true,
    autoSaveHistory: true,
    temperature: 0.7,
    customSystemPrompt: "",
    autoConvertSvg: true,
    svgDefaultScale: 2,
    jpegQuality: 92,
    alertsEnabled: true,
    accessPin: "",
    aiProvider: "auto_keyless",
    compatBaseUrl: "http://localhost:11434/v1",
    compatModel: "llama3.2",
    mode: "RESEARCH",
    webSearch: false,
    deepResearch: false,
    serverUrl: "",
    studioCode: DEFAULT_STUDIO_HTML,
    threads: [],
    activeThreadId: null
  };
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (parsed && Array.isArray(parsed.threads)) {
        parsed.threads = stripThinkingMessages(parsed.threads);
      }
      return { ...defaults, ...parsed };
    }
  } catch (_) {}
  return defaults;
}

function saveStateLocal() {
  const cleanThreads = state.autoSaveHistory === false ? [] : stripThinkingMessages(state.threads);
  try {
    const serializable = {
      ...state,
      threads: cleanThreads
    };
    localStorage.setItem(STORAGE_KEY, JSON.stringify(serializable));
  } catch (_) {
    // Fallback if large generated PNG/JPEG data URLs hit browser localStorage quota
    try {
      const compactThreads = cleanThreads.map((t, tIdx) => ({
        ...t,
        messages: (t.messages || []).map((m, mIdx, arr) => {
          const keepHeavy = tIdx === 0 && mIdx >= arr.length - 4;
          if (keepHeavy) return m;
          const compactMsg = { ...m };
          if (Array.isArray(compactMsg.generatedImages)) {
            compactMsg.generatedImages = compactMsg.generatedImages.map((img) => ({
              mimeType: img.mimeType,
              svgCode: img.svgCode,
              autoConvertedFromSvg: img.autoConvertedFromSvg
            }));
          }
          if (Array.isArray(compactMsg.attachments)) {
            compactMsg.attachments = compactMsg.attachments.map((att) => ({
              name: att.name,
              type: att.type,
              isSvgConverted: att.isSvgConverted,
              originalSvgName: att.originalSvgName
            }));
          }
          return compactMsg;
        })
      }));
      localStorage.setItem(STORAGE_KEY, JSON.stringify({ ...state, threads: compactThreads }));
    } catch (_) {}
  }
}

function getStoredGeminiApiKey() {
  try {
    return (localStorage.getItem(GEMINI_KEY_STORAGE) || "").trim();
  } catch (_) {
    return "";
  }
}

function setStoredGeminiApiKey(key) {
  try {
    const clean = (key || "").trim();
    if (clean) {
      localStorage.setItem(GEMINI_KEY_STORAGE, clean);
    } else {
      localStorage.removeItem(GEMINI_KEY_STORAGE);
    }
  } catch (_) {}
}

function getStoredSecondaryApiKey() {
  try {
    return (localStorage.getItem(GEMINI_KEY2_STORAGE) || "").trim();
  } catch (_) {
    return "";
  }
}

function setStoredSecondaryApiKey(key) {
  try {
    const clean = (key || "").trim();
    if (clean) {
      localStorage.setItem(GEMINI_KEY2_STORAGE, clean);
    } else {
      localStorage.removeItem(GEMINI_KEY2_STORAGE);
    }
  } catch (_) {}
}

function getStoredCompatApiKey() {
  try {
    return (localStorage.getItem(COMPAT_KEY_STORAGE) || "").trim();
  } catch (_) {
    return "";
  }
}

function setStoredCompatApiKey(key) {
  try {
    const clean = (key || "").trim();
    if (clean) {
      localStorage.setItem(COMPAT_KEY_STORAGE, clean);
    } else {
      localStorage.removeItem(COMPAT_KEY_STORAGE);
    }
  } catch (_) {}
}

function getGeminiApiBaseUrl() {
  const custom = (state.geminiEndpoint || "").trim().replace(/\/+$/, "");
  if (custom && /^https?:\/\//i.test(custom)) return custom;
  return DEFAULT_GEMINI_BASE_URL;
}

function getConfiguredApiKeys({ forImage = false } = {}) {
  const k1 = getStoredGeminiApiKey();
  const k2 = getStoredSecondaryApiKey();
  const priority = state.keyPriority || "primary_first";
  let ordered;
  if (priority === "secondary_first") {
    ordered = [k2, k1];
  } else if (priority === "secondary_for_images" && forImage) {
    ordered = [k2, k1];
  } else {
    ordered = [k1, k2];
  }
  return ordered.filter((k, idx, arr) => Boolean(k) && arr.indexOf(k) === idx);
}

function hasAnyGeminiApiKey() {
  return getConfiguredApiKeys().length > 0;
}

const GOOGLE_LOGO_SVG_HTML = `<svg class="google-logo-svg" viewBox="0 0 24 24" width="16" height="16" aria-hidden="true"><path fill="#4285F4" d="M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92c-.26 1.37-1.04 2.53-2.21 3.31v2.77h3.57c2.08-1.92 3.28-4.74 3.28-8.09z"/><path fill="#34A853" d="M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.77c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.18v2.84C3.99 20.53 7.7 23 12 23z"/><path fill="#FBBC05" d="M5.84 14.09c-.22-.66-.35-1.36-.35-2.09s.13-1.43.35-2.09V7.06H2.18C1.43 8.55 1 10.22 1 12s.43 3.45 1.18 4.94l2.85-2.22.81-.63z"/><path fill="#EA4335" d="M12 5.38c1.62 0 3.06.56 4.21 1.64l3.15-3.15C17.45 2.09 14.97 1 12 1 7.7 1 3.99 3.47 2.18 7.06l3.66 2.84c.87-2.6 3.3-4.52 6.16-4.52z"/></svg>`;

// DOM refs
const authGate = document.getElementById("auth-gate");
const authErrorBanner = document.getElementById("auth-error-banner");
const appShell = document.getElementById("app-shell");
const devBadge = document.getElementById("dev-badge");
const syncBadge = document.getElementById("sync-badge");
const sessionUserLabel = document.getElementById("session-user-label");
const googleAccountLabel = document.getElementById("google-account-label");
const cloudStatusDetail = document.getElementById("cloud-status-detail");
const librarySyncSubtitle = document.getElementById("library-sync-subtitle");
const messagesList = document.getElementById("messages-list");
const emptyChatState = document.getElementById("empty-chat-state");
const starterCards = document.getElementById("starter-cards");
const emptyGreeting = document.getElementById("empty-greeting");
const promptInput = document.getElementById("prompt-input");
const attachmentsStrip = document.getElementById("attachments-strip");
const dragOverlay = document.getElementById("drag-overlay");
const codeEditorTextarea = document.getElementById("code-editor-textarea");
const livePreviewFrame = document.getElementById("live-preview-frame");
const libraryList = document.getElementById("library-threads-list");
const toolsModal = document.getElementById("tools-modal");
const serverUrlInput = document.getElementById("server-url-input");
const apiKeyNotice = document.getElementById("api-key-notice");
const geminiApiKeyInput = document.getElementById("gemini-api-key-input");
const geminiKeyStatus = document.getElementById("gemini-key-status");
const btnClearGeminiKey = document.getElementById("btn-clear-gemini-key");
const geminiApiKey2Input = document.getElementById("gemini-api-key2-input");
const geminiKey2Status = document.getElementById("gemini-key2-status");
const btnClearGeminiKey2 = document.getElementById("btn-clear-gemini-key2");
const geminiKeyPrioritySelect = document.getElementById("gemini-key-priority");
const geminiEndpointInput = document.getElementById("gemini-endpoint-input");
const aiProviderSelect = document.getElementById("ai-provider-select");
const compatProviderBox = document.getElementById("compat-provider-box");
const compatBaseUrlInput = document.getElementById("compat-base-url");
const compatModelInput = document.getElementById("compat-model-input");
const compatApiKeyInput = document.getElementById("compat-api-key-input");

const STARTERS_BY_MODE = {
  RESEARCH: [
    "Investiga y compara las últimas novedades de Android 16 y WebAssembly",
    "Redacta una especificación técnica clara para una app multiplataforma",
    "Resume las mejores prácticas para interfaces Liquid Glass"
  ],
  DATA: [
    "Analiza estos ingresos: Q1 120k, Q2 145k, Q3 138k, Q4 192k y proyecta el siguiente año",
    "Detecta anomalías en estas latencias API: 12, 14, 15, 89, 13 ms"
  ],
  IMAGE: [
    "Describe un concepto visual estilo Liquid Glass azul claro minimalista",
    "Analiza los colores y composición de la imagen que acabo de soltar"
  ],
  CODE: [
    "Crea una landing page interactiva con barra Liquid Glass en HTML y CSS",
    "Genera un panel de métricas responsive con JavaScript puro"
  ]
};

function getServerBaseUrl() {
  const custom = (state.serverUrl || "").trim().replace(/\/+$/, "");
  if (custom) return custom;
  if (window.location.protocol.startsWith("http")) {
    return window.location.origin;
  }
  return "";
}

async function detectNodeServer() {
  const base = getServerBaseUrl();
  if (!base) {
    nodeServerInfo = { available: false, serverAiReady: false, baseUrl: "" };
    updateSyncStatusUi();
    return;
  }
  try {
    const res = await fetch(`${base}/api/health`, { method: "GET" });
    const ct = res.headers.get("content-type") || "";
    if (res.ok && ct.includes("application/json")) {
      const data = await res.json();
      if (data && data.ok) {
        nodeServerInfo = {
          available: true,
          serverAiReady: Boolean(data.serverAiReady),
          baseUrl: base
        };
        await pullStateFromNodeServer();
        updateSyncStatusUi();
        return;
      }
    }
  } catch (_) {}
  nodeServerInfo = { available: false, serverAiReady: false, baseUrl: "" };
  updateSyncStatusUi();
}

async function pullStateFromNodeServer() {
  if (!nodeServerInfo.available) return;
  try {
    const res = await fetch(`${nodeServerInfo.baseUrl}/api/state`);
    if (!res.ok) return;
    const db = await res.json();
    if (Array.isArray(db.threads) && db.threads.length > 0 && !cloudUser) {
      state.threads = db.threads;
      if (!state.activeThreadId) state.activeThreadId = db.threads[0].id;
      saveStateLocal();
      renderMessages();
      renderLibrary();
    }
    if (typeof db.studioCode === "string" && db.studioCode.trim()) {
      state.studioCode = db.studioCode;
      codeEditorTextarea.value = db.studioCode;
      saveStateLocal();
    }
  } catch (_) {}
}

async function pushThreadToNodeServer(thread) {
  if (!nodeServerInfo.available) return;
  try {
    await fetch(`${nodeServerInfo.baseUrl}/api/threads`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ thread, studioCode: state.studioCode })
    });
  } catch (_) {}
}

function updateApiKeyUi() {
  const savedKey = getStoredGeminiApiKey();
  const savedKey2 = getStoredSecondaryApiKey();
  const savedCompatKey = getStoredCompatApiKey();
  const hasKey = Boolean(savedKey);
  const hasKey2 = Boolean(savedKey2);
  const hasAny = hasKey || hasKey2;
  const provider = state.aiProvider || "auto_keyless";

  if (geminiApiKeyInput && geminiApiKeyInput.value !== savedKey) {
    geminiApiKeyInput.value = savedKey;
  }
  if (geminiApiKey2Input && geminiApiKey2Input.value !== savedKey2) {
    geminiApiKey2Input.value = savedKey2;
  }
  if (geminiKeyPrioritySelect) {
    geminiKeyPrioritySelect.value = state.keyPriority || "primary_first";
  }
  if (geminiEndpointInput && geminiEndpointInput.value !== (state.geminiEndpoint || "")) {
    geminiEndpointInput.value = state.geminiEndpoint || "";
  }
  if (aiProviderSelect) {
    aiProviderSelect.value = provider;
  }
  if (compatProviderBox) {
    compatProviderBox.classList.toggle("hidden", provider !== "openai_compat");
  }
  if (compatBaseUrlInput && compatBaseUrlInput.value !== (state.compatBaseUrl || "http://localhost:11434/v1")) {
    compatBaseUrlInput.value = state.compatBaseUrl || "http://localhost:11434/v1";
  }
  if (compatModelInput && compatModelInput.value !== (state.compatModel || "llama3.2")) {
    compatModelInput.value = state.compatModel || "llama3.2";
  }
  if (compatApiKeyInput && compatApiKeyInput.value !== savedCompatKey) {
    compatApiKeyInput.value = savedCompatKey;
  }

  if (apiKeyNotice) {
    const needsGeminiNotice = provider === "gemini" && !hasAny && !nodeServerInfo.serverAiReady;
    apiKeyNotice.classList.toggle("hidden", !needsGeminiNotice);
  }
  const cloudSuffix = cloudUser ? " · En cuenta Google" : " · Local";
  if (geminiKeyStatus) {
    geminiKeyStatus.textContent = hasKey
      ? `AI Studio guardada (${savedKey.slice(0, 6)}••••)${cloudSuffix}`
      : "Sin API Key de AI Studio";
    geminiKeyStatus.className = `key-status-pill ${hasKey ? "ready" : "missing"}`;
  }
  if (btnClearGeminiKey) {
    btnClearGeminiKey.classList.toggle("hidden", !hasKey);
  }
  if (geminiKey2Status) {
    geminiKey2Status.textContent = hasKey2
      ? `Gemini guardada (${savedKey2.slice(0, 6)}••••)${cloudSuffix}`
      : "Sin API Key de Gemini";
    geminiKey2Status.className = `key-status-pill ${hasKey2 ? "ready" : "missing"}`;
  }
  if (btnClearGeminiKey2) {
    btnClearGeminiKey2.classList.toggle("hidden", !hasKey2);
  }
}

function getActiveEngineLabel() {
  const provider = state.aiProvider || "auto_keyless";
  const hasKey = hasAnyGeminiApiKey();
  if (provider === "browser_local") return { icon: "memory", label: "IA Local" };
  if (provider === "openai_compat") return { icon: "hub", label: "OpenAI / Ollama" };
  if (provider === "keyless_free") return { icon: "auto_awesome", label: "IA Sin Key" };
  if (provider === "gemini") {
    return hasKey
      ? { icon: "auto_awesome", label: "Gemini Directo" }
      : { icon: "key", label: "Falta Key Gemini" };
  }
  return hasKey
    ? { icon: "auto_awesome", label: "Gemini Directo" }
    : { icon: "auto_awesome", label: "IA Sin Key" };
}

function updateSyncStatusUi() {
  updateApiKeyUi();
  const hasKey = hasAnyGeminiApiKey();
  const engine = getActiveEngineLabel();
  const summaryEl = document.getElementById("settings-account-summary");
  if (state.forcedOffline) {
    syncBadge.innerHTML = `${msIconHtml("cloud_off")}<span>Modo Offline</span>`;
    syncBadge.className = "status-badge online";
    googleAccountLabel.textContent = "Sin conexión forzada (trabajando solo en local)";
    cloudStatusDetail.textContent = "El modo sin conexión está activado. No se envían peticiones externas.";
    librarySyncSubtitle.textContent = "Modo Offline: guardado localmente en tu navegador.";
    document.getElementById("btn-connect-google").textContent = "Modo Offline activo";
  } else if (cloudUser) {
    syncBadge.innerHTML = `${GOOGLE_LOGO_SVG_HTML}<span>${engine.label}</span>`;
    syncBadge.className = "status-badge online";
    googleAccountLabel.textContent = `Google: ${cloudUser.email || cloudUser.displayName}`;
    cloudStatusDetail.textContent =
      "Conectado con tu cuenta de Google. Tus chats, claves y proyectos se sincronizan automáticamente.";
    librarySyncSubtitle.textContent = "Sincronizado con tu cuenta de Google.";
    const btnConnect = document.getElementById("btn-connect-google");
    if (btnConnect) {
      btnConnect.innerHTML = `${GOOGLE_LOGO_SVG_HTML}<span>Sesión iniciada</span>`;
    }
  } else if (nodeServerInfo.available) {
    syncBadge.innerHTML = `${msIconHtml("dns")}<span>Servidor Node</span>`;
    syncBadge.className = "status-badge online";
    googleAccountLabel.textContent = "Sin cuenta Google (usando servidor Node)";
    cloudStatusDetail.textContent = `Conectado al servidor backend (${nodeServerInfo.baseUrl}).`;
    librarySyncSubtitle.textContent = "Guardado en el servidor backend.";
    const btnConnect = document.getElementById("btn-connect-google");
    if (btnConnect) {
      btnConnect.innerHTML = `${GOOGLE_LOGO_SVG_HTML}<span>Iniciar sesión con Google</span>`;
    }
  } else {
    syncBadge.innerHTML = `${msIconHtml(engine.icon)}<span>${engine.label}</span>`;
    syncBadge.className = "status-badge online";
    googleAccountLabel.textContent = hasKey
      ? "Modo local · Gemini Key activa (opcional: inicia sesión con Google)"
      : "IA gratuita integrada lista sin API Key (opcional: inicia sesión con Google)";
    cloudStatusDetail.textContent =
      "Tus chats se guardan en tu navegador. La IA responde directamente sin clave de Gemini ni Google AI Studio.";
    librarySyncSubtitle.textContent = "Guardado localmente en tu navegador.";
    const btnConnect = document.getElementById("btn-connect-google");
    if (btnConnect) {
      btnConnect.innerHTML = `${GOOGLE_LOGO_SVG_HTML}<span>Iniciar sesión con Google</span>`;
    }
  }
  if (summaryEl) {
    summaryEl.textContent = cloudUser
      ? `Cuenta conectada: ${cloudUser.email || cloudUser.displayName} · Motor: ${engine.label}`
      : `Modo Local activo · Motor: ${engine.label} · Guardado en este navegador.`;
  }
}

function getEffectiveThemeMode() {
  if (state.theme === "system") {
    return window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light";
  }
  return state.theme || "light";
}

function applyTheme() {
  document.documentElement.setAttribute("data-theme", getEffectiveThemeMode());
  document.documentElement.setAttribute("data-accent", state.accent || "blue");
  document.documentElement.setAttribute("data-contrast", state.highContrast ? "high" : "normal");
  document.documentElement.style.setProperty("--font-scale", ((state.fontScale || 100) / 100).toString());

  document.querySelectorAll("[data-theme-set]").forEach((b) => {
    b.classList.toggle("active", b.dataset.themeSet === (state.theme || "light"));
  });
  document.querySelectorAll("[data-accent-set]").forEach((b) => {
    b.classList.toggle("active", b.dataset.accentSet === (state.accent || "blue"));
  });
  document.querySelectorAll(".font-preset-btn").forEach((b) => {
    b.classList.toggle("active", Math.abs(Number(b.dataset.fontPreset) - (state.fontScale || 100)) < 5);
  });

  const range = document.getElementById("font-scale-range");
  const val = document.getElementById("font-scale-val");
  if (range) range.value = state.fontScale || 100;
  if (val) val.textContent = `${state.fontScale || 100}%`;

  const syncSettingsInputs = () => {
    const chkOffline = document.getElementById("toggle-forced-offline");
    const chkEnter = document.getElementById("toggle-send-on-enter");
    const chkAutoSave = document.getElementById("toggle-autosave-history");
    const chkHighContrast = document.getElementById("toggle-high-contrast");
    const chkAutoSvg = document.getElementById("toggle-auto-svg");
    const chkAlerts = document.getElementById("toggle-alerts-enabled");
    const tempRange = document.getElementById("temperature-range");
    const tempVal = document.getElementById("temp-val");
    const sysPromptEl = document.getElementById("custom-system-prompt");
    const svgScaleEl = document.getElementById("settings-svg-scale");
    const modalScaleEl = document.getElementById("svg-conv-scale");
    const jpegRange = document.getElementById("jpeg-quality-range");
    const jpegVal = document.getElementById("jpeg-quality-val");

    if (chkOffline) chkOffline.checked = Boolean(state.forcedOffline);
    if (chkEnter) chkEnter.checked = state.sendOnEnter !== false;
    if (chkAutoSave) chkAutoSave.checked = state.autoSaveHistory !== false;
    if (chkHighContrast) chkHighContrast.checked = Boolean(state.highContrast);
    if (chkAutoSvg) chkAutoSvg.checked = state.autoConvertSvg !== false;
    if (chkAlerts) chkAlerts.checked = state.alertsEnabled !== false;
    if (tempRange) tempRange.value = Math.round((Number(state.temperature ?? 0.7)) * 10);
    if (tempVal) tempVal.textContent = (Number(state.temperature ?? 0.7)).toFixed(1);
    if (sysPromptEl && sysPromptEl.value !== (state.customSystemPrompt || "")) {
      sysPromptEl.value = state.customSystemPrompt || "";
    }
    if (svgScaleEl) svgScaleEl.value = String(state.svgDefaultScale || 2);
    if (modalScaleEl) modalScaleEl.value = String(state.svgDefaultScale || 2);
    if (jpegRange) jpegRange.value = Number(state.jpegQuality || 92);
    if (jpegVal) jpegVal.textContent = `${Number(state.jpegQuality || 92)}%`;
  };
  syncSettingsInputs();
}

function syncAuthView() {
  if (state.authenticated || cloudUser) {
    authGate.classList.add("hidden");
    appShell.classList.remove("hidden");
    devBadge.classList.toggle("hidden", !state.devMode || Boolean(cloudUser));
    sessionUserLabel.textContent = cloudUser
      ? `Sesión: ${cloudUser.email || cloudUser.displayName}`
      : "Sesión: Modo Developer";
  } else {
    authGate.classList.remove("hidden");
    appShell.classList.add("hidden");
  }
  updateSyncStatusUi();
}

function getActiveThread() {
  if (!state.activeThreadId) return null;
  return state.threads.find((t) => t.id === state.activeThreadId) || null;
}

function ensureThread(firstPrompt) {
  let thread = getActiveThread();
  if (!thread) {
    thread = {
      id: `thr_${Date.now()}`,
      title: (firstPrompt || "Nueva conversación").slice(0, 60),
      mode: state.mode || "RESEARCH",
      modelName: document.getElementById("model-select")?.value || "gemini-3.5-flash-lite",
      updatedAt: new Date().toLocaleString(),
      messages: []
    };
    state.threads.unshift(thread);
    state.activeThreadId = thread.id;
  }
  return thread;
}

function renderStarters() {
  const greetings = {
    RESEARCH: "¡Hola! Qué bueno verte por aquí",
    DATA: "Vamos a explorar tus datos",
    IMAGE: "¿Qué creamos juntos hoy?",
    CODE: "¿Qué programamos juntos hoy?"
  };
  emptyGreeting.textContent = greetings[state.mode] || greetings.RESEARCH;
  const list = STARTERS_BY_MODE[state.mode] || STARTERS_BY_MODE.RESEARCH;
  starterCards.innerHTML = "";
  list.forEach((text) => {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "starter-btn";
    btn.textContent = text;
    btn.addEventListener("click", () => {
      promptInput.value = text;
      sendCurrentPrompt();
    });
    starterCards.appendChild(btn);
  });
}

function triggerDownloadDataUrl(dataUrl, filename) {
  const a = document.createElement("a");
  a.href = dataUrl;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
}

function formatBytes(bytes) {
  if (!bytes || bytes <= 0) return "0 B";
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function showToastPill(msg) {
  let toast = document.getElementById("toast-pill");
  if (!toast) {
    toast = document.createElement("div");
    toast.id = "toast-pill";
    toast.className = "toast-pill";
    document.body.appendChild(toast);
  }
  toast.innerHTML = `${msIconHtml("auto_awesome")}<span>${escapeHtml(msg)}</span>`;
  toast.classList.add("visible");
  clearTimeout(toast._timer);
  toast._timer = setTimeout(() => {
    toast.classList.remove("visible");
  }, 3200);
}

let currentPreviewText = "";
let currentPreviewName = "";
function openTextPreview(name, content, sizeBytes, lineCount) {
  currentPreviewText = content || "";
  currentPreviewName = name || "Texto empaquetado";
  const modal = document.getElementById("text-preview-modal");
  const title = document.getElementById("text-preview-title");
  const meta = document.getElementById("text-preview-meta");
  const body = document.getElementById("text-preview-body");
  if (!modal || !title || !body) return;

  title.textContent = currentPreviewName;
  const lines = lineCount || (content ? content.split("\n").length : 0);
  const size = formatBytes(sizeBytes || (content ? new Blob([content]).size : 0));
  const charCount = (content || "").length;
  if (meta) {
    meta.textContent = `${lines} líneas · ${charCount.toLocaleString()} caracteres · ${size}`;
  }
  body.textContent = content || "(vacío)";
  modal.classList.remove("hidden");
}

function closeTextPreview() {
  const modal = document.getElementById("text-preview-modal");
  if (modal) modal.classList.add("hidden");
}

function packageTextAsAttachment(text, customName = null) {
  const trimmed = String(text || "").trim();
  if (!trimmed) return null;
  const lines = trimmed.split("\n");
  const lineCount = lines.length;
  const sizeBytes = new Blob([trimmed]).size;

  let name = customName;
  if (!name) {
    if (/^\s*[\{\[][\s\S]*[\}\]]\s*$/.test(trimmed)) {
      try {
        JSON.parse(trimmed);
        name = `datos_${Date.now()}.json`;
      } catch (_) {}
    }
    if (!name && /<!doctype\s+html|<html|<body|<script|<div[\s>]/i.test(trimmed)) {
      name = `codigo_${Date.now()}.html`;
    }
    if (!name && /(import\s+.*?from|export\s+const|function\s+[a-zA-Z0-9_]+\s*\(|class\s+[a-zA-Z0-9_]+)/.test(trimmed)) {
      name = `codigo_${Date.now()}.ts`;
    }
    if (!name && /(def\s+[a-zA-Z0-9_]+\s*\(|import\s+[a-zA-Z0-9_]+|from\s+[a-zA-Z0-9_]+\s+import)/.test(trimmed)) {
      name = `script_${Date.now()}.py`;
    }
    if (!name) {
      const firstLine = lines[0].replace(/^[#\/\*\-\s\d\.\:\>]+/, "").trim();
      if (firstLine && firstLine.length > 3 && firstLine.length < 35 && !/[<>{}\[\];=]/.test(firstLine)) {
        const safeSlug = firstLine.replace(/[^a-zA-Z0-9_\u00C0-\u017F\s\-]/g, "").trim().replace(/\s+/g, "_");
        if (safeSlug) name = `${safeSlug.slice(0, 28)}.txt`;
      }
    }
    if (!name) {
      const idx = pendingAttachments.filter((a) => a.isPastedSnippet).length + 1;
      name = `Texto pegado ${idx}.txt`;
    }
  }

  const attachment = {
    name,
    type: name.endsWith(".json")
      ? "application/json"
      : name.endsWith(".html")
      ? "text/html"
      : name.endsWith(".py") || name.endsWith(".ts") || name.endsWith(".js")
      ? "text/plain"
      : "text/plain",
    dataUrl: null,
    textContent: trimmed,
    sizeBytes,
    lineCount,
    isPastedSnippet: true,
    createdAt: Date.now()
  };

  pendingAttachments.push(attachment);
  renderAttachments();
  showToastPill(`Texto largo empaquetado como archivo (${lineCount} líneas · ${formatBytes(sizeBytes)})`);
  return attachment;
}

function renderAttachments() {
  if (pendingAttachments.length === 0) {
    attachmentsStrip.classList.add("hidden");
    attachmentsStrip.innerHTML = "";
    return;
  }
  attachmentsStrip.classList.remove("hidden");
  attachmentsStrip.innerHTML = "";
  pendingAttachments.forEach((att, idx) => {
    const chip = document.createElement("div");
    chip.className = "attach-chip";
    const isTextDoc = att.textContent && (!att.dataUrl || !att.type?.startsWith("image/"));

    if (att.dataUrl && att.type.startsWith("image/")) {
      const img = document.createElement("img");
      img.src = att.dataUrl;
      img.alt = att.name;
      chip.appendChild(img);
    } else if (isTextDoc) {
      chip.classList.add("text-artifact");
      const iconSpan = document.createElement("span");
      iconSpan.className = "ms-icon ms-icon-sm";
      iconSpan.style.color = "var(--primary)";
      iconSpan.textContent = /\.(json|js|ts|py|html|css|sql|sh)$/i.test(att.name) ? "code" : "description";
      chip.appendChild(iconSpan);
    }

    const nameSpan = document.createElement("span");
    nameSpan.className = "chip-name";
    nameSpan.textContent = att.name;
    chip.appendChild(nameSpan);

    if (isTextDoc) {
      const lines = att.lineCount || att.textContent.split("\n").length;
      const sizeStr = formatBytes(att.sizeBytes || new Blob([att.textContent]).size);
      const metaBadge = document.createElement("span");
      metaBadge.className = "chip-badge";
      metaBadge.textContent = `${lines} lín · ${sizeStr}`;
      chip.appendChild(metaBadge);

      const viewBtn = document.createElement("button");
      viewBtn.type = "button";
      viewBtn.className = "chip-dl-btn";
      viewBtn.title = "Ver contenido";
      viewBtn.innerHTML = `${msIconHtml("visibility")}<span>Ver</span>`;
      viewBtn.addEventListener("click", () => openTextPreview(att.name, att.textContent, att.sizeBytes, lines));
      chip.appendChild(viewBtn);

      if (att.isPastedSnippet) {
        const unpackBtn = document.createElement("button");
        unpackBtn.type = "button";
        unpackBtn.className = "chip-dl-btn";
        unpackBtn.title = "Desempaquetar y editar en el campo de texto";
        unpackBtn.innerHTML = `${msIconHtml("unarchive")}<span>Extraer</span>`;
        unpackBtn.addEventListener("click", () => {
          pendingAttachments.splice(idx, 1);
          renderAttachments();
          promptInput.value = (promptInput.value ? promptInput.value + "\n\n" : "") + att.textContent;
          promptInput.focus();
          showToastPill("Texto desempaquetado en el campo de texto");
        });
        chip.appendChild(unpackBtn);
      }
    }

    if (att.isSvgConverted && att.dataUrl) {
      const badge = document.createElement("span");
      badge.className = "chip-badge";
      badge.textContent = "SVG→PNG/JPG";
      chip.appendChild(badge);

      const baseName = (att.originalSvgName || att.name || "imagen").replace(/\.(svg|png|jpe?g)$/i, "");
      const dlPng = document.createElement("button");
      dlPng.type = "button";
      dlPng.className = "chip-dl-btn";
      dlPng.title = "Descargar PNG convertido";
      dlPng.innerHTML = `${msIconHtml("download")}<span>PNG</span>`;
      dlPng.addEventListener("click", () => triggerDownloadDataUrl(att.dataUrl, `${baseName}.png`));
      chip.appendChild(dlPng);

      if (att.jpgDataUrl) {
        const dlJpg = document.createElement("button");
        dlJpg.type = "button";
        dlJpg.className = "chip-dl-btn";
        dlJpg.title = "Descargar JPEG convertido";
        dlJpg.innerHTML = `${msIconHtml("download")}<span>JPG</span>`;
        dlJpg.addEventListener("click", () => triggerDownloadDataUrl(att.jpgDataUrl, `${baseName}.jpg`));
        chip.appendChild(dlJpg);
      }
    }

    const rm = document.createElement("button");
    rm.type = "button";
    rm.className = "icon-btn-sm";
    rm.style.width = "22px";
    rm.style.height = "22px";
    rm.innerHTML = msIconHtml("close");
    rm.addEventListener("click", () => {
      pendingAttachments.splice(idx, 1);
      renderAttachments();
    });
    chip.appendChild(rm);
    attachmentsStrip.appendChild(chip);
  });
}

function renderMessages() {
  const thread = getActiveThread();
  if (!thread || !Array.isArray(thread.messages) || thread.messages.length === 0) {
    emptyChatState.classList.remove("hidden");
    messagesList.classList.add("hidden");
    messagesList.innerHTML = "";
    renderStarters();
    return;
  }
  emptyChatState.classList.add("hidden");
  messagesList.classList.remove("hidden");
  messagesList.innerHTML = "";

  thread.messages.forEach((msg) => {
    const row = document.createElement("div");
    row.className = `msg-row ${msg.role === "user" ? "user" : "assistant"}`;

    if (msg.role !== "user") {
      const av = document.createElement("div");
      av.className = "msg-avatar";
      av.textContent = "><";
      row.appendChild(av);
    }

    const bubble = document.createElement("div");
    bubble.className = "msg-bubble";

    if (msg.attachments && msg.attachments.length > 0) {
      const attWrap = document.createElement("div");
      attWrap.className = "msg-attachments";
      msg.attachments.forEach((att) => {
        if (att.dataUrl && att.type && att.type.startsWith("image/")) {
          const img = document.createElement("img");
          img.src = att.dataUrl;
          img.alt = att.name;
          img.className = "msg-thumb";
          attWrap.appendChild(img);
        } else {
          const pill = document.createElement("button");
          pill.type = "button";
          pill.className = "msg-file-pill btn-clickable-pill";
          const lines = att.lineCount || (att.textContent ? att.textContent.split("\n").length : null);
          const sizeStr = formatBytes(att.sizeBytes || (att.textContent ? new Blob([att.textContent]).size : 0));
          const subInfo = lines ? ` · ${lines} lín` : "";
          const iconName = /\.(json|js|ts|py|html|css|sql|sh)$/i.test(att.name) ? "code" : "description";
          pill.innerHTML = `${msIconHtml(iconName)}<span>${escapeHtml(att.name)}</span><span class="pill-meta">(${sizeStr}${subInfo})</span>`;
          if (att.textContent) {
            pill.title = "Haz clic para ver el contenido completo";
            pill.addEventListener("click", () => openTextPreview(att.name, att.textContent, att.sizeBytes, lines));
          }
          attWrap.appendChild(pill);
        }
      });
      bubble.appendChild(attWrap);
    }

    const renderedSvgCodes = [];
    if (Array.isArray(msg.generatedImages) && msg.generatedImages.length > 0) {
      msg.generatedImages.forEach((imgItem, idx) => {
        if (!imgItem?.dataUrl) return;
        if (imgItem.svgCode) renderedSvgCodes.push(imgItem.svgCode.trim());
        const mediaCard = document.createElement("div");
        mediaCard.className = "generated-media-card";
        const img = document.createElement("img");
        img.src = imgItem.dataUrl;
        img.alt = `Imagen generada ${idx + 1}`;
        mediaCard.appendChild(img);

        const footer = document.createElement("div");
        footer.className = "generated-media-footer";
        const label = imgItem.autoConvertedFromSvg
          ? `${msg.modelUsed || "Gemini"} · SVG→PNG/JPG`
          : (msg.modelUsed || "Gemini Image");
        footer.innerHTML = `<span>${escapeHtml(label)}</span>`;

        const btnGroup = document.createElement("div");
        btnGroup.style.display = "flex";
        btnGroup.style.gap = "6px";
        btnGroup.style.flexWrap = "wrap";

        const dlPngBtn = document.createElement("button");
        dlPngBtn.type = "button";
        dlPngBtn.className = "btn-primary-sm";
        dlPngBtn.innerHTML = `${msIconHtml("download")}<span>PNG</span>`;
        dlPngBtn.addEventListener("click", () => {
          downloadDataUrlAsFormat(imgItem.dataUrl, "image/png", "png");
        });
        btnGroup.appendChild(dlPngBtn);

        const dlJpgBtn = document.createElement("button");
        dlJpgBtn.type = "button";
        dlJpgBtn.className = "btn-primary-sm";
        dlJpgBtn.innerHTML = `${msIconHtml("download")}<span>JPG</span>`;
        dlJpgBtn.addEventListener("click", () => {
          if (imgItem.jpgDataUrl) {
            triggerDownloadDataUrl(imgItem.jpgDataUrl, `nexus_imagen_${Date.now()}.jpg`);
          } else {
            downloadDataUrlAsFormat(imgItem.dataUrl, "image/jpeg", "jpg");
          }
        });
        btnGroup.appendChild(dlJpgBtn);

        if (imgItem.svgCode) {
          const dlSvgBtn = document.createElement("button");
          dlSvgBtn.type = "button";
          dlSvgBtn.className = "btn-secondary";
          dlSvgBtn.style.padding = "4px 10px";
          dlSvgBtn.style.fontSize = "0.78rem";
          dlSvgBtn.innerHTML = `${msIconHtml("download")}<span>SVG</span>`;
          dlSvgBtn.addEventListener("click", () => {
            downloadFile(`nexus_imagen_${Date.now()}.svg`, imgItem.svgCode, "image/svg+xml");
          });
          btnGroup.appendChild(dlSvgBtn);
        }

        footer.appendChild(btnGroup);
        mediaCard.appendChild(footer);
        bubble.appendChild(mediaCard);
      });
    }

    const codeRegex = /```(\w+)?\n([\s\S]*?)```/g;
    let lastIdx = 0;
    let match;
    const content = msg.content || "";
    while ((match = codeRegex.exec(content)) !== null) {
      if (match.index > lastIdx) {
        bubble.appendChild(document.createTextNode(content.slice(lastIdx, match.index)));
      }
      const lang = (match[1] || "html").toLowerCase();
      const code = match[2];
      const isSvgBlock = lang === "svg" && code.includes("<svg");
      let hasRasterCardForSvg = false;

      if (isSvgBlock) {
        hasRasterCardForSvg = renderedSvgCodes.length > 0;
        if (!hasRasterCardForSvg) {
          const mediaCard = document.createElement("div");
          mediaCard.className = "generated-media-card";
          const stage = document.createElement("div");
          stage.className = "generated-svg-stage";
          try {
            const doc = new DOMParser().parseFromString(code, "image/svg+xml");
            const svgEl = doc.querySelector("svg");
            if (svgEl && !doc.querySelector("parsererror")) {
              svgEl.querySelectorAll("script, foreignObject").forEach((n) => n.remove());
              svgEl.querySelectorAll("*").forEach((el) => {
                [...el.attributes].forEach((attr) => {
                  if (attr.name.toLowerCase().startsWith("on")) {
                    el.removeAttribute(attr.name);
                  }
                });
              });
              stage.appendChild(document.importNode(svgEl, true));
            }
          } catch (_) {}

          if (stage.children.length > 0) {
            hasRasterCardForSvg = true;
            mediaCard.appendChild(stage);
            const footer = document.createElement("div");
            footer.className = "generated-media-footer";
            footer.innerHTML = "<span>SVG→PNG/JPG automático</span>";
            const btnGroup = document.createElement("div");
            btnGroup.style.display = "flex";
            btnGroup.style.gap = "6px";
            btnGroup.style.flexWrap = "wrap";

            const dlPngBtn = document.createElement("button");
            dlPngBtn.type = "button";
            dlPngBtn.className = "btn-primary-sm";
            dlPngBtn.innerHTML = `${msIconHtml("download")}<span>PNG</span>`;
            dlPngBtn.addEventListener("click", () => downloadSvgAsRaster(code, "image/png", "png"));

            const dlJpgBtn = document.createElement("button");
            dlJpgBtn.type = "button";
            dlJpgBtn.className = "btn-primary-sm";
            dlJpgBtn.innerHTML = `${msIconHtml("download")}<span>JPG</span>`;
            dlJpgBtn.addEventListener("click", () => downloadSvgAsRaster(code, "image/jpeg", "jpg"));

            const dlSvgBtn = document.createElement("button");
            dlSvgBtn.type = "button";
            dlSvgBtn.className = "btn-secondary";
            dlSvgBtn.style.padding = "4px 10px";
            dlSvgBtn.style.fontSize = "0.78rem";
            dlSvgBtn.innerHTML = `${msIconHtml("download")}<span>SVG</span>`;
            dlSvgBtn.addEventListener("click", () => {
              downloadFile(`nexus_imagen_${Date.now()}.svg`, code, "image/svg+xml");
            });

            btnGroup.appendChild(dlPngBtn);
            btnGroup.appendChild(dlJpgBtn);
            btnGroup.appendChild(dlSvgBtn);
            footer.appendChild(btnGroup);
            mediaCard.appendChild(footer);
            bubble.appendChild(mediaCard);
          }
        }
      }

      const card = document.createElement("div");
      card.className = "code-block-card";

      const header = document.createElement("div");
      header.className = "code-block-header";
      header.innerHTML = `<span>${escapeHtml(lang.toUpperCase())}</span>`;

      const openBtn = document.createElement("button");
      openBtn.type = "button";
      openBtn.className = "btn-primary-sm";
      openBtn.textContent = "Abrir en Studio";
      openBtn.addEventListener("click", () => {
        state.studioCode = lang === "svg"
          ? `<!DOCTYPE html><html lang="es"><body style="margin:0;min-height:100vh;display:grid;place-items:center;background:#f8fafc;">${code}</body></html>`
          : code;
        codeEditorTextarea.value = state.studioCode;
        saveStateLocal();
        switchTab("view-studio");
        updateStudioPreview();
      });
      header.appendChild(openBtn);

      const pre = document.createElement("pre");
      pre.textContent = code;
      card.appendChild(header);
      card.appendChild(pre);

      if (isSvgBlock && hasRasterCardForSvg) {
        const details = document.createElement("details");
        details.className = "code-block-details";
        const summary = document.createElement("summary");
        summary.textContent = "Ver código SVG";
        details.appendChild(summary);
        details.appendChild(card);
        bubble.appendChild(details);
      } else {
        bubble.appendChild(card);
      }
      lastIdx = match.index + match[0].length;
    }
    if (lastIdx < content.length) {
      bubble.appendChild(document.createTextNode(content.slice(lastIdx)));
    }

    if (msg.needsApiKey) {
      const btnWrap = document.createElement("div");
      btnWrap.style.marginTop = "10px";
      const goBtn = document.createElement("button");
      goBtn.type = "button";
      goBtn.className = "btn-primary-sm";
      goBtn.innerHTML = `${msIconHtml("key")}<span>Pegar API Key en Ajustes</span>`;
      goBtn.addEventListener("click", openSettingsForApiKey);
      btnWrap.appendChild(goBtn);
      bubble.appendChild(btnWrap);
    }

    if (String(msg.id || "").startsWith("msg_thinking_")) {
      const cancelWrap = document.createElement("div");
      cancelWrap.style.marginTop = "8px";
      const cancelBtn = document.createElement("button");
      cancelBtn.type = "button";
      cancelBtn.className = "btn-secondary";
      cancelBtn.style.padding = "4px 10px";
      cancelBtn.style.fontSize = "0.78rem";
      cancelBtn.innerHTML = `${msIconHtml("close")}<span>Cancelar</span>`;
      cancelBtn.addEventListener("click", () => {
        if (activeChatAbortController) {
          activeChatAbortController.abort("USER_CANCELLED");
        } else {
          replaceThinkingMessage(thread.id, msg.id, null);
        }
      });
      cancelWrap.appendChild(cancelBtn);
      bubble.appendChild(cancelWrap);
    }

    row.appendChild(bubble);
    messagesList.appendChild(row);
  });

  const scrollBox = document.getElementById("chat-drop-zone");
  scrollBox.scrollTop = scrollBox.scrollHeight;
}

function renderLibrary() {
  libraryList.innerHTML = "";
  if (state.threads.length === 0) {
    const empty = document.createElement("div");
    empty.className = "thread-card";
    empty.innerHTML =
      "<strong>Sin conversaciones guardadas</strong><p class='muted-text'>Empieza un chat y se guardará automáticamente.</p>";
    libraryList.appendChild(empty);
    return;
  }
  state.threads.forEach((thr) => {
    const card = document.createElement("div");
    card.className = "thread-card";
    const count = thr.messages?.length ?? thr.messageCount ?? 0;
    const cloudTag = thr.fromCloud ? " · Cloud" : nodeServerInfo.available ? " · Servidor" : "";
    card.innerHTML = `<strong>${escapeHtml(thr.title)}</strong><p class="muted-text">${count} mensajes · ${escapeHtml(
      thr.updatedAt || ""
    )}${cloudTag}</p>`;
    card.addEventListener("click", async () => {
      state.activeThreadId = thr.id;
      if (cloudUser && (!thr.messages || thr.messages.length === 0)) {
        try {
          thr.messages = await NexusCloud.loadThreadMessages(thr.id);
        } catch (err) {
          console.warn("Error loading cloud messages:", err);
        }
      }
      saveStateLocal();
      renderMessages();
      switchTab("view-chat");
    });
    libraryList.appendChild(card);
  });
}

function escapeHtml(str) {
  return String(str).replace(/[&<>"']/g, (c) =>
    ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c])
  );
}

const DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite";
const FALLBACK_GEMINI_MODELS = [
  "gemini-3.5-flash-lite",
  "gemini-3-flash",
  "gemini-3.8-flash",
  "gemini-3-flash-preview",
  "gemini-2.5-flash-lite",
  "gemini-2.5-flash",
  "gemini-2.0-flash"
];
const FALLBACK_IMAGE_MODELS = [
  "gemini-2.5-flash-image",
  "gemini-2.0-flash-exp-image-generation",
  "gemini-3.1-flash-image-preview",
  "gemini-nano-banana-2.1"
];

let cachedAvailableModels = [];
let cachedImageModels = [];
const rasterQuotaZeroKeys = new Set();

function isImageOnlyModelId(id) {
  return /nano-banana|image|imagen/i.test(id || "");
}

function extractSvgCodeBlocks(text) {
  const results = [];
  const fenced = /```svg\s*\n([\s\S]*?)```/gi;
  let match;
  while ((match = fenced.exec(text || "")) !== null) {
    if (match[1] && match[1].includes("<svg")) {
      results.push(match[1].trim());
    }
  }
  if (results.length === 0) {
    const inline = /<svg\b[^>]*>[\s\S]*?<\/svg>/gi;
    while ((match = inline.exec(text || "")) !== null) {
      results.push(match[0].trim());
    }
  }
  return results;
}

function sanitizeSvgMarkup(svgCode, { scale = 2 } = {}) {
  const trimmed = String(svgCode || "").trim();
  const svgStart = trimmed.search(/<svg[\s>]/i);
  const rawSvg = svgStart >= 0 ? trimmed.slice(svgStart) : trimmed;
  const doc = new DOMParser().parseFromString(rawSvg, "image/svg+xml");
  const svgEl = doc.querySelector("svg");
  if (!svgEl || doc.querySelector("parsererror")) return null;

  svgEl.querySelectorAll("script, foreignObject").forEach((n) => n.remove());
  svgEl.querySelectorAll("*").forEach((el) => {
    [...el.attributes].forEach((attr) => {
      const n = attr.name.toLowerCase();
      if (n.startsWith("on")) el.removeAttribute(attr.name);
      if ((n === "href" || n === "xlink:href") && /^\s*javascript:/i.test(attr.value || "")) {
        el.removeAttribute(attr.name);
      }
    });
  });

  if (!svgEl.getAttribute("xmlns")) {
    svgEl.setAttribute("xmlns", "http://www.w3.org/2000/svg");
  }

  const vb = (svgEl.getAttribute("viewBox") || "")
    .trim()
    .split(/[\s,]+/)
    .map(Number);
  const attrW = parseFloat(svgEl.getAttribute("width") || "");
  const attrH = parseFloat(svgEl.getAttribute("height") || "");

  let baseW = vb.length === 4 && vb[2] > 0 ? vb[2] : Number.isFinite(attrW) && attrW > 0 ? attrW : 800;
  let baseH = vb.length === 4 && vb[3] > 0 ? vb[3] : Number.isFinite(attrH) && attrH > 0 ? attrH : 500;

  if (vb.length !== 4 || !(vb[2] > 0 && vb[3] > 0)) {
    svgEl.setAttribute("viewBox", `0 0 ${baseW} ${baseH}`);
  }

  const safeScale = Math.max(1, Math.min(4, Number(scale) || 2));
  let width = Math.round(baseW * safeScale);
  let height = Math.round(baseH * safeScale);
  const maxDim = 4096;
  if (width > maxDim || height > maxDim) {
    const ratio = maxDim / Math.max(width, height);
    width = Math.max(1, Math.round(width * ratio));
    height = Math.max(1, Math.round(height * ratio));
  }

  svgEl.setAttribute("width", String(width));
  svgEl.setAttribute("height", String(height));

  const cleanSvg = new XMLSerializer().serializeToString(svgEl);
  return { cleanSvg, width, height };
}

function convertSvgToRaster(svgCode, { scale = 2, quality = 0.92 } = {}) {
  return new Promise((resolve) => {
    try {
      const prepared = sanitizeSvgMarkup(svgCode, { scale });
      if (!prepared) {
        resolve(null);
        return;
      }
      const { cleanSvg, width, height } = prepared;
      const svgBlob = new Blob([cleanSvg], { type: "image/svg+xml;charset=utf-8" });
      const url = URL.createObjectURL(svgBlob);
      const img = new Image();
      img.onload = () => {
        try {
          const canvas = document.createElement("canvas");
          canvas.width = width;
          canvas.height = height;
          const ctx = canvas.getContext("2d");
          ctx.clearRect(0, 0, width, height);
          ctx.drawImage(img, 0, 0, width, height);
          const pngDataUrl = canvas.toDataURL("image/png");

          ctx.globalCompositeOperation = "destination-over";
          ctx.fillStyle = "#ffffff";
          ctx.fillRect(0, 0, width, height);
          ctx.globalCompositeOperation = "source-over";
          const jpgDataUrl = canvas.toDataURL("image/jpeg", quality);

          URL.revokeObjectURL(url);
          resolve({ pngDataUrl, jpgDataUrl, width, height, cleanSvg });
        } catch (_) {
          URL.revokeObjectURL(url);
          resolve(null);
        }
      };
      img.onerror = () => {
        URL.revokeObjectURL(url);
        resolve(null);
      };
      img.src = url;
    } catch (_) {
      resolve(null);
    }
  });
}

async function convertBlobToPngAndJpg(blob) {
  return new Promise((resolve) => {
    try {
      const url = URL.createObjectURL(blob);
      const img = new Image();
      img.onload = () => {
        try {
          const width = img.naturalWidth || 1024;
          const height = img.naturalHeight || 1024;
          const canvas = document.createElement("canvas");
          canvas.width = width;
          canvas.height = height;
          const ctx = canvas.getContext("2d");
          ctx.drawImage(img, 0, 0, width, height);
          const pngDataUrl = canvas.toDataURL("image/png");
          const quality = Number(state.jpegQuality || 92) / 100;
          const jpgDataUrl = canvas.toDataURL("image/jpeg", quality);
          URL.revokeObjectURL(url);
          resolve({ pngDataUrl, jpgDataUrl, width, height });
        } catch (_) {
          URL.revokeObjectURL(url);
          resolve(null);
        }
      };
      img.onerror = () => {
        URL.revokeObjectURL(url);
        resolve(null);
      };
      img.src = url;
    } catch (_) {
      resolve(null);
    }
  });
}

function downloadDataUrlAsFormat(dataUrl, mimeType = "image/png", ext = "png", baseName = "") {
  const stamp = baseName ? baseName.replace(/\.[a-z0-9]+$/i, "") : `nexus_imagen_${Date.now()}`;
  const isTargetPng = mimeType === "image/png" && dataUrl.startsWith("data:image/png");
  const isTargetJpg = mimeType === "image/jpeg" && dataUrl.startsWith("data:image/jpeg");
  if (isTargetPng || isTargetJpg) {
    triggerDownloadDataUrl(dataUrl, `${stamp}.${ext}`);
    return;
  }
  const img = new Image();
  img.onload = () => {
    const canvas = document.createElement("canvas");
    canvas.width = img.naturalWidth || 1024;
    canvas.height = img.naturalHeight || 1024;
    const ctx = canvas.getContext("2d");
    if (mimeType === "image/jpeg") {
      ctx.fillStyle = "#ffffff";
      ctx.fillRect(0, 0, canvas.width, canvas.height);
    }
    ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
    triggerDownloadDataUrl(canvas.toDataURL(mimeType, 0.93), `${stamp}.${ext}`);
  };
  img.onerror = () => triggerDownloadDataUrl(dataUrl, `${stamp}.${ext}`);
  img.src = dataUrl;
}

async function downloadSvgAsRaster(svgCode, mimeType = "image/png", ext = "png") {
  const res = await convertSvgToRaster(svgCode, { scale: 2 });
  if (!res) {
    downloadFile(`nexus_imagen_${Date.now()}.svg`, svgCode, "image/svg+xml");
    return;
  }
  const url = mimeType === "image/jpeg" ? res.jpgDataUrl : res.pngDataUrl;
  triggerDownloadDataUrl(url, `nexus_imagen_${Date.now()}.${ext}`);
}

function formatModelDisplayName(modelId, rawDisplayName) {
  if (rawDisplayName && /^Gemini\s+/i.test(rawDisplayName)) {
    return rawDisplayName;
  }
  return modelId
    .replace(/^models\//, "")
    .split("-")
    .map((part) => (part.toLowerCase() === "lite" ? "Lite" : part.charAt(0).toUpperCase() + part.slice(1)))
    .join(" ");
}

function populateModelSelect(modelsList) {
  const select = document.getElementById("model-select");
  if (!select || !Array.isArray(modelsList) || modelsList.length === 0) return;

  const previous = state.selectedModel || select.value || DEFAULT_GEMINI_MODEL;
  select.innerHTML = "";
  modelsList.forEach((m) => {
    const opt = document.createElement("option");
    opt.value = m.id;
    opt.textContent = m.label || formatModelDisplayName(m.id);
    select.appendChild(opt);
  });

  if (modelsList.some((m) => m.id === previous)) {
    select.value = previous;
  } else {
    select.value = modelsList[0].id;
    state.selectedModel = modelsList[0].id;
    saveStateLocal();
  }
}

async function fetchWithTimeout(url, options = {}, timeoutMs = 18000, externalSignal = null) {
  const controller = new AbortController();
  let timedOut = false;
  const timer = setTimeout(() => {
    timedOut = true;
    controller.abort("TIMEOUT");
  }, timeoutMs);

  const onExternalAbort = () => controller.abort(externalSignal?.reason || "USER_CANCELLED");
  if (externalSignal) {
    if (externalSignal.aborted) {
      clearTimeout(timer);
      controller.abort(externalSignal.reason || "USER_CANCELLED");
    } else {
      externalSignal.addEventListener("abort", onExternalAbort, { once: true });
    }
  }

  try {
    return await fetch(url, { ...options, signal: controller.signal });
  } catch (err) {
    if (timedOut) {
      const timeoutErr = new Error(`Tiempo de espera agotado (${Math.round(timeoutMs / 1000)}s) al conectar con Gemini.`);
      timeoutErr.code = "TIMEOUT";
      throw timeoutErr;
    }
    if (externalSignal?.aborted) {
      const cancelErr = new Error("Solicitud cancelada.");
      cancelErr.code = "USER_CANCELLED";
      throw cancelErr;
    }
    throw err;
  } finally {
    clearTimeout(timer);
    if (externalSignal) {
      externalSignal.removeEventListener("abort", onExternalAbort);
    }
  }
}

async function fetchAvailableGeminiModels(apiKey) {
  if (!apiKey) return [];
  try {
    const base = getGeminiApiBaseUrl();
    const res = await fetchWithTimeout(
      `${base}/models?pageSize=100&key=${encodeURIComponent(apiKey)}`,
      {},
      8000
    );
    if (!res.ok) return [];
    const data = await res.json();
    const rawModels = Array.isArray(data?.models) ? data.models : [];

    const imgList = [];
    const chatList = [];

    rawModels.forEach((m) => {
      const methods = m?.supportedGenerationMethods || [];
      const id = (m?.name || "").replace(/^models\//, "");
      if (!methods.includes("generateContent") || !id.startsWith("gemini-")) return;
      if (/embedding|aqa|veo|tts|native-audio|live|robotics|computer-use|deep-research/i.test(id)) return;

      if (isImageOnlyModelId(id)) {
        imgList.push(id);
      } else {
        chatList.push({
          id,
          label: formatModelDisplayName(id, m.displayName)
        });
      }
    });

    if (imgList.length > 0) {
      cachedImageModels = imgList;
    }

    if (chatList.length > 0) {
      const preferredOrder = (id) => {
        const idx = FALLBACK_GEMINI_MODELS.indexOf(id);
        if (idx >= 0) return idx;
        if (id.startsWith("gemini-3.5")) return 10;
        if (id.startsWith("gemini-3.8")) return 11;
        if (id.startsWith("gemini-3")) return 12;
        if (id.startsWith("gemini-2.5")) return 20;
        return 30;
      };
      chatList.sort((a, b) => preferredOrder(a.id) - preferredOrder(b.id));
      cachedAvailableModels = chatList;
      populateModelSelect(chatList);
    }
    return chatList;
  } catch (_) {
    return [];
  }
}

function resolveOfficialGeminiModel(selectedId) {
  const clean = (selectedId || "").replace(/^models\//, "").trim();
  if (clean && /^gemini-[a-z0-9._-]+$/i.test(clean) && !isImageOnlyModelId(clean)) {
    return clean;
  }
  return DEFAULT_GEMINI_MODEL;
}

function extractSuggestedReplacementModel(errMsg, currentModel) {
  const matches = [...String(errMsg || "").matchAll(/models\/([a-z0-9._-]+)/gi)].map((m) => m[1]);
  return matches.find((id) => id && id !== currentModel && !isImageOnlyModelId(id)) || null;
}

function isRetryableModelError(status, errMsg) {
  const msg = String(errMsg || "").toLowerCase();
  return (
    status === 404 ||
    status === 429 ||
    status === 500 ||
    status === 503 ||
    status === 504 ||
    msg.includes("no longer available") ||
    msg.includes("not found") ||
    msg.includes("is not supported for generatecontent") ||
    msg.includes("deprecated") ||
    msg.includes("high demand") ||
    msg.includes("overloaded") ||
    msg.includes("unavailable") ||
    msg.includes("try again later") ||
    msg.includes("quota") ||
    msg.includes("limit: 0") ||
    msg.includes("resource_exhausted")
  );
}

function isImageGenerationIntent(mode, promptText, attachments) {
  if (Array.isArray(attachments) && attachments.some((a) => a.type?.startsWith("image/"))) {
    return /(genera|crea|dibuja|hazme|edita).{0,25}(imagen|foto|ilustraci[oó]n|dibujo|avatar|logo)/i.test(
      promptText || ""
    );
  }
  if (mode === "IMAGE") return true;
  return /^\s*(hazme|crea|genera|dibuja|pinta|dise[ñn]a)\s+(una?\s+)?(imagen|foto|dibujo|ilustraci[oó]n|icono|logo|p[oó]ster|wallpaper)/i.test(
    promptText || ""
  );
}

async function sendGeminiGenerateRequest({ apiKey, model, baseBody, signal }) {
  const base = getGeminiApiBaseUrl();
  const endpoint = `${base}/models/${encodeURIComponent(model)}:generateContent?key=${encodeURIComponent(apiKey)}`;

  const bodyCopy = JSON.parse(JSON.stringify(baseBody));
  try {
    let res = await fetchWithTimeout(
      endpoint,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(bodyCopy)
      },
      18000,
      signal
    );

    if (!res.ok && bodyCopy.tools) {
      delete bodyCopy.tools;
      res = await fetchWithTimeout(
        endpoint,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(bodyCopy)
        },
        18000,
        signal
      );
    }

    const data = await res.json().catch(() => ({}));
    return { ok: res.ok, status: res.status, data };
  } catch (err) {
    if (err?.code === "USER_CANCELLED") throw err;
    return {
      ok: false,
      status: 504,
      data: { error: { message: err?.message || "Tiempo de espera agotado" } }
    };
  }
}

async function tryGenerateRasterImage({ apiKeys, promptText, attachments, signal, onProgress }) {
  const imgParts = [{ text: promptText || "Crea una ilustración detallada y moderna." }];
  for (const att of attachments || []) {
    if (att.dataUrl && att.type && att.type.startsWith("image/")) {
      const base64 = att.dataUrl.split(",")[1];
      if (base64) {
        imgParts.push({ inline_data: { mime_type: att.type, data: base64 } });
      }
    }
  }

  const imageBody = {
    contents: [{ role: "user", parts: imgParts }],
    generationConfig: {
      responseModalities: ["TEXT", "IMAGE"]
    }
  };

  for (let kIdx = 0; kIdx < apiKeys.length; kIdx++) {
    const apiKey = apiKeys[kIdx];
    if (rasterQuotaZeroKeys.has(apiKey)) continue;

    if (cachedImageModels.length === 0) {
      await fetchAvailableGeminiModels(apiKey);
    }
    const imageCandidates =
      cachedImageModels.length > 0
        ? cachedImageModels
        : FALLBACK_IMAGE_MODELS.slice(0, 2);

    let keyHitZeroQuota = true;
    for (const model of imageCandidates.slice(0, 2)) {
      if (signal?.aborted) break;
      onProgress?.(
        `Generando imagen con ${model}${apiKeys.length > 1 ? ` (Key #${kIdx + 1})` : ""}...`
      );
      const attempt = await sendGeminiGenerateRequest({ apiKey, model, baseBody: imageBody, signal });
      if (attempt.ok) {
        keyHitZeroQuota = false;
        const parts = attempt.data?.candidates?.[0]?.content?.parts || [];
        const generatedImages = [];
        const textNotes = [];
        parts.forEach((p) => {
          const inline = p.inlineData || p.inline_data;
          if (inline?.data) {
            const mime = inline.mimeType || inline.mime_type || "image/png";
            generatedImages.push({
              mimeType: mime,
              dataUrl: `data:${mime};base64,${inline.data}`
            });
          } else if (p.text) {
            textNotes.push(p.text);
          }
        });
        if (generatedImages.length > 0) {
          return {
            text: textNotes.join("\n").trim() || `Imagen generada con ${model}:`,
            generatedImages,
            modelUsed: model
          };
        }
      } else {
        const msg = String(attempt.data?.error?.message || "").toLowerCase();
        if (!msg.includes("limit: 0") && !msg.includes("quota")) {
          keyHitZeroQuota = false;
        }
      }
    }
    if (keyHitZeroQuota) {
      rasterQuotaZeroKeys.add(apiKey);
    }
  }
  return null;
}

async function callOfficialGeminiRest({
  apiKeys,
  modelId,
  mode,
  promptText,
  attachments,
  history,
  signal,
  onProgress
}) {
  const wantsImage = isImageGenerationIntent(mode, promptText, attachments);

  if (wantsImage) {
    const imgKeys = getConfiguredApiKeys({ forImage: true });
    const rasterResult = await tryGenerateRasterImage({
      apiKeys: imgKeys.length ? imgKeys : apiKeys,
      promptText,
      attachments,
      signal,
      onProgress
    });
    if (rasterResult) {
      return rasterResult;
    }
  }

  const initialModel = resolveOfficialGeminiModel(modelId);

  const baseInstruction = wantsImage
    ? "Eres NE><US AI Illustrator. La API gratuita no permite modelos raster directos (cuota 0), así que crea una ilustración vectorial detallada, colorida y bien dibujada en SVG válido dentro de un bloque ```svg (con viewBox='0 0 800 500' y fondo completo). Sé breve fuera del bloque: explica en 1 frase que ya puede descargarla directamente en PNG, JPG o SVG."
    : mode === "CODE"
    ? "Eres NE><US AI Architect. Responde en español y entrega código web completo y funcional dentro de bloques ```html."
    : mode === "DATA"
    ? "Eres NE><US AI Data Analyst. Analiza datos con claridad, tablas y métricas clave en español."
    : "Eres NE><US AI, un asistente experto. Responde con claridad y rigor técnico en el idioma del usuario.";
  const customExtra = (state.customSystemPrompt || "").trim();
  const systemInstructionText = customExtra
    ? `${baseInstruction}\n\nInstrucciones personalizadas del usuario: ${customExtra}`
    : baseInstruction;

  const contents = [];
  if (Array.isArray(history) && history.length > 0) {
    history
      .filter(
        (m) =>
          m &&
          !m.needsApiKey &&
          !String(m.id || "").startsWith("msg_err_") &&
          !String(m.id || "").startsWith("msg_thinking_")
      )
      .slice(-10)
      .forEach((m) => {
        contents.push({
          role: m.role === "user" ? "user" : "model",
          parts: [{ text: String(m.content || "") }]
        });
      });
  }

  const currentParts = [];
  const prefix = state.deepResearch
    ? `[Modo ${mode} · Deep Research] `
    : `[Modo ${mode}] `;
  currentParts.push({ text: `${prefix}${promptText || "Analiza los archivos adjuntos."}` });

  for (const att of attachments || []) {
    if (att.dataUrl && att.type && att.type.startsWith("image/")) {
      const base64 = att.dataUrl.split(",")[1];
      if (base64) {
        currentParts.push({
          inline_data: {
            mime_type: att.type,
            data: base64
          }
        });
      }
    } else if (att.textContent) {
      currentParts.push({
        text: `\n[Archivo adjunto: ${att.name}]\n${att.textContent.slice(0, 200000)}`
      });
    }
  }

  contents.push({ role: "user", parts: currentParts });

  const baseBody = {
    system_instruction: {
      parts: [{ text: systemInstructionText }]
    },
    contents,
    generationConfig: {
      temperature: Number(state.temperature ?? 0.7)
    }
  };

  if (!wantsImage && (state.webSearch || state.deepResearch)) {
    baseBody.tools = [{ google_search: {} }];
  }

  let usedModel = initialModel;
  let lastAttempt = null;

  for (let kIdx = 0; kIdx < apiKeys.length; kIdx++) {
    const activeKey = apiKeys[kIdx];
    const keyTag = apiKeys.length > 1 ? ` · Key #${kIdx + 1}` : "";
    onProgress?.(
      wantsImage
        ? `Creando ilustración (PNG/JPG/SVG) con ${usedModel}${keyTag}...`
        : `Consultando a ${usedModel}${keyTag}...`
    );

    let attempt = await sendGeminiGenerateRequest({ apiKey: activeKey, model: usedModel, baseBody, signal });

    if (!attempt.ok) {
      const firstErrMsg = attempt.data?.error?.message || `HTTP ${attempt.status}`;
      if (isRetryableModelError(attempt.status, firstErrMsg)) {
        const suggested = extractSuggestedReplacementModel(firstErrMsg, usedModel);
        const discovered =
          cachedAvailableModels.length > 0
            ? cachedAvailableModels.map((m) => m.id)
            : (await fetchAvailableGeminiModels(activeKey)).map((m) => m.id);

        const candidates = [
          suggested,
          ...discovered,
          ...FALLBACK_GEMINI_MODELS
        ].filter(
          (id, idx, arr) => id && id !== usedModel && !isImageOnlyModelId(id) && arr.indexOf(id) === idx
        );

        for (const candidate of candidates.slice(0, 3)) {
          if (signal?.aborted) break;
          onProgress?.(`${usedModel} ocupado, cambiando a ${candidate}${keyTag}...`);
          const retry = await sendGeminiGenerateRequest({ apiKey: activeKey, model: candidate, baseBody, signal });
          if (retry.ok) {
            attempt = retry;
            usedModel = candidate;
            const select = document.getElementById("model-select");
            if (select) {
              if (![...select.options].some((o) => o.value === candidate)) {
                const opt = document.createElement("option");
                opt.value = candidate;
                opt.textContent = formatModelDisplayName(candidate);
                select.prepend(opt);
              }
              select.value = candidate;
            }
            state.selectedModel = candidate;
            saveStateLocal();
            break;
          }
          attempt = retry;
        }
      }
    }

    lastAttempt = attempt;
    if (attempt.ok) break;
  }

  if (!lastAttempt || !lastAttempt.ok) {
    const errMsg = lastAttempt?.data?.error?.message || `HTTP ${lastAttempt?.status || 500}`;
    throw new Error(errMsg);
  }

  const candidate0 = lastAttempt.data?.candidates?.[0];
  const parts = candidate0?.content?.parts || [];
  let text = parts.map((p) => p.text || "").join("").trim();
  const groundingChunks = candidate0?.groundingMetadata?.groundingChunks || [];
  if (groundingChunks.length > 0) {
    const links = groundingChunks
      .map((c) => c?.web)
      .filter((w) => w && w.uri)
      .slice(0, 5)
      .map((w, i) => `[${i + 1}] ${w.title || w.uri} (${w.uri})`);
    if (links.length > 0) {
      text += `\n\nFuentes:\n${links.join("\n")}`;
    }
  }

  if (!text) {
    const finishReason = candidate0?.finishReason || lastAttempt.data?.promptFeedback?.blockReason;
    throw new Error(
      finishReason
        ? `Gemini no devolvió texto (motivo: ${finishReason}).`
        : "El modelo no devolvió texto."
    );
  }

  const svgBlocks = state.autoConvertSvg === false ? [] : extractSvgCodeBlocks(text);
  const autoConvertedImages = [];
  if (svgBlocks.length > 0) {
    onProgress?.("Convirtiendo SVG a PNG y JPEG...");
    const scale = Number(state.svgDefaultScale || 2);
    const quality = Number(state.jpegQuality || 92) / 100;
    for (const rawSvg of svgBlocks.slice(0, 3)) {
      const converted = await convertSvgToRaster(rawSvg, { scale, quality });
      if (converted) {
        autoConvertedImages.push({
          mimeType: "image/png",
          dataUrl: converted.pngDataUrl,
          jpgDataUrl: converted.jpgDataUrl,
          svgCode: converted.cleanSvg,
          autoConvertedFromSvg: true
        });
      }
    }
  }

  return {
    text,
    generatedImages: autoConvertedImages.length > 0 ? autoConvertedImages : undefined,
    modelUsed: usedModel
  };
}

function buildSharedSystemInstruction(mode, wantsImage = false, webContext = null) {
  const modeHint =
    mode === "CODE"
      ? "Eres NE><US AI Architect. Responde en español y entrega código web completo y funcional dentro de bloques ```html."
      : mode === "DATA"
      ? "Eres NE><US AI Data Analyst. Analiza datos con claridad, tablas y métricas clave en español."
      : wantsImage
      ? "Eres NE><US AI Illustrator. Crea una ilustración vectorial detallada, colorida y bien dibujada en SVG válido dentro de un bloque ```svg (con viewBox='0 0 800 500' y fondo completo). Sé breve fuera del bloque: explica en 1 frase que ya puede descargarla directamente en PNG, JPG o SVG."
      : "Eres NE><US AI, un asistente experto. Responde con claridad y rigor técnico en el idioma del usuario. Nunca antepongas etiquetas como '[Modo RESEARCH]' en tus respuestas.";

  const parts = [modeHint];
  const todayStr = new Date().toLocaleDateString("es-ES", {
    year: "numeric",
    month: "long",
    day: "numeric"
  });
  parts.push(`Fecha actual: ${todayStr}.`);

  if (webContext && webContext.summaryText) {
    parts.push(
      `Usa esta información web en tiempo real consultada hoy (${todayStr}) para responder con precisión y cita las fuentes relevantes. NO digas que no tienes acceso a búsqueda web:\n${webContext.summaryText}`
    );
  }
  const customExtra = (state.customSystemPrompt || "").trim();
  if (customExtra) {
    parts.push(`Instrucciones personalizadas del usuario: ${customExtra}`);
  }
  return parts.join("\n\n");
}

function isWebSearchIntent(promptText, mode) {
  if (mode === "IMAGE") return false;
  const txt = String(promptText || "").trim();
  if (!txt) return false;
  return /(\bbusca(r|me)?\b|\bsearch\b|\binvestiga\b|\búltim[oa]s?\b|\bultim[oa]s?\b|\bactualidad\b|\bnoticias\b|\bprecio\b|\blanzamiento\b|\bmodelo actual\b|\ba día de hoy\b|\bhoy\b|\b2025\b|\b2026\b|\bquién (es|ganó)\b|\bquien (es|gano)\b|\bcuál es el\b|\bcual es el\b)/i.test(
    txt
  );
}

function cleanWebSearchQuery(promptText) {
  return String(promptText || "")
    .replace(/[¿?¡!"]/g, " ")
    .replace(
      /\b(por favor|me puedes|puedes|podrías|podrias|buscar|busca|dime|dame|cuéntame|cuentame|cual es el|cuál es el|cual es la|cuál es la|que es|qué es|cuales son|cuáles son|sobre|acerca de|en internet|en la web)\b/gi,
      " "
    )
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 100);
}

async function fetchWikipediaLiveSnippets(lang, searchQuery, signal) {
  if (!searchQuery) return [];
  const url = `https://${lang}.wikipedia.org/w/api.php?action=query&generator=search&gsrsearch=${encodeURIComponent(
    searchQuery
  )}&gsrlimit=3&prop=extracts|info&exintro=1&explaintext=1&exchars=750&inprop=url&format=json&origin=*`;
  const res = await fetchWithTimeout(url, { method: "GET" }, 4500, signal);
  if (!res.ok) return [];
  const data = await res.json().catch(() => null);
  const pages = data?.query?.pages ? Object.values(data.query.pages) : [];
  return pages
    .sort((a, b) => (a.index || 99) - (b.index || 99))
    .filter((p) => p && p.extract && p.fullurl)
    .map((p) => ({
      title: p.title,
      url: p.fullurl,
      extract: String(p.extract).replace(/\s+/g, " ").trim().slice(0, 650)
    }));
}

async function fetchLiveWebContext(promptText, signal, onProgress) {
  const cleaned = cleanWebSearchQuery(promptText) || String(promptText || "").trim().slice(0, 80);
  if (!cleaned) return null;
  onProgress?.(`Buscando en la web "${cleaned}"...`);

  const englishAlt = cleaned
    .replace(/\b(ultimo|último|ultima|última|nuevo|nueva|actual)\b/gi, "")
    .replace(/\s+/g, " ")
    .trim();

  const tasks = [
    fetchWikipediaLiveSnippets("es", cleaned, signal).catch(() => []),
    fetchWikipediaLiveSnippets("en", englishAlt || cleaned, signal).catch(() => []),
    fetchWithTimeout(
      `https://api.duckduckgo.com/?q=${encodeURIComponent(englishAlt || cleaned)}&format=json&no_html=1&skip_disambig=1`,
      { method: "GET" },
      3500,
      signal
    )
      .then((r) => (r.ok ? r.json() : null))
      .catch(() => null)
  ];

  const [esWiki, enWiki, ddg] = await Promise.all(tasks);
  const sources = [];
  const seenUrls = new Set();

  const pushSource = (title, url, extract) => {
    if (!url || !extract || seenUrls.has(url)) return;
    seenUrls.add(url);
    sources.push({ title: title || url, url, extract });
  };

  (enWiki || []).forEach((s) => pushSource(s.title, s.url, s.extract));
  (esWiki || []).forEach((s) => pushSource(s.title, s.url, s.extract));
  if (ddg?.AbstractText && ddg?.AbstractURL) {
    pushSource(ddg.Heading || cleaned, ddg.AbstractURL, ddg.AbstractText);
  }

  if (sources.length === 0) return null;
  const top = sources.slice(0, 4);
  const summaryText = top
    .map((s, idx) => `[${idx + 1}] ${s.title} (${s.url}):\n${s.extract}`)
    .join("\n\n");
  return { sources: top, summaryText };
}

async function resizeImageDataUrl(dataUrl, maxDim = 420, quality = 0.55) {
  return new Promise((resolve) => {
    try {
      const img = new Image();
      img.onload = () => {
        try {
          const w = img.naturalWidth || 420;
          const h = img.naturalHeight || 420;
          const scale = Math.min(1, maxDim / Math.max(w, h));
          const tw = Math.max(1, Math.round(w * scale));
          const th = Math.max(1, Math.round(h * scale));
          const canvas = document.createElement("canvas");
          canvas.width = tw;
          canvas.height = th;
          const ctx = canvas.getContext("2d");
          ctx.fillStyle = "#ffffff";
          ctx.fillRect(0, 0, tw, th);
          ctx.drawImage(img, 0, 0, tw, th);
          resolve({
            dataUrl: canvas.toDataURL("image/jpeg", quality),
            width: w,
            height: h
          });
        } catch (_) {
          resolve(null);
        }
      };
      img.onerror = () => resolve(null);
      img.src = dataUrl;
    } catch (_) {
      resolve(null);
    }
  });
}

async function autoConvertSvgsInText(text, onProgress) {
  const svgBlocks = state.autoConvertSvg === false ? [] : extractSvgCodeBlocks(text);
  const autoConvertedImages = [];
  if (svgBlocks.length > 0) {
    onProgress?.("Convirtiendo SVG a PNG y JPEG...");
    const scale = Number(state.svgDefaultScale || 2);
    const quality = Number(state.jpegQuality || 92) / 100;
    for (const rawSvg of svgBlocks.slice(0, 3)) {
      const converted = await convertSvgToRaster(rawSvg, { scale, quality });
      if (converted) {
        autoConvertedImages.push({
          mimeType: "image/png",
          dataUrl: converted.pngDataUrl,
          jpgDataUrl: converted.jpgDataUrl,
          svgCode: converted.cleanSvg,
          autoConvertedFromSvg: true
        });
      }
    }
  }
  return autoConvertedImages;
}

function buildOpenAiMessages({
  mode,
  promptText,
  attachments,
  history,
  wantsImage = false,
  includeVision = true,
  webContext = null,
  maxTotalChars = 11500,
  resizedImagesMap = null
}) {
  const systemText = buildSharedSystemInstruction(mode, wantsImage, webContext);
  const messages = [{ role: "system", content: systemText }];

  let userText = promptText || "Analiza los archivos adjuntos.";
  const imageParts = [];

  for (const att of attachments || []) {
    if (att.dataUrl && att.type && att.type.startsWith("image/")) {
      const compactUrl = resizedImagesMap?.get(att) || att.dataUrl;
      if (includeVision && compactUrl) {
        imageParts.push({ type: "image_url", image_url: { url: compactUrl } });
      } else {
        const dims = att.width && att.height ? ` (${att.width}x${att.height}px)` : "";
        userText += `\n[Imagen adjunta por el usuario: ${att.name || "imagen"}${dims}]`;
      }
    } else if (att.textContent) {
      const maxAttChars = maxTotalChars > 16000 ? 32000 : 7500;
      userText += `\n\n[Archivo adjunto: ${att.name}]\n${att.textContent.slice(0, maxAttChars)}`;
    }
  }

  let budget = Math.max(1500, maxTotalChars - systemText.length - userText.length);
  const trimmedHistory = [];
  if (Array.isArray(history) && history.length > 0 && budget > 300) {
    const cleanHist = history
      .filter(
        (m) =>
          m &&
          !m.needsApiKey &&
          !String(m.id || "").startsWith("msg_err_") &&
          !String(m.id || "").startsWith("msg_thinking_")
      )
      .slice(-6);
    for (let i = cleanHist.length - 1; i >= 0; i--) {
      const m = cleanHist[i];
      const content = String(m.content || "").slice(0, 1200);
      if (content.length + 32 > budget) break;
      budget -= content.length + 32;
      trimmedHistory.unshift({
        role: m.role === "user" ? "user" : "assistant",
        content
      });
    }
  }

  messages.push(...trimmedHistory);

  if (imageParts.length > 0) {
    messages.push({
      role: "user",
      content: [{ type: "text", text: userText }, ...imageParts]
    });
  } else {
    messages.push({ role: "user", content: userText });
  }
  return messages;
}

async function sleepWithAbort(ms, signal) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      const cancelErr = new Error("Solicitud cancelada.");
      cancelErr.code = "USER_CANCELLED";
      reject(cancelErr);
      return;
    }
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", onAbort);
      resolve();
    }, ms);
    const onAbort = () => {
      clearTimeout(timer);
      const cancelErr = new Error("Solicitud cancelada.");
      cancelErr.code = "USER_CANCELLED";
      reject(cancelErr);
    };
    signal?.addEventListener("abort", onAbort, { once: true });
  });
}

async function getBrowserLocalAiStatus() {
  const lm = globalThis.LanguageModel || globalThis.ai?.languageModel;
  if (!lm) return "unavailable";
  try {
    if (typeof lm.availability === "function") {
      return await lm.availability();
    }
    if (typeof lm.capabilities === "function") {
      const cap = await lm.capabilities();
      return cap?.available || "unavailable";
    }
  } catch (_) {}
  return "unavailable";
}

async function tryBrowserBuiltInAi({ promptText, mode, attachments, history, signal, onProgress }) {
  const lm = globalThis.LanguageModel || globalThis.ai?.languageModel;
  if (!lm) {
    throw new Error("Tu navegador actual no tiene habilitada la IA local integrada (Chrome LanguageModel).");
  }
  const avail = await getBrowserLocalAiStatus();
  if (avail === "unavailable") {
    throw new Error("La IA local del navegador no está disponible en este dispositivo.");
  }

  onProgress?.("Procesando con IA Local del navegador (sin API Key)...");
  const wantsImage = isImageGenerationIntent(mode, promptText, attachments);
  const sysText = buildSharedSystemInstruction(mode, wantsImage);
  const recentHistory = (history || [])
    .filter((m) => m && !m.needsApiKey && !String(m.id || "").startsWith("msg_err_") && !String(m.id || "").startsWith("msg_thinking_"))
    .slice(-6)
    .map((m) => `${m.role === "user" ? "Usuario" : "Asistente"}: ${String(m.content || "")}`)
    .join("\n");

  const attText = (attachments || [])
    .filter((a) => a.textContent)
    .map((a) => `[Archivo ${a.name}]\n${a.textContent.slice(0, 8000)}`)
    .join("\n\n");

  const fullPrompt = [recentHistory, attText, `Usuario: ${promptText || "Hola"}`].filter(Boolean).join("\n\n");
  const session = await lm.create({
    initialPrompts: [{ role: "system", content: sysText }],
    systemPrompt: sysText,
    temperature: Math.min(1, Math.max(0, Number(state.temperature ?? 0.7))),
    signal
  });
  try {
    const text = (await session.prompt(fullPrompt, { signal })) || "";
    const generatedImages = await autoConvertSvgsInText(text, onProgress);
    return {
      text: text.trim() || "Sin respuesta del modelo local.",
      generatedImages: generatedImages.length > 0 ? generatedImages : undefined,
      modelUsed: "IA Local del Navegador (Offline)"
    };
  } finally {
    session.destroy?.();
  }
}

async function tryLlm7KeylessFallback({
  mode,
  promptText,
  attachments,
  history,
  wantsImage,
  webContext,
  resizedImagesMap,
  hasImageAttachment,
  signal,
  onProgress
}) {
  const modelsToTry = hasImageAttachment
    ? ["minimax-m3", "mistral-Nemo-Instruct-2407"]
    : mode === "CODE"
    ? ["codestral-latest", "gpt-oss:20b", "mistral-Nemo-Instruct-2407"]
    : ["mistral-Nemo-Instruct-2407", "gpt-oss:20b", "codestral-latest"];

  for (const model of modelsToTry) {
    if (signal?.aborted) break;
    const useVision = hasImageAttachment && model === "minimax-m3";
    const messages = buildOpenAiMessages({
      mode,
      promptText,
      attachments,
      history,
      wantsImage,
      includeVision: useVision,
      webContext,
      maxTotalChars: 32000,
      resizedImagesMap
    });
    try {
      onProgress?.(`Conectando con motor alternativo (${model})...`);
      const res = await fetchWithTimeout(
        "https://api.llm7.io/v1/chat/completions",
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            model,
            messages,
            temperature: Number(state.temperature ?? 0.7)
          })
        },
        22000,
        signal
      );
      if (res.ok) {
        const data = await res.json().catch(() => null);
        const text = (data?.choices?.[0]?.message?.content || "").trim();
        if (text) {
          const generatedImages = await autoConvertSvgsInText(text, onProgress);
          const withSources = appendWebSourcesIfMissing(text, webContext);
          return {
            text: withSources,
            generatedImages: generatedImages.length > 0 ? generatedImages : undefined,
            modelUsed: `${model} (Sin Key)`
          };
        }
      }
    } catch (err) {
      if (err?.code === "USER_CANCELLED") throw err;
    }
  }
  return null;
}

function appendWebSourcesIfMissing(text, webContext) {
  if (!webContext?.sources?.length) return text;
  if (/https?:\/\/\S+/i.test(text) && /fuentes/i.test(text)) return text;
  const links = webContext.sources
    .slice(0, 4)
    .map((s, i) => `[${i + 1}] ${s.title} (${s.url})`)
    .join("\n");
  return `${text}\n\nFuentes web consultadas:\n${links}`;
}

async function waitWithLiveCountdown(totalSeconds, signal, onProgress) {
  let remaining = Math.max(1, Math.min(48, Math.ceil(totalSeconds)));
  while (remaining > 0) {
    onProgress?.(`Turno público gratuito disponible en ${remaining}s...`);
    const step = Math.min(2, remaining);
    await sleepWithAbort(step * 1000, signal);
    remaining -= step;
  }
}

async function callKeylessPublicAi({ promptText, mode, attachments, history, signal, onProgress }) {
  const wantsImage = isImageGenerationIntent(mode, promptText, attachments);
  const imageAtts = Array.isArray(attachments)
    ? attachments.filter((a) => a.type?.startsWith("image/") && a.dataUrl)
    : [];
  const hasImageAttachment = imageAtts.length > 0;

  // Prepare compact thumbnails for vision-capable keyless fallback (never raw 100KB base64!)
  const resizedImagesMap = new Map();
  if (hasImageAttachment) {
    for (const att of imageAtts.slice(0, 2)) {
      const resized = await resizeImageDataUrl(att.dataUrl, 384, 0.55);
      if (resized?.dataUrl) {
        resizedImagesMap.set(att, resized.dataUrl);
        att.width = resized.width;
        att.height = resized.height;
      }
    }
  }

  // 1. Direct real image generation without API key
  if (wantsImage && !hasImageAttachment) {
    onProgress?.("Generando imagen sin API Key...");
    const cleanPrompt = (promptText || "modern liquid glass artwork").trim();
    const seed = Math.floor(Math.random() * 1000000);
    const imgCandidates = [
      `https://image.pollinations.ai/prompt/${encodeURIComponent(cleanPrompt)}?width=1024&height=1024&nologo=true&seed=${seed}`,
      `https://image.pollinations.ai/prompt/${encodeURIComponent(cleanPrompt)}?model=turbo&width=768&height=768&nologo=true&seed=${seed + 1}`
    ];
    for (const imgUrl of imgCandidates) {
      try {
        const imgRes = await fetchWithTimeout(imgUrl, { method: "GET" }, 35000, signal);
        if (imgRes.ok) {
          const ct = (imgRes.headers.get("content-type") || "").toLowerCase();
          if (ct.startsWith("image/")) {
            const blob = await imgRes.blob();
            const raster = await convertBlobToPngAndJpg(blob);
            if (raster) {
              return {
                text: `Imagen generada sin API Key para: "${cleanPrompt}"`,
                generatedImages: [
                  {
                    mimeType: "image/png",
                    dataUrl: raster.pngDataUrl,
                    jpgDataUrl: raster.jpgDataUrl
                  }
                ],
                modelUsed: "NE><US Image (Sin Key)"
              };
            }
          }
        }
      } catch (err) {
        if (err?.code === "USER_CANCELLED") throw err;
      }
    }
  }

  // 2. Live Web Search Context when requested or implied ("buscar", "último", etc.)
  let webContext = null;
  if (!wantsImage && (state.webSearch || state.deepResearch || isWebSearchIntent(promptText, mode))) {
    webContext = await fetchLiveWebContext(promptText, signal, onProgress).catch(() => null);
  }

  // 3. Try vision-capable keyless model first when user attached a photo
  if (hasImageAttachment) {
    const visionRes = await tryLlm7KeylessFallback({
      mode,
      promptText,
      attachments,
      history,
      wantsImage,
      webContext,
      resizedImagesMap,
      hasImageAttachment: true,
      signal,
      onProgress
    });
    if (visionRes) return visionRes;
  }

  // 3b. Long text & document handling: bypass Pollinations' 16,000 char hard limit
  const totalUserChars =
    (promptText || "").length +
    (attachments || []).reduce((acc, a) => acc + (a.textContent?.length || 0), 0);

  if (totalUserChars > 7000 && !hasImageAttachment && !wantsImage) {
    onProgress?.("Procesando texto de gran capacidad (motor extendido)...");
    const highCapRes = await tryLlm7KeylessFallback({
      mode,
      promptText,
      attachments,
      history,
      wantsImage: false,
      webContext,
      resizedImagesMap,
      hasImageAttachment: false,
      signal,
      onProgress
    });
    if (highCapRes) return highCapRes;
  }

  // 4. Keyless chat/code/data/SVG via Pollinations (strictly <= 9,500 chars & text-safe, no huge base64!)
  const callPollinationsText = async (forceSvg = false) => {
    const effectivePrompt =
      hasImageAttachment
        ? `${promptText || "Hola"}\n(Nota al asistente: el usuario adjuntó una foto, pero el motor gratuito sin API Key solo recibe texto. Indícale brevemente en 1 frase que para analizar píxeles de fotos puede añadir una API Key opcional en Ajustes, y responde igualmente a su mensaje con amabilidad.)`
        : promptText;

    let maxChars = 9500;
    for (let attemptIdx = 0; attemptIdx < 2; attemptIdx++) {
      const messages = buildOpenAiMessages({
        mode,
        promptText: effectivePrompt,
        attachments,
        history: attemptIdx > 0 ? [] : history,
        wantsImage: forceSvg,
        includeVision: false,
        webContext,
        maxTotalChars: maxChars,
        resizedImagesMap
      });

      const payload = {
        model: "openai-fast",
        messages,
        temperature: Number(state.temperature ?? 0.7)
      };

      onProgress?.(
        forceSvg
          ? "Creando ilustración SVG → PNG/JPG (sin API Key)..."
          : webContext
          ? "Sintetizando resultados web en tiempo real..."
          : "Consultando a NE><US IA (sin API Key)..."
      );

      let res = null;
      try {
        res = await fetchWithTimeout(
          "https://text.pollinations.ai/openai",
          {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(payload)
          },
          30000,
          signal
        );
      } catch (err) {
        if (err?.code === "USER_CANCELLED") throw err;
        const backup = await tryLlm7KeylessFallback({
          mode,
          promptText: effectivePrompt,
          attachments,
          history,
          wantsImage: forceSvg,
          webContext,
          resizedImagesMap,
          hasImageAttachment: false,
          signal,
          onProgress
        });
        if (backup) return backup;
        throw err;
      }

      if (res.ok) {
        const data = await res.json().catch(() => null);
        const text = (
          data?.choices?.[0]?.message?.content ||
          data?.content ||
          ""
        ).trim();
        if (!text) {
          throw new Error("El motor gratuito sin API Key devolvió una respuesta vacía.");
        }
        const generatedImages = await autoConvertSvgsInText(text, onProgress);
        return {
          text: appendWebSourcesIfMissing(text, webContext),
          generatedImages: generatedImages.length > 0 ? generatedImages : undefined,
          modelUsed: webContext ? "NE><US IA + Web en Vivo (Sin Key)" : "NE><US IA Pública (Sin Key)"
        };
      }

      const errData = await res.json().catch(() => ({}));
      const errMsg = errData?.error?.message || `HTTP ${res.status}`;
      const waitMatch = String(errMsg).match(/retry after\s+(\d+)\s*s/i);
      const waitSec = waitMatch ? Number(waitMatch[1]) : 0;

      // On length/token limits, immediately try extended context keyless fallback
      if (/too long|16,?000|token|length/i.test(errMsg)) {
        onProgress?.("Texto extenso detectado: procesando con motor de contexto ampliado...");
        const backup = await tryLlm7KeylessFallback({
          mode,
          promptText: effectivePrompt,
          attachments,
          history,
          wantsImage: forceSvg,
          webContext,
          resizedImagesMap,
          hasImageAttachment: false,
          signal,
          onProgress
        });
        if (backup) return backup;
        if (attemptIdx === 0) {
          maxChars = 4500;
          continue;
        }
      }

      // Try alternative keyless provider immediately before waiting
      const backup = await tryLlm7KeylessFallback({
        mode,
        promptText: effectivePrompt,
        attachments,
        history,
        wantsImage: forceSvg,
        webContext,
        resizedImagesMap,
        hasImageAttachment: false,
        signal,
        onProgress
      });
      if (backup) return backup;

      if ((res.status === 402 || res.status === 429) && attemptIdx === 0 && waitSec > 0 && waitSec <= 46) {
        await waitWithLiveCountdown(waitSec + 1, signal, onProgress);
        continue;
      }

      throw new Error(
        res.status === 402 || res.status === 429
          ? `Los servidores públicos gratuitos están saturados temporalmente. Reintenta en ${waitSec || 30}s o activa Ollama / IA Local en Ajustes.`
          : errMsg
      );
    }
    throw new Error("No se pudo completar la petición sin clave.");
  };

  return await callPollinationsText(wantsImage);
}

async function callOpenAiCompatibleApi({ promptText, mode, attachments, history, signal, onProgress }) {
  const baseUrl = (state.compatBaseUrl || "http://localhost:11434/v1").trim().replace(/\/+$/, "");
  const model = (state.compatModel || "llama3.2").trim() || "llama3.2";
  const apiKey = getStoredCompatApiKey();
  if (!baseUrl || !/^https?:\/\//i.test(baseUrl)) {
    throw new Error("Configura una URL válida para Ollama / OpenAI / Groq en Ajustes.");
  }

  onProgress?.(`Consultando a ${model} (${new URL(baseUrl).host})...`);
  const headers = { "Content-Type": "application/json" };
  if (apiKey) headers["Authorization"] = `Bearer ${apiKey}`;

  const wantsImage = isImageGenerationIntent(mode, promptText, attachments);
  const messages = buildOpenAiMessages({
    mode,
    promptText,
    attachments,
    history,
    wantsImage,
    includeVision: true,
    maxTotalChars: 64000
  });

  const res = await fetchWithTimeout(
    `${baseUrl}/chat/completions`,
    {
      method: "POST",
      headers,
      body: JSON.stringify({
        model,
        messages,
        temperature: Number(state.temperature ?? 0.7)
      })
    },
    35000,
    signal
  );

  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(data?.error?.message || `HTTP ${res.status}`);
  }
  const text = (data?.choices?.[0]?.message?.content || "").trim();
  if (!text) {
    throw new Error("El proveedor compatible no devolvió texto.");
  }
  const generatedImages = await autoConvertSvgsInText(text, onProgress);
  return {
    text,
    generatedImages: generatedImages.length > 0 ? generatedImages : undefined,
    modelUsed: model
  };
}

async function queryGeminiDirectOrNode(promptText, attachments, history, options = {}) {
  const modelId = document.getElementById("model-select")?.value || state.selectedModel || DEFAULT_GEMINI_MODEL;
  const apiKeys = getConfiguredApiKeys({ forImage: false });
  const provider = state.aiProvider || "auto_keyless";

  if (provider === "openai_compat") {
    return await callOpenAiCompatibleApi({
      promptText,
      mode: state.mode,
      attachments,
      history,
      signal: options.signal,
      onProgress: options.onProgress
    });
  }

  if (provider === "browser_local") {
    return await tryBrowserBuiltInAi({
      promptText,
      mode: state.mode,
      attachments,
      history,
      signal: options.signal,
      onProgress: options.onProgress
    });
  }

  if (provider === "keyless_free") {
    return await callKeylessPublicAi({
      promptText,
      mode: state.mode,
      attachments,
      history,
      signal: options.signal,
      onProgress: options.onProgress
    });
  }

  // 1. Direct official Gemini API call if user configured optional API keys
  if (apiKeys.length > 0) {
    return await callOfficialGeminiRest({
      apiKeys,
      modelId,
      mode: state.mode,
      promptText,
      attachments,
      history,
      signal: options.signal,
      onProgress: options.onProgress
    });
  }

  // 2. Optional Node backend proxy if explicitly running & configured
  if (nodeServerInfo.available && nodeServerInfo.serverAiReady) {
    const res = await fetchWithTimeout(
      `${nodeServerInfo.baseUrl}/api/ai/chat`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          promptText,
          mode: state.mode,
          model: modelId,
          attachments,
          history
        })
      },
      20000,
      options.signal
    );
    if (res.ok) {
      return await res.json();
    }
  }

  if (provider === "gemini") {
    const err = new Error("MISSING_GEMINI_API_KEY");
    err.code = "MISSING_GEMINI_API_KEY";
    throw err;
  }

  // 3. Keyless Automatic Mode (no Gemini or Google AI Studio key needed!)
  const hasImageAtt = Array.isArray(attachments) && attachments.some((a) => a.type?.startsWith("image/"));
  const wantsImg = isImageGenerationIntent(state.mode, promptText, attachments);
  if (!wantsImg && !hasImageAtt) {
    const localAvail = await getBrowserLocalAiStatus();
    if (localAvail === "available") {
      try {
        return await tryBrowserBuiltInAi({
          promptText,
          mode: state.mode,
          attachments,
          history,
          signal: options.signal,
          onProgress: options.onProgress
        });
      } catch (err) {
        if (err?.code === "USER_CANCELLED") throw err;
      }
    }
  }

  return await callKeylessPublicAi({
    promptText,
    mode: state.mode,
    attachments,
    history,
    signal: options.signal,
    onProgress: options.onProgress
  });
}

function openSettingsForApiKey() {
  switchTab("view-settings");
  setTimeout(() => {
    geminiApiKeyInput?.focus();
    geminiApiKeyInput?.scrollIntoView({ behavior: "smooth", block: "center" });
  }, 80);
}

function resolveThreadById(threadId) {
  return state.threads.find((t) => t.id === threadId) || null;
}

function replaceThinkingMessage(threadId, thinkingId, replacementMsg) {
  const targets = state.threads.filter((t) => t.id === threadId);
  targets.forEach((t) => {
    if (!Array.isArray(t.messages)) t.messages = [];
    t.messages = t.messages.filter((m) => m && m.id !== thinkingId);
    if (replacementMsg) {
      t.messages.push(replacementMsg);
      t.updatedAt = new Date().toLocaleString();
    }
  });
  saveStateLocal();
  renderMessages();
  renderLibrary();
}

function updateThinkingProgress(threadId, thinkingId, statusText) {
  const t = resolveThreadById(threadId);
  if (!t || !Array.isArray(t.messages)) return;
  const m = t.messages.find((msg) => msg && msg.id === thinkingId);
  if (m) {
    m.content = statusText;
    renderMessages();
  }
}

async function sendCurrentPrompt() {
  const text = promptInput.value.trim();
  if (!text && pendingAttachments.length === 0) return;

  if (activeChatAbortController) {
    activeChatAbortController.abort("SUPERSEDED");
    activeChatAbortController = null;
  }

  const attachmentsCopy = [...pendingAttachments];
  pendingAttachments = [];
  renderAttachments();
  promptInput.value = "";

  const thread = ensureThread(text || attachmentsCopy[0]?.name);
  const targetThreadId = thread.id;
  if (!Array.isArray(thread.messages)) thread.messages = [];

  // Clean out any leftover stale thinking messages before adding the new message
  thread.messages = thread.messages.filter((m) => m && !String(m.id || "").startsWith("msg_thinking_"));

  const userMsg = {
    id: `msg_u_${Date.now()}`,
    role: "user",
    content: text || "[Archivo adjunto]",
    attachments: attachmentsCopy
  };
  const historyBefore = [...thread.messages];
  thread.messages.push(userMsg);
  thread.updatedAt = new Date().toLocaleString();
  saveStateLocal();
  renderMessages();

  if (state.forcedOffline) {
    thread.messages.push({
      id: `msg_err_${Date.now()}`,
      role: "assistant",
      content: "El Modo Sin Conexión está activado en Ajustes. Desactívalo para consultar a Gemini o sincronizar en la nube."
    });
    saveStateLocal();
    renderMessages();
    return;
  }

  const provider = state.aiProvider || "auto_keyless";
  // Only block if the user explicitly picked "Solo Gemini Directo" without providing any Gemini key
  if (provider === "gemini" && !hasAnyGeminiApiKey() && !(nodeServerInfo.available && nodeServerInfo.serverAiReady)) {
    thread.messages.push({
      id: `msg_key_notice_${Date.now()}`,
      role: "assistant",
      needsApiKey: true,
      content:
        "Seleccionaste el modo 'Solo Gemini Directo' y aún no hay API Key.\n\n" +
        "Cambia a 'Automático (Sin clave)' en Ajustes para usarlo gratis sin Key, o pega tu clave de Gemini."
    });
    saveStateLocal();
    renderMessages();
    return;
  }

  // Persist user message if Cloud Firestore or Node server is connected
  if (cloudUser) {
    NexusCloud.saveThreadAndMessage({
      thread,
      message: userMsg,
      totalMessages: thread.messages.length
    }).catch((err) => console.warn("Cloud save user msg error:", err));
  }
  pushThreadToNodeServer(thread);

  const thinkingId = `msg_thinking_${Date.now()}`;
  const thinkingMsg = {
    id: thinkingId,
    role: "assistant",
    content: hasAnyGeminiApiKey() ? "Consultando a Gemini..." : "Consultando a NE><US IA (sin API Key)..."
  };
  thread.messages.push(thinkingMsg);
  renderMessages();

  const controller = new AbortController();
  activeChatAbortController = controller;

  try {
    const result = await queryGeminiDirectOrNode(text, attachmentsCopy, historyBefore, {
      signal: controller.signal,
      onProgress: (statusText) => updateThinkingProgress(targetThreadId, thinkingId, statusText)
    });
    const aiMsg = {
      id: `msg_a_${Date.now()}`,
      role: "assistant",
      content: result.text,
      generatedImages: result.generatedImages || undefined,
      modelUsed: result.modelUsed
    };
    replaceThinkingMessage(targetThreadId, thinkingId, aiMsg);

    const liveThread = resolveThreadById(targetThreadId) || thread;
    if (cloudUser) {
      NexusCloud.saveThreadAndMessage({
        thread: liveThread,
        message: aiMsg,
        totalMessages: liveThread.messages.length
      }).catch((err) => console.warn("Cloud save assistant msg error:", err));
    }
    pushThreadToNodeServer(liveThread);
  } catch (err) {
    const rawMsg = String(err?.message || err || "");
    const isMissingKey = err?.code === "MISSING_GEMINI_API_KEY" || rawMsg === "MISSING_GEMINI_API_KEY";
    const isCancelled = err?.code === "USER_CANCELLED";
    replaceThinkingMessage(
      targetThreadId,
      thinkingId,
      isCancelled
        ? {
            id: `msg_err_${Date.now()}`,
            role: "assistant",
            content: "Consulta cancelada."
          }
        : {
            id: `msg_err_${Date.now()}`,
            role: "assistant",
            needsApiKey: isMissingKey,
            content: isMissingKey
              ? "Falta tu API Key de Gemini. Cambia a 'Automático (Sin clave)' o pégala en Ajustes."
              : `No se pudo obtener respuesta (${rawMsg}). Puedes reintentar o cambiar de motor en Ajustes.`
          }
    );
  } finally {
    if (activeChatAbortController === controller) {
      activeChatAbortController = null;
    }
  }
}

async function attachSvgMarkupAsRaster(svgText, sourceName = `imagen_${Date.now()}.svg`) {
  if (state.autoConvertSvg === false) {
    pendingAttachments.push({
      name: sourceName,
      type: "image/svg+xml",
      dataUrl: null,
      textContent: svgText
    });
    renderAttachments();
    return;
  }
  const scale = Number(state.svgDefaultScale || 2);
  const quality = Number(state.jpegQuality || 92) / 100;
  const converted = await convertSvgToRaster(svgText, { scale, quality });
  if (converted) {
    const pngName = sourceName.replace(/\.svg$/i, "") + ".png";
    pendingAttachments.push({
      name: pngName,
      type: "image/png",
      dataUrl: converted.pngDataUrl,
      jpgDataUrl: converted.jpgDataUrl,
      svgCode: converted.cleanSvg,
      originalSvgName: sourceName,
      isSvgConverted: true,
      textContent: null
    });
  } else {
    pendingAttachments.push({
      name: sourceName,
      type: "image/svg+xml",
      dataUrl: null,
      textContent: svgText
    });
  }
  renderAttachments();
}

function handleFiles(fileList) {
  Array.from(fileList || []).forEach((file) => {
    const isSvg =
      (file.type || "").toLowerCase() === "image/svg+xml" ||
      /\.svg$/i.test(file.name || "");
    const reader = new FileReader();
    reader.onload = async () => {
      if (isSvg && typeof reader.result === "string") {
        await attachSvgMarkupAsRaster(reader.result, file.name || `vector_${Date.now()}.svg`);
        return;
      }
      const isImage = (file.type || "").startsWith("image/");
      pendingAttachments.push({
        name: file.name,
        type: file.type || "application/octet-stream",
        dataUrl: isImage && typeof reader.result === "string" ? reader.result : null,
        textContent: !isImage && typeof reader.result === "string" ? reader.result : null
      });
      renderAttachments();
    };
    if (!isSvg && (file.type || "").startsWith("image/")) {
      reader.readAsDataURL(file);
    } else {
      reader.readAsText(file);
    }
  });
}

function switchTab(tabId) {
  document.querySelectorAll(".tab-view").forEach((view) => {
    view.classList.toggle("active", view.id === tabId);
  });
  document.querySelectorAll(".dock-item").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.tab === tabId);
  });
  if (tabId === "view-library") renderLibrary();
  if (tabId === "view-studio") {
    codeEditorTextarea.value = state.studioCode || DEFAULT_STUDIO_HTML;
    updateStudioPreview();
  }
  if (tabId === "view-settings") {
    updateApiKeyUi();
  }
}

function updateStudioPreview() {
  livePreviewFrame.srcdoc = codeEditorTextarea.value || DEFAULT_STUDIO_HTML;
}

function downloadFile(filename, content, mime = "text/html") {
  const blob = new Blob([content], { type: mime });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

async function handleGoogleLogin() {
  authErrorBanner.classList.add("hidden");
  try {
    const user = await NexusCloud.signInWithGoogle();
    cloudUser = user;
    state.authenticated = true;
    state.devMode = false;
    saveStateLocal();
    syncAuthView();
  } catch (err) {
    const code = err?.code || "";
    const msg =
      code === "auth/unauthorized-domain"
        ? `Añade el dominio "${window.location.hostname}" en Firebase Console → Authentication → Settings → Authorized domains, o entra en Modo Dev.`
        : `No se pudo iniciar sesión con Google (${err.message || code}). Puedes usar Modo Dev mientras tanto.`;
    authErrorBanner.textContent = msg;
    authErrorBanner.classList.remove("hidden");
  }
}

let unsubscribeCloudProfile = null;

function applyCloudApiKeysToLocal(profile) {
  if (!profile) return;
  const localStudio = getStoredGeminiApiKey();
  const localGemini = getStoredSecondaryApiKey();
  const hasCloudStudioField = typeof profile.aiStudioApiKey === "string";
  const hasCloudGeminiField = typeof profile.geminiApiKey === "string";
  const cloudStudio = (profile.aiStudioApiKey || "").trim();
  const cloudGemini = (profile.geminiApiKey || "").trim();

  let changed = false;
  if (hasCloudStudioField && cloudStudio !== localStudio) {
    setStoredGeminiApiKey(cloudStudio);
    if (geminiApiKeyInput) geminiApiKeyInput.value = "";
    changed = true;
  }
  if (hasCloudGeminiField && cloudGemini !== localGemini) {
    setStoredSecondaryApiKey(cloudGemini);
    if (geminiApiKey2Input) geminiApiKey2Input.value = "";
    changed = true;
  }
  // If user configured keys locally before signing into Google and cloud has none yet, upload them
  if ((!hasCloudStudioField && localStudio) || (!hasCloudGeminiField && localGemini)) {
    NexusCloud.saveCloudApiKeys({
      aiStudioApiKey: !hasCloudStudioField && localStudio ? localStudio : undefined,
      geminiApiKey: !hasCloudGeminiField && localGemini ? localGemini : undefined
    }).catch(() => {});
  }
  if (changed) {
    updateSyncStatusUi();
    const firstKey = getConfiguredApiKeys()[0];
    if (firstKey) fetchAvailableGeminiModels(firstKey);
  }
}

function attachCloudSubscriptions(user) {
  if (unsubscribeCloudThreads) {
    unsubscribeCloudThreads();
    unsubscribeCloudThreads = null;
  }
  if (unsubscribeCloudProfile) {
    unsubscribeCloudProfile();
    unsubscribeCloudProfile = null;
  }
  if (!user) return;
  NexusCloud.ensureUserProfile(user, state)
    .then((profile) => {
      if (profile) applyCloudApiKeysToLocal(profile);
    })
    .catch(() => {});
  unsubscribeCloudProfile = NexusCloud.subscribeUserProfile(
    (profile) => applyCloudApiKeysToLocal(profile),
    (err) => console.warn("Firestore profile subscribe error:", err)
  );
  unsubscribeCloudThreads = NexusCloud.subscribeThreads(
    (cloudThreads) => {
      const msgCache = new Map(state.threads.map((t) => [t.id, t.messages]));
      const merged = cloudThreads.map((ct) => ({
        ...ct,
        messages: msgCache.get(ct.id) || []
      }));
      // Keep any in-progress local thread that hasn't finished its first Firestore snapshot yet
      state.threads.forEach((localThread) => {
        if (!merged.some((t) => t.id === localThread.id) && Array.isArray(localThread.messages) && localThread.messages.length > 0) {
          merged.unshift(localThread);
        }
      });
      state.threads = merged;
      saveStateLocal();
      renderLibrary();
    },
    (err) => console.warn("Firestore threads subscribe error:", err)
  );
  NexusCloud.loadLatestStudioProject()
    .then((proj) => {
      if (proj && proj.encryptedCode) {
        state.studioCode = proj.encryptedCode;
        codeEditorTextarea.value = proj.encryptedCode;
        saveStateLocal();
      }
    })
    .catch(() => {});
}

// Event bindings
document.getElementById("btn-enter-google").addEventListener("click", handleGoogleLogin);
document.getElementById("btn-connect-google").addEventListener("click", handleGoogleLogin);

document.getElementById("btn-enter-dev").addEventListener("click", () => {
  const expectedPin = (state.accessPin || "").trim();
  const enteredPin = (document.getElementById("access-code-input")?.value || "").trim();
  if (expectedPin && enteredPin !== expectedPin) {
    authErrorBanner.textContent = "Código de acceso incorrecto.";
    authErrorBanner.classList.remove("hidden");
    return;
  }
  authErrorBanner.classList.add("hidden");
  state.authenticated = true;
  state.devMode = true;
  saveStateLocal();
  syncAuthView();
  renderMessages();
});

document.getElementById("btn-sign-out").addEventListener("click", async () => {
  if (cloudUser) {
    await NexusCloud.signOutUser().catch(() => {});
  }
  cloudUser = null;
  state.authenticated = false;
  saveStateLocal();
  syncAuthView();
});

document.querySelectorAll(".dock-item").forEach((btn) => {
  btn.addEventListener("click", () => switchTab(btn.dataset.tab));
});

document.getElementById("btn-notice-go-settings")?.addEventListener("click", openSettingsForApiKey);

document.querySelectorAll(".mode-pill[data-mode]").forEach((pill) => {
  pill.addEventListener("click", () => {
    state.mode = pill.dataset.mode;
    document.querySelectorAll(".mode-pill[data-mode]").forEach((p) => p.classList.toggle("active", p === pill));
    saveStateLocal();
    renderStarters();
  });
});

document.getElementById("btn-new-thread").addEventListener("click", () => {
  state.activeThreadId = null;
  saveStateLocal();
  renderMessages();
});

document.getElementById("btn-web-search").addEventListener("click", (e) => {
  state.webSearch = !state.webSearch;
  e.currentTarget.classList.toggle("active", state.webSearch);
  saveStateLocal();
});

document.getElementById("btn-deep-research").addEventListener("click", (e) => {
  state.deepResearch = !state.deepResearch;
  e.currentTarget.classList.toggle("active", state.deepResearch);
  saveStateLocal();
});

document.getElementById("btn-send").addEventListener("click", sendCurrentPrompt);
promptInput.addEventListener("keydown", (e) => {
  if (e.key === "Enter" && !e.shiftKey && state.sendOnEnter !== false) {
    e.preventDefault();
    sendCurrentPrompt();
  }
});

promptInput.addEventListener("paste", async (e) => {
  const pastedText = (e.clipboardData?.getData("text/plain") || "").trim();
  if (/^(?:<\?xml[\s\S]*?\?>\s*)?<svg[\s>][\s\S]*<\/svg>$/i.test(pastedText)) {
    e.preventDefault();
    await attachSvgMarkupAsRaster(pastedText, `svg_pegado_${Date.now()}.svg`);
    return;
  }
  if (pastedText.length >= 800 || pastedText.split("\n").length >= 20) {
    e.preventDefault();
    packageTextAsAttachment(pastedText);
    promptInput.focus();
  }
});

document.getElementById("btn-attach-file").addEventListener("click", () => document.getElementById("file-input").click());
document.getElementById("btn-attach-image").addEventListener("click", () => document.getElementById("image-input").click());
document.getElementById("btn-paste-clipboard")?.addEventListener("click", async () => {
  try {
    if (navigator.clipboard?.read) {
      const items = await navigator.clipboard.read();
      const files = [];
      for (const item of items) {
        const imgType = item.types.find((t) => t.startsWith("image/"));
        if (imgType) {
          const blob = await item.getType(imgType);
          const ext = imgType.includes("svg") ? "svg" : (imgType.split("/")[1] || "png");
          files.push(new File([blob], `pegado_${Date.now()}.${ext}`, { type: imgType }));
        }
      }
      if (files.length > 0) {
        handleFiles(files);
        return;
      }
    }
    if (navigator.clipboard?.readText) {
      const txt = (await navigator.clipboard.readText() || "").trim();
      if (/^(?:<\?xml[\s\S]*?\?>\s*)?<svg[\s>][\s\S]*<\/svg>$/i.test(txt)) {
        await attachSvgMarkupAsRaster(txt, `svg_pegado_${Date.now()}.svg`);
      } else if (txt.length >= 800 || txt.split("\n").length >= 20) {
        packageTextAsAttachment(txt);
      } else if (txt) {
        promptInput.value = (promptInput.value ? promptInput.value + "\n" : "") + txt;
        promptInput.focus();
      }
    }
  } catch (_) {
    alert("Usa Ctrl+V para pegar imágenes o texto directamente en el chat.");
  }
});
document.getElementById("file-input").addEventListener("change", (e) => {
  handleFiles(e.target.files);
  e.target.value = "";
});
document.getElementById("image-input").addEventListener("change", (e) => {
  handleFiles(e.target.files);
  e.target.value = "";
});

document.getElementById("btn-export-bundle").addEventListener("click", () => {
  downloadFile("nexus_web_project.html", state.studioCode || DEFAULT_STUDIO_HTML, "text/html");
});

// Text Preview Modal Bindings (Claude-style text view/unpack/copy)
document.getElementById("btn-text-preview-close")?.addEventListener("click", closeTextPreview);
document.getElementById("btn-text-preview-ok")?.addEventListener("click", closeTextPreview);
document.getElementById("btn-text-preview-copy")?.addEventListener("click", async () => {
  if (!currentPreviewText) return;
  try {
    await navigator.clipboard.writeText(currentPreviewText);
    showToastPill("Texto copiado al portapapeles");
  } catch (_) {
    showToastPill("Selecciona el texto para copiarlo manualmente");
  }
});
document.getElementById("btn-text-preview-unpack")?.addEventListener("click", () => {
  if (!currentPreviewText) return;
  promptInput.value = (promptInput.value ? promptInput.value + "\n\n" : "") + currentPreviewText;
  promptInput.focus();
  closeTextPreview();
  showToastPill("Texto desempaquetado en el campo de texto");
});
document.getElementById("text-preview-modal")?.addEventListener("click", (e) => {
  if (e.target.id === "text-preview-modal") closeTextPreview();
});

// Ctrl+V / Clipboard image & file paste support
function extractFilesFromClipboard(clipboardData) {
  const collected = [];
  if (!clipboardData) return collected;
  if (clipboardData.items && clipboardData.items.length > 0) {
    Array.from(clipboardData.items).forEach((item, idx) => {
      if (item.kind === "file") {
        const file = item.getAsFile();
        if (file) {
          const ext = (file.type || "").split("/")[1] || "png";
          const safeName =
            !file.name || file.name === "image.png"
              ? `captura_${Date.now()}_${idx}.${ext}`
              : file.name;
          try {
            collected.push(new File([file], safeName, { type: file.type || "image/png" }));
          } catch (_) {
            collected.push(file);
          }
        }
      }
    });
  }
  if (collected.length === 0 && clipboardData.files && clipboardData.files.length > 0) {
    return Array.from(clipboardData.files);
  }
  return collected;
}

window.addEventListener("paste", async (e) => {
  if (!state.authenticated && !cloudUser) return;
  const target = e.target;
  const isSettingsOrStudioInput =
    target &&
    (target.id === "code-editor-textarea" ||
      target.id === "gemini-api-key-input" ||
      target.id === "gemini-api-key2-input" ||
      target.id === "gemini-endpoint-input" ||
      target.id === "compat-base-url" ||
      target.id === "compat-model-input" ||
      target.id === "compat-api-key-input" ||
      target.id === "custom-system-prompt" ||
      target.id === "access-pin-input" ||
      target.id === "server-url-input" ||
      target.id === "svg-conv-code-input");
  if (isSettingsOrStudioInput) return;

  const files = extractFilesFromClipboard(e.clipboardData);
  if (files.length > 0) {
    e.preventDefault();
    handleFiles(files);
    if (!document.getElementById("view-chat").classList.contains("active")) {
      switchTab("view-chat");
    }
    promptInput?.focus();
    return;
  }

  const pastedText = (e.clipboardData?.getData("text/plain") || "").trim();
  if (/^(?:<\?xml[\s\S]*?\?>\s*)?<svg[\s>][\s\S]*<\/svg>$/i.test(pastedText)) {
    e.preventDefault();
    await attachSvgMarkupAsRaster(pastedText, `svg_pegado_${Date.now()}.svg`);
    if (!document.getElementById("view-chat").classList.contains("active")) {
      switchTab("view-chat");
    }
    promptInput?.focus();
    return;
  }

  if (target !== promptInput && (pastedText.length >= 800 || pastedText.split("\n").length >= 20)) {
    e.preventDefault();
    packageTextAsAttachment(pastedText);
    if (!document.getElementById("view-chat").classList.contains("active")) {
      switchTab("view-chat");
    }
    promptInput?.focus();
  }
});

// Drag & Drop support
window.addEventListener("dragover", (e) => {
  e.preventDefault();
  if (state.authenticated || cloudUser) dragOverlay.classList.remove("hidden");
});
window.addEventListener("dragleave", (e) => {
  if (e.clientX <= 0 || e.clientY <= 0 || e.clientX >= window.innerWidth || e.clientY >= window.innerHeight) {
    dragOverlay.classList.add("hidden");
  }
});
window.addEventListener("drop", (e) => {
  e.preventDefault();
  dragOverlay.classList.add("hidden");
  if (!state.authenticated && !cloudUser) return;
  if (e.dataTransfer?.files?.length) {
    handleFiles(e.dataTransfer.files);
  } else {
    const droppedText = (e.dataTransfer?.getData("text/plain") || "").trim();
    if (droppedText) {
      if (droppedText.length >= 800 || droppedText.split("\n").length >= 20) {
        packageTextAsAttachment(droppedText);
      } else {
        promptInput.value = (promptInput.value ? promptInput.value + "\n" : "") + droppedText;
      }
    }
  }
});

// Voice Dictation
const voiceBtn = document.getElementById("btn-voice-input");
voiceBtn.addEventListener("click", () => {
  const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!SpeechRec) {
    alert("Tu navegador no soporta reconocimiento de voz Web Speech API.");
    return;
  }
  if (isListening && recognition) {
    recognition.stop();
    return;
  }
  recognition = new SpeechRec();
  recognition.lang = "es-ES";
  recognition.onstart = () => {
    isListening = true;
    voiceBtn.classList.add("listening");
    const icon = voiceBtn.querySelector(".ms-icon");
    if (icon) icon.textContent = "stop";
  };
  recognition.onresult = (event) => {
    const transcript = event.results?.[0]?.[0]?.transcript || "";
    if (transcript) promptInput.value = (promptInput.value ? promptInput.value + " " : "") + transcript;
  };
  recognition.onend = () => {
    isListening = false;
    voiceBtn.classList.remove("listening");
    const icon = voiceBtn.querySelector(".ms-icon");
    if (icon) icon.textContent = "mic";
  };
  recognition.start();
});

// Studio controls
document.getElementById("studio-tab-editor").addEventListener("click", () => {
  document.getElementById("studio-tab-editor").classList.add("active");
  document.getElementById("studio-tab-preview").classList.remove("active");
  document.getElementById("studio-editor-pane").classList.add("active");
  document.getElementById("studio-preview-pane").classList.remove("active");
});
document.getElementById("studio-tab-preview").addEventListener("click", () => {
  document.getElementById("studio-tab-preview").classList.add("active");
  document.getElementById("studio-tab-editor").classList.remove("active");
  document.getElementById("studio-preview-pane").classList.add("active");
  document.getElementById("studio-editor-pane").classList.remove("active");
  updateStudioPreview();
});
codeEditorTextarea.addEventListener("input", () => {
  state.studioCode = codeEditorTextarea.value;
  saveStateLocal();
});
document.getElementById("btn-studio-save-cloud").addEventListener("click", async () => {
  state.studioCode = codeEditorTextarea.value;
  saveStateLocal();
  let savedRemote = false;
  if (cloudUser) {
    savedRemote = await NexusCloud.saveStudioProject({
      projectId: "web_studio_default",
      name: "NE><US Web Studio",
      language: "html",
      code: state.studioCode
    }).catch(() => false);
  }
  if (nodeServerInfo.available) {
    await pushThreadToNodeServer(getActiveThread() || { id: "studio_sync", title: "Studio", messages: [] });
    savedRemote = true;
  }
  alert(savedRemote ? "Proyecto guardado en el servidor." : "Guardado localmente en el navegador.");
});
document.getElementById("btn-studio-reset").addEventListener("click", () => {
  state.studioCode = DEFAULT_STUDIO_HTML;
  codeEditorTextarea.value = DEFAULT_STUDIO_HTML;
  saveStateLocal();
  updateStudioPreview();
});
document.getElementById("btn-studio-download").addEventListener("click", () => {
  downloadFile("nexus_studio_app.html", codeEditorTextarea.value || DEFAULT_STUDIO_HTML);
});

// Settings controls — General, Gemini API Keys, SVG, Accessibility, Privacy
document.getElementById("toggle-forced-offline")?.addEventListener("change", (e) => {
  state.forcedOffline = e.target.checked;
  saveStateLocal();
  updateSyncStatusUi();
});
document.getElementById("toggle-send-on-enter")?.addEventListener("change", (e) => {
  state.sendOnEnter = e.target.checked;
  saveStateLocal();
});
document.getElementById("toggle-autosave-history")?.addEventListener("change", (e) => {
  state.autoSaveHistory = e.target.checked;
  saveStateLocal();
});

aiProviderSelect?.addEventListener("change", (e) => {
  state.aiProvider = e.target.value || "auto_keyless";
  saveStateLocal();
  updateSyncStatusUi();
});

document.getElementById("btn-save-compat")?.addEventListener("click", () => {
  const url = (compatBaseUrlInput?.value || "").trim() || "http://localhost:11434/v1";
  const model = (compatModelInput?.value || "").trim() || "llama3.2";
  const key = (compatApiKeyInput?.value || "").trim();
  if (!/^https?:\/\//i.test(url)) {
    alert("La URL del proveedor compatible debe empezar por http:// o https://");
    return;
  }
  state.compatBaseUrl = url;
  state.compatModel = model;
  setStoredCompatApiKey(key);
  saveStateLocal();
  updateSyncStatusUi();
  alert(`Proveedor compatible guardado (${model}).`);
});

document.getElementById("btn-toggle-key-vis")?.addEventListener("click", (e) => {
  if (!geminiApiKeyInput) return;
  const show = geminiApiKeyInput.type === "password";
  geminiApiKeyInput.type = show ? "text" : "password";
  const icon = e.currentTarget.querySelector(".ms-icon");
  if (icon) icon.textContent = show ? "visibility_off" : "visibility";
});

document.getElementById("btn-save-gemini-key")?.addEventListener("click", async () => {
  const raw = (geminiApiKeyInput?.value || "").trim();
  if (!raw) {
    alert("Pega una API Key de Google AI Studio válida antes de guardar.");
    return;
  }
  setStoredGeminiApiKey(raw);
  rasterQuotaZeroKeys.delete(raw);
  updateSyncStatusUi();
  fetchAvailableGeminiModels(raw);
  if (cloudUser) {
    try {
      await NexusCloud.saveCloudApiKeys({ aiStudioApiKey: raw });
      alert(`API Key de Google AI Studio guardada en tu cuenta de Google (${cloudUser.email || ""}) y en este navegador.`);
      return;
    } catch (err) {
      console.warn("Cloud API key save error:", err);
    }
  }
  alert("API Key de Google AI Studio guardada localmente. Conecta Google para guardarla en tu cuenta.");
});

document.getElementById("btn-toggle-key2-vis")?.addEventListener("click", (e) => {
  if (!geminiApiKey2Input) return;
  const show = geminiApiKey2Input.type === "password";
  geminiApiKey2Input.type = show ? "text" : "password";
  const icon = e.currentTarget.querySelector(".ms-icon");
  if (icon) icon.textContent = show ? "visibility_off" : "visibility";
});

document.getElementById("btn-save-gemini-key2")?.addEventListener("click", async () => {
  const raw = (geminiApiKey2Input?.value || "").trim();
  if (!raw) {
    alert("Pega una API Key de Gemini válida antes de guardar.");
    return;
  }
  setStoredSecondaryApiKey(raw);
  rasterQuotaZeroKeys.delete(raw);
  updateSyncStatusUi();
  if (!getStoredGeminiApiKey() || cachedAvailableModels.length === 0) {
    fetchAvailableGeminiModels(raw);
  }
  if (cloudUser) {
    try {
      await NexusCloud.saveCloudApiKeys({ geminiApiKey: raw });
      alert(`API Key de Gemini guardada en tu cuenta de Google (${cloudUser.email || ""}) y en este navegador.`);
      return;
    } catch (err) {
      console.warn("Cloud Gemini API key save error:", err);
    }
  }
  alert("API Key de Gemini guardada localmente. Conecta Google para guardarla en tu cuenta.");
});

geminiKeyPrioritySelect?.addEventListener("change", (e) => {
  state.keyPriority = e.target.value;
  saveStateLocal();
});

document.getElementById("btn-save-gemini-endpoint")?.addEventListener("click", () => {
  const raw = (geminiEndpointInput?.value || "").trim();
  if (raw && !/^https?:\/\//i.test(raw)) {
    alert("La URL del endpoint debe empezar por http:// o https://");
    return;
  }
  state.geminiEndpoint = raw;
  saveStateLocal();
  const keys = getConfiguredApiKeys();
  if (keys[0]) fetchAvailableGeminiModels(keys[0]);
  alert(raw ? `Endpoint actualizado: ${raw}` : "Endpoint restaurado al oficial de Gemini.");
});

document.getElementById("model-select")?.addEventListener("change", (e) => {
  state.selectedModel = e.target.value;
  saveStateLocal();
});

btnClearGeminiKey?.addEventListener("click", async () => {
  const old = getStoredGeminiApiKey();
  if (old) rasterQuotaZeroKeys.delete(old);
  setStoredGeminiApiKey("");
  if (geminiApiKeyInput) geminiApiKeyInput.value = "";
  updateSyncStatusUi();
  if (cloudUser) {
    await NexusCloud.saveCloudApiKeys({ aiStudioApiKey: "" }).catch(() => {});
  }
});

btnClearGeminiKey2?.addEventListener("click", async () => {
  const old = getStoredSecondaryApiKey();
  if (old) rasterQuotaZeroKeys.delete(old);
  setStoredSecondaryApiKey("");
  if (geminiApiKey2Input) geminiApiKey2Input.value = "";
  updateSyncStatusUi();
  if (cloudUser) {
    await NexusCloud.saveCloudApiKeys({ geminiApiKey: "" }).catch(() => {});
  }
});

document.getElementById("temperature-range")?.addEventListener("input", (e) => {
  state.temperature = Number(e.target.value) / 10;
  saveStateLocal();
  const tv = document.getElementById("temp-val");
  if (tv) tv.textContent = state.temperature.toFixed(1);
});

document.getElementById("btn-save-system-prompt")?.addEventListener("click", () => {
  state.customSystemPrompt = (document.getElementById("custom-system-prompt")?.value || "").trim();
  saveStateLocal();
  alert("Instrucciones personalizadas guardadas.");
});

document.getElementById("toggle-auto-svg")?.addEventListener("change", (e) => {
  state.autoConvertSvg = e.target.checked;
  saveStateLocal();
});
document.getElementById("settings-svg-scale")?.addEventListener("change", (e) => {
  state.svgDefaultScale = Number(e.target.value || 2);
  saveStateLocal();
  const modalScale = document.getElementById("svg-conv-scale");
  if (modalScale) modalScale.value = String(state.svgDefaultScale);
});
document.getElementById("jpeg-quality-range")?.addEventListener("input", (e) => {
  state.jpegQuality = Number(e.target.value || 92);
  saveStateLocal();
  const jv = document.getElementById("jpeg-quality-val");
  if (jv) jv.textContent = `${state.jpegQuality}%`;
});
document.getElementById("btn-settings-open-svg")?.addEventListener("click", () => openSvgConverter());

document.querySelectorAll("[data-theme-set]").forEach((btn) => {
  btn.addEventListener("click", () => {
    state.theme = btn.dataset.themeSet;
    saveStateLocal();
    applyTheme();
    if (cloudUser) NexusCloud.updateUserPreferences(state).catch(() => {});
  });
});
document.querySelectorAll("[data-accent-set]").forEach((btn) => {
  btn.addEventListener("click", () => {
    state.accent = btn.dataset.accentSet;
    saveStateLocal();
    applyTheme();
  });
});
document.getElementById("toggle-high-contrast")?.addEventListener("change", (e) => {
  state.highContrast = e.target.checked;
  saveStateLocal();
  applyTheme();
});
document.getElementById("font-scale-range").addEventListener("input", (e) => {
  state.fontScale = Number(e.target.value);
  saveStateLocal();
  applyTheme();
});
document.querySelectorAll(".font-preset-btn").forEach((btn) => {
  btn.addEventListener("click", () => {
    state.fontScale = Number(btn.dataset.fontPreset || 100);
    saveStateLocal();
    applyTheme();
  });
});
document.getElementById("btn-quick-theme").addEventListener("click", () => switchTab("view-settings"));

document.getElementById("toggle-alerts-enabled")?.addEventListener("change", (e) => {
  state.alertsEnabled = e.target.checked;
  saveStateLocal();
});
document.getElementById("btn-save-access-pin")?.addEventListener("click", () => {
  const pin = (document.getElementById("access-pin-input")?.value || "").trim();
  state.accessPin = pin;
  saveStateLocal();
  alert(pin ? "Código de acceso local guardado." : "Código de acceso local eliminado.");
});
document.getElementById("btn-export-chats-json")?.addEventListener("click", () => {
  downloadFile(
    `nexus_chats_backup_${Date.now()}.json`,
    JSON.stringify({ exportedAt: new Date().toISOString(), threads: state.threads }, null, 2),
    "application/json"
  );
});
document.getElementById("btn-clear-all-history")?.addEventListener("click", () => {
  if (!confirm("¿Borrar todo el historial local de conversaciones?")) return;
  state.threads = [];
  state.activeThreadId = null;
  saveStateLocal();
  renderMessages();
  renderLibrary();
});

window.matchMedia?.("(prefers-color-scheme: dark)")?.addEventListener("change", () => {
  if (state.theme === "system") applyTheme();
});

if (serverUrlInput) serverUrlInput.value = state.serverUrl || "";
document.getElementById("btn-save-server-url").addEventListener("click", async () => {
  state.serverUrl = (serverUrlInput.value || "").trim();
  saveStateLocal();
  await detectNodeServer();
  alert(
    nodeServerInfo.available
      ? `Conectado al servidor: ${nodeServerInfo.baseUrl}`
      : "No se detectó un servidor server.js activo en esa URL."
  );
});

// Tools modal
const openTools = () => toolsModal.classList.remove("hidden");
const closeTools = () => toolsModal.classList.add("hidden");
document.getElementById("btn-tools-open").addEventListener("click", openTools);
document.getElementById("btn-open-tools-sub").addEventListener("click", openTools);
document.getElementById("btn-tools-close").addEventListener("click", closeTools);
toolsModal.addEventListener("click", (e) => {
  if (e.target === toolsModal) closeTools();
});
document.querySelectorAll(".tool-card").forEach((card) => {
  if (!card.dataset.toolPrompt) return;
  card.addEventListener("click", () => {
    promptInput.value = card.dataset.toolPrompt + " ";
    closeTools();
    switchTab("view-chat");
    promptInput.focus();
  });
});

// Automatic SVG -> PNG / JPEG Converter Modal
const svgConvModal = document.getElementById("svg-converter-modal");
const svgConvFileInput = document.getElementById("svg-conv-file-input");
const svgConvScaleSelect = document.getElementById("svg-conv-scale");
const svgConvAutoFormat = document.getElementById("svg-conv-auto-format");
const svgConvCodeInput = document.getElementById("svg-conv-code-input");
const svgConvResult = document.getElementById("svg-conv-result");
const svgConvPreviewImg = document.getElementById("svg-conv-preview-img");
const svgConvDims = document.getElementById("svg-conv-dims");

let currentSvgConvOutput = null;
let currentSvgConvName = "imagen";

function openSvgConverter() {
  closeTools();
  svgConvModal?.classList.remove("hidden");
}

function closeSvgConverter() {
  svgConvModal?.classList.add("hidden");
}

async function runSvgModalConversion({ autoDownload = false } = {}) {
  const code = (svgConvCodeInput?.value || "").trim();
  if (!code || !code.includes("<svg")) {
    currentSvgConvOutput = null;
    svgConvResult?.classList.add("hidden");
    return;
  }
  const scale = Number(svgConvScaleSelect?.value || 2);
  const res = await convertSvgToRaster(code, { scale });
  if (!res) {
    currentSvgConvOutput = null;
    svgConvResult?.classList.add("hidden");
    if (svgConvDims) svgConvDims.textContent = "SVG inválido";
    return;
  }
  currentSvgConvOutput = res;
  if (svgConvPreviewImg) svgConvPreviewImg.src = res.pngDataUrl;
  if (svgConvDims) svgConvDims.textContent = `${res.width} × ${res.height} px · PNG & JPEG listos`;
  svgConvResult?.classList.remove("hidden");

  if (autoDownload) {
    const mode = svgConvAutoFormat?.value || "preview";
    if (mode === "png") {
      triggerDownloadDataUrl(res.pngDataUrl, `${currentSvgConvName}.png`);
    } else if (mode === "jpeg") {
      triggerDownloadDataUrl(res.jpgDataUrl, `${currentSvgConvName}.jpg`);
    }
  }
}

document.getElementById("btn-open-svg-converter")?.addEventListener("click", openSvgConverter);
document.getElementById("btn-svg-conv-close")?.addEventListener("click", closeSvgConverter);
svgConvModal?.addEventListener("click", (e) => {
  if (e.target === svgConvModal) closeSvgConverter();
});
document.getElementById("btn-svg-conv-pick")?.addEventListener("click", () => svgConvFileInput?.click());
svgConvFileInput?.addEventListener("change", (e) => {
  const file = e.target.files?.[0];
  if (!file) return;
  currentSvgConvName = (file.name || "imagen").replace(/\.svg$/i, "") || "imagen";
  const reader = new FileReader();
  reader.onload = () => {
    if (typeof reader.result === "string" && svgConvCodeInput) {
      svgConvCodeInput.value = reader.result;
      runSvgModalConversion({ autoDownload: true });
    }
  };
  reader.readAsText(file);
  e.target.value = "";
});
svgConvCodeInput?.addEventListener("input", () => runSvgModalConversion({ autoDownload: false }));
svgConvCodeInput?.addEventListener("paste", () => {
  setTimeout(() => runSvgModalConversion({ autoDownload: true }), 20);
});
svgConvScaleSelect?.addEventListener("change", () => runSvgModalConversion({ autoDownload: false }));
document.getElementById("btn-svg-conv-dl-png")?.addEventListener("click", () => {
  if (currentSvgConvOutput?.pngDataUrl) {
    triggerDownloadDataUrl(currentSvgConvOutput.pngDataUrl, `${currentSvgConvName}.png`);
  }
});
document.getElementById("btn-svg-conv-dl-jpg")?.addEventListener("click", () => {
  if (currentSvgConvOutput?.jpgDataUrl) {
    triggerDownloadDataUrl(currentSvgConvOutput.jpgDataUrl, `${currentSvgConvName}.jpg`);
  }
});
document.getElementById("btn-svg-conv-attach")?.addEventListener("click", () => {
  if (!currentSvgConvOutput) return;
  pendingAttachments.push({
    name: `${currentSvgConvName}.png`,
    type: "image/png",
    dataUrl: currentSvgConvOutput.pngDataUrl,
    jpgDataUrl: currentSvgConvOutput.jpgDataUrl,
    svgCode: currentSvgConvOutput.cleanSvg,
    originalSvgName: `${currentSvgConvName}.svg`,
    isSvgConverted: true,
    textContent: null
  });
  renderAttachments();
  closeSvgConverter();
  switchTab("view-chat");
  promptInput?.focus();
});

// Firebase Auth listener (solo Auth + Firestore opcional, sin App Check ni Firebase AI)
NexusCloud.init((user) => {
  cloudUser = user;
  if (user) {
    state.authenticated = true;
    state.devMode = false;
    attachCloudSubscriptions(user);
  }
  syncAuthView();
  renderMessages();
});

// Init
applyTheme();
syncAuthView();
renderMessages();
renderLibrary();
codeEditorTextarea.value = state.studioCode || DEFAULT_STUDIO_HTML;
detectNodeServer();
const initialKeys = getConfiguredApiKeys();
if (initialKeys[0]) {
  fetchAvailableGeminiModels(initialKeys[0]);
}
