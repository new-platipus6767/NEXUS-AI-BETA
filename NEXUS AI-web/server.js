const http = require("http");
const fs = require("fs");
const path = require("path");
const { URL } = require("url");

const PORT = Number(process.env.PORT || 8080);
const ROOT_DIR = __dirname;
const DATA_DIR = path.join(ROOT_DIR, "server-data");
const DB_FILE = path.join(DATA_DIR, "nexus-db.json");

if (!fs.existsSync(DATA_DIR)) {
  fs.mkdirSync(DATA_DIR, { recursive: true });
}

function readDb() {
  try {
    if (fs.existsSync(DB_FILE)) {
      return JSON.parse(fs.readFileSync(DB_FILE, "utf8"));
    }
  } catch (err) {
    console.error("Error reading server DB:", err);
  }
  return { threads: [], studioCode: null, updatedAt: new Date().toISOString() };
}

function writeDb(db) {
  db.updatedAt = new Date().toISOString();
  fs.writeFileSync(DB_FILE, JSON.stringify(db, null, 2), "utf8");
}

const MIME_TYPES = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".js": "application/javascript; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".webmanifest": "application/manifest+json; charset=utf-8",
  ".svg": "image/svg+xml",
  ".svj": "image/svg+xml",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".png": "image/png",
  ".md": "text/markdown; charset=utf-8"
};

function sendJson(res, status, data) {
  res.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Authorization"
  });
  res.end(JSON.stringify(data));
}

function readJsonBody(req) {
  return new Promise((resolve, reject) => {
    let body = "";
    req.on("data", (chunk) => {
      body += chunk;
      if (body.length > 12 * 1024 * 1024) {
        reject(new Error("Payload too large"));
      }
    });
    req.on("end", () => {
      try {
        resolve(body ? JSON.parse(body) : {});
      } catch (e) {
        reject(e);
      }
    });
    req.on("error", reject);
  });
}

async function callGeminiFromServer({ promptText, mode, model, attachments, history }) {
  const apiKey = process.env.GEMINI_API_KEY || process.env.GOOGLE_API_KEY || "";
  if (!apiKey) {
    throw new Error("GEMINI_API_KEY_NOT_CONFIGURED");
  }

  const targetModel =
    model && /^gemini-[a-z0-9._-]+$/i.test(model) ? model : "gemini-3.5-flash-lite";

  const parts = [];
  if (Array.isArray(history) && history.length > 0) {
    const ctx = history
      .slice(-6)
      .map((m) => `${m.role === "user" ? "Usuario" : "NE><US AI"}: ${m.content}`)
      .join("\n");
    parts.push({ text: `Contexto:\n${ctx}\n\n[Modo ${mode}] ${promptText}` });
  } else {
    parts.push({ text: `[Modo ${mode}] ${promptText}` });
  }

  for (const att of attachments || []) {
    if (att.dataUrl && att.type && att.type.startsWith("image/")) {
      const base64 = att.dataUrl.split(",")[1];
      if (base64) {
        parts.push({ inline_data: { mime_type: att.type, data: base64 } });
      }
    } else if (att.textContent) {
      parts.push({ text: `\n[Archivo: ${att.name}]\n${att.textContent.slice(0, 12000)}` });
    }
  }

  const endpoint = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(
    targetModel
  )}:generateContent?key=${encodeURIComponent(apiKey)}`;

  const response = await fetch(endpoint, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      systemInstruction: {
        parts: [
          {
            text:
              mode === "CODE"
                ? "Eres NE><US AI Architect. Responde en español y entrega código funcional dentro de bloques ```html."
                : "Eres NE><US AI. Responde con claridad y precisión en español."
          }
        ]
      },
      contents: [{ role: "user", parts }]
    })
  });

  if (!response.ok) {
    const errText = await response.text();
    throw new Error(`Gemini HTTP ${response.status}: ${errText.slice(0, 200)}`);
  }

  const data = await response.json();
  const text =
    data?.candidates?.[0]?.content?.parts?.map((p) => p.text || "").join("") || "";
  return { text, modelUsed: targetModel };
}

const server = http.createServer(async (req, res) => {
  if (req.method === "OPTIONS") {
    res.writeHead(204, {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
      "Access-Control-Allow-Headers": "Content-Type, Authorization"
    });
    res.end();
    return;
  }

  const reqUrl = new URL(req.url, `http://${req.headers.host || "localhost"}`);
  const pathname = decodeURIComponent(reqUrl.pathname);

  // API endpoints for server persistence + AI proxy
  if (pathname === "/api/health" && req.method === "GET") {
    return sendJson(res, 200, {
      ok: true,
      serverStorage: true,
      serverAiReady: Boolean(process.env.GEMINI_API_KEY || process.env.GOOGLE_API_KEY)
    });
  }

  if (pathname === "/api/state" && req.method === "GET") {
    return sendJson(res, 200, readDb());
  }

  if (pathname === "/api/threads" && req.method === "POST") {
    try {
      const body = await readJsonBody(req);
      const db = readDb();
      if (Array.isArray(body.threads)) {
        db.threads = body.threads;
      } else if (body.thread) {
        const idx = db.threads.findIndex((t) => t.id === body.thread.id);
        if (idx >= 0) db.threads[idx] = body.thread;
        else db.threads.unshift(body.thread);
      }
      if (typeof body.studioCode === "string") {
        db.studioCode = body.studioCode;
      }
      writeDb(db);
      return sendJson(res, 200, { saved: true, updatedAt: db.updatedAt });
    } catch (err) {
      return sendJson(res, 400, { error: err.message });
    }
  }

  if (pathname.startsWith("/api/threads/") && req.method === "DELETE") {
    const id = pathname.replace("/api/threads/", "");
    const db = readDb();
    db.threads = db.threads.filter((t) => t.id !== id);
    writeDb(db);
    return sendJson(res, 200, { deleted: true });
  }

  if (pathname === "/api/ai/chat" && req.method === "POST") {
    try {
      const body = await readJsonBody(req);
      const result = await callGeminiFromServer(body);
      return sendJson(res, 200, result);
    } catch (err) {
      const status = err.message === "GEMINI_API_KEY_NOT_CONFIGURED" ? 503 : 500;
      return sendJson(res, status, { error: err.message });
    }
  }

  // Static files
  let safePath = path.normalize(pathname === "/" ? "/index.html" : pathname).replace(/^(\.\.[/\\])+/, "");
  let filePath = path.join(ROOT_DIR, safePath);
  if (!filePath.startsWith(ROOT_DIR) || filePath.includes("server-data")) {
    res.writeHead(403);
    res.end("Forbidden");
    return;
  }

  if (!fs.existsSync(filePath) || fs.statSync(filePath).isDirectory()) {
    filePath = path.join(ROOT_DIR, "index.html");
  }

  const ext = path.extname(filePath).toLowerCase();
  res.writeHead(200, { "Content-Type": MIME_TYPES[ext] || "application/octet-stream" });
  fs.createReadStream(filePath).pipe(res);
});

server.listen(PORT, () => {
  console.log(`NE><US AI Web Server listening on http://localhost:${PORT}`);
});
