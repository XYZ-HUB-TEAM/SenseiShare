export interface Env {
  DB: D1Database;
  TURN_KEY_ID?: string;
  TURN_API_TOKEN?: string;
  CUSTOM_TURN_URLS?: string;
  CUSTOM_TURN_USER?: string;
  CUSTOM_TURN_PASS?: string;
}

interface IceServer {
  urls: string[];
  username?: string;
  credential?: string;
}

interface RoomRow {
  code: string;
  sender_id: string;
  sender_name: string;
  host_token: string;
  files_json: string;
  total_bytes: number;
  status: string;
  offer_sdp: string;
  answer_sdp: string | null;
  created_at: number;
  expires_at: number;
}

interface SignalRow {
  id: number;
  sender_role: string;
  type: string;
  payload: string;
  created_at: number;
}

const ROOM_TTL_MS = 30 * 60 * 1000; // 30 minutes
const MAX_FILES_PER_ROOM = 200;
const MAX_SIGNALS_PER_ROOM = 120;
const MAX_SDP_BYTES = 64 * 1024;
const MAX_SIGNAL_BYTES = 4 * 1024;
const CODE_RE = /^\d{6}$/;

const DEFAULT_STUN_SERVERS: IceServer[] = [
  { urls: ["stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302"] }
];

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, X-Host-Token",
  "Access-Control-Max-Age": "86400"
};

function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...CORS_HEADERS
    }
  });
}

function errorJson(message: string, status = 400): Response {
  return json({ ok: false, error: message }, status);
}

function randomSixDigitCode(): string {
  const buf = new Uint32Array(1);
  crypto.getRandomValues(buf);
  const num = 100000 + (buf[0] % 900000);
  return String(num);
}

function randomHexToken(bytes = 24): string {
  const buf = new Uint8Array(bytes);
  crypto.getRandomValues(buf);
  return Array.from(buf, (b) => b.toString(16).padStart(2, "0")).join("");
}

function isTurnConfigured(env: Env): boolean {
  const hasCf = Boolean(env.TURN_KEY_ID && env.TURN_API_TOKEN);
  const hasCustom = Boolean(env.CUSTOM_TURN_URLS && env.CUSTOM_TURN_USER && env.CUSTOM_TURN_PASS);
  return hasCf || hasCustom;
}

async function resolveIceServers(env: Env): Promise<{ iceServers: IceServer[]; turnEnabled: boolean }> {
  const servers: IceServer[] = [...DEFAULT_STUN_SERVERS];
  let turnEnabled = false;

  // Option A: Cloudflare Realtime TURN dynamic short-lived credentials
  if (env.TURN_KEY_ID && env.TURN_API_TOKEN) {
    try {
      const resp = await fetch(
        `https://rtc.live.cloudflare.com/v1/turn/keys/${encodeURIComponent(env.TURN_KEY_ID)}/credentials/generate-ice-servers`,
        {
          method: "POST",
          headers: {
            Authorization: `Bearer ${env.TURN_API_TOKEN}`,
            "Content-Type": "application/json"
          },
          body: JSON.stringify({ ttl: 3600 })
        }
      );
      if (resp.ok) {
        const body = (await resp.json()) as { iceServers?: IceServer | IceServer[] };
        const raw = body.iceServers;
        const list = Array.isArray(raw) ? raw : raw ? [raw] : [];
        for (const item of list) {
          const urls = Array.isArray(item.urls) ? item.urls : item.urls ? [String(item.urls)] : [];
          if (urls.length > 0) {
            servers.push({
              urls,
              username: item.username,
              credential: item.credential
            });
            if (urls.some((u) => u.startsWith("turn:") || u.startsWith("turns:"))) {
              turnEnabled = true;
            }
          }
        }
      }
    } catch {
      // Fall back cleanly to STUN / custom TURN
    }
  }

  // Option B: Custom static TURN (e.g. Metered / coturn)
  if (!turnEnabled && env.CUSTOM_TURN_URLS && env.CUSTOM_TURN_USER && env.CUSTOM_TURN_PASS) {
    const urls = env.CUSTOM_TURN_URLS.split(",").map((s) => s.trim()).filter(Boolean);
    if (urls.length > 0) {
      servers.push({
        urls,
        username: env.CUSTOM_TURN_USER,
        credential: env.CUSTOM_TURN_PASS
      });
      turnEnabled = true;
    }
  }

  return { iceServers: servers, turnEnabled };
}

async function cleanupExpired(db: D1Database): Promise<void> {
  const now = Date.now();
  await db.batch([
    db.prepare("DELETE FROM signals WHERE code IN (SELECT code FROM rooms WHERE expires_at <= ?)").bind(now),
    db.prepare("DELETE FROM signals WHERE created_at <= ?").bind(now - ROOM_TTL_MS),
    db.prepare("DELETE FROM rooms WHERE expires_at <= ?").bind(now)
  ]);
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";

    // Health check endpoint (used by Sensei Share app's Test button)
    if (path === "/api/health" && request.method === "GET") {
      return json({
        ok: true,
        service: "sensei-wormhole",
        version: "1.0.8",
        turnConfigured: isTurnConfigured(env)
      });
    }

    // Public ICE configuration endpoint
    if (path === "/api/ice" && request.method === "GET") {
      const ice = await resolveIceServers(env);
      return json({ ok: true, ...ice });
    }

    // Create a new 6-digit Wormhole signaling room
    if (path === "/api/rooms" && request.method === "POST") {
      let body: Record<string, unknown>;
      try {
        body = (await request.json()) as Record<string, unknown>;
      } catch {
        return errorJson("Invalid JSON body", 400);
      }

      const offerSdp = typeof body.offerSdp === "string" ? body.offerSdp : "";
      if (!offerSdp || offerSdp.length > MAX_SDP_BYTES) {
        return errorJson("Invalid or oversized offer SDP", 400);
      }
      const senderId = String(body.senderId ?? "anon").slice(0, 64);
      const senderName = String(body.senderName ?? "Sensei Device").trim().slice(0, 48) || "Sensei Device";
      const rawFiles = Array.isArray(body.files) ? body.files : [];
      if (rawFiles.length > MAX_FILES_PER_ROOM) {
        return errorJson(`Too many files (max ${MAX_FILES_PER_ROOM})`, 400);
      }

      const files = rawFiles.map((f, idx) => {
        const rec = (f ?? {}) as Record<string, unknown>;
        return {
          index: typeof rec.index === "number" ? rec.index : idx,
          name: String(rec.name ?? `file_${idx + 1}`).slice(0, 180),
          sizeBytes: Math.max(0, Number(rec.sizeBytes ?? 0) || 0),
          mimeType: String(rec.mimeType ?? "application/octet-stream").slice(0, 100)
        };
      });
      const totalBytes = files.reduce((acc, f) => acc + f.sizeBytes, 0);
      const filesJson = JSON.stringify(files);
      const now = Date.now();
      const expiresAt = now + ROOM_TTL_MS;
      const hostToken = randomHexToken(24);

      let code = "";
      for (let attempt = 0; attempt < 8; attempt++) {
        const candidate = randomSixDigitCode();
        const existing = await env.DB.prepare("SELECT code, expires_at FROM rooms WHERE code = ?")
          .bind(candidate)
          .first<{ code: string; expires_at: number }>();
        if (!existing || existing.expires_at <= now) {
          if (existing) {
            await env.DB.batch([
              env.DB.prepare("DELETE FROM signals WHERE code = ?").bind(candidate),
              env.DB.prepare("DELETE FROM rooms WHERE code = ?").bind(candidate)
            ]);
          }
          await env.DB.prepare(
            "INSERT INTO rooms (code, sender_id, sender_name, host_token, files_json, total_bytes, status, offer_sdp, answer_sdp, created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?, 'waiting', ?, NULL, ?, ?)"
          )
            .bind(candidate, senderId, senderName, hostToken, filesJson, totalBytes, offerSdp, now, expiresAt)
            .run();
          code = candidate;
          break;
        }
      }

      if (!code) {
        return errorJson("Could not allocate a room code right now, please retry.", 503);
      }

      const ice = await resolveIceServers(env);
      const shareUrl = `${url.origin}/${code}`;
      return json({
        ok: true,
        code,
        hostToken,
        expiresAt,
        shareUrl,
        ...ice
      }, 201);
    }

    // Room routes: /api/rooms/:code[/answer|/signals]
    const roomMatch = path.match(/^\/api\/rooms\/(\d{6})(?:\/(answer|signals))?$/);
    if (roomMatch) {
      const code = roomMatch[1];
      const sub = roomMatch[2] ?? "";
      const now = Date.now();

      const room = await env.DB.prepare("SELECT * FROM rooms WHERE code = ?")
        .bind(code)
        .first<RoomRow>();

      if (!room || room.expires_at <= now) {
        return errorJson("Wormhole code expired or not found", 404);
      }

      // GET /api/rooms/:code (receiver inspects room & grabs offer SDP + ICE servers)
      if (sub === "" && request.method === "GET") {
        const ice = await resolveIceServers(env);
        let files: unknown[] = [];
        try {
          files = JSON.parse(room.files_json);
        } catch {
          files = [];
        }
        return json({
          ok: true,
          code: room.code,
          senderName: room.sender_name,
          files,
          totalBytes: room.total_bytes,
          status: room.status,
          offerSdp: room.offer_sdp,
          expiresAt: room.expires_at,
          ...ice
        });
      }

      // DELETE /api/rooms/:code (host closes room immediately once tunnel opens or cancels)
      if (sub === "" && request.method === "DELETE") {
        const token = request.headers.get("X-Host-Token") || url.searchParams.get("token") || "";
        if (token !== room.host_token) {
          return errorJson("Unauthorized host token", 403);
        }
        await env.DB.batch([
          env.DB.prepare("DELETE FROM signals WHERE code = ?").bind(code),
          env.DB.prepare("DELETE FROM rooms WHERE code = ?").bind(code)
        ]);
        return json({ ok: true, deleted: true });
      }

      // POST /api/rooms/:code/answer (receiver posts WebRTC SDP answer)
      if (sub === "answer" && request.method === "POST") {
        let body: Record<string, unknown>;
        try {
          body = (await request.json()) as Record<string, unknown>;
        } catch {
          return errorJson("Invalid JSON body", 400);
        }
        const answerSdp = typeof body.answerSdp === "string" ? body.answerSdp : "";
        if (!answerSdp || answerSdp.length > MAX_SDP_BYTES) {
          return errorJson("Invalid or oversized answer SDP", 400);
        }
        if (room.answer_sdp) {
          return errorJson("This Wormhole code already has a connected receiver", 409);
        }
        await env.DB.prepare("UPDATE rooms SET answer_sdp = ?, status = 'connecting' WHERE code = ?")
          .bind(answerSdp, code)
          .run();
        return json({ ok: true, status: "connecting" });
      }

      // POST /api/rooms/:code/signals (trickle ICE candidates)
      if (sub === "signals" && request.method === "POST") {
        let body: Record<string, unknown>;
        try {
          body = (await request.json()) as Record<string, unknown>;
        } catch {
          return errorJson("Invalid JSON body", 400);
        }
        const role = body.role === "sender" ? "sender" : body.role === "receiver" ? "receiver" : "";
        if (!role) return errorJson("role must be 'sender' or 'receiver'", 400);
        if (role === "sender") {
          const token = request.headers.get("X-Host-Token") || String(body.hostToken ?? "");
          if (token !== room.host_token) {
            return errorJson("Unauthorized host token", 403);
          }
        }
        const type = String(body.type ?? "candidate").slice(0, 32);
        const payloadStr = typeof body.payload === "string" ? body.payload : JSON.stringify(body.payload ?? {});
        if (payloadStr.length > MAX_SIGNAL_BYTES) {
          return errorJson("Signal payload too large", 400);
        }

        const countRow = await env.DB.prepare("SELECT COUNT(*) as c FROM signals WHERE code = ?")
          .bind(code)
          .first<{ c: number }>();
        if ((countRow?.c ?? 0) >= MAX_SIGNALS_PER_ROOM) {
          return errorJson("Signal queue limit reached", 429);
        }

        const inserted = await env.DB.prepare(
          "INSERT INTO signals (code, sender_role, type, payload, created_at) VALUES (?, ?, ?, ?, ?)"
        )
          .bind(code, role, type, payloadStr, now)
          .run();
        return json({ ok: true, id: inserted.meta.last_row_id ?? 0 });
      }

      // GET /api/rooms/:code/signals?role=sender|receiver&after=<id>
      if (sub === "signals" && request.method === "GET") {
        const role = url.searchParams.get("role") === "sender" ? "sender" : "receiver";
        const after = Math.max(0, Number(url.searchParams.get("after") ?? 0) || 0);
        if (role === "sender") {
          const token = request.headers.get("X-Host-Token") || url.searchParams.get("token") || "";
          if (token !== room.host_token) {
            return errorJson("Unauthorized host token", 403);
          }
        }
        const rows = await env.DB.prepare(
          "SELECT id, sender_role, type, payload, created_at FROM signals WHERE code = ? AND id > ? AND sender_role != ? ORDER BY id ASC LIMIT 50"
        )
          .bind(code, after, role)
          .all<SignalRow>();

        return json({
          ok: true,
          status: room.status,
          answerSdp: role === "sender" ? room.answer_sdp : undefined,
          signals: (rows.results ?? []).map((r) => ({
            id: r.id,
            type: r.type,
            payload: r.payload
          }))
        });
      }

      return errorJson("Method not allowed", 405);
    }

    // Serve cross-platform dark-obsidian Web Wormhole Receiver on `/` and `/:6-digit-code`
    const pageCode = path.length === 7 && CODE_RE.test(path.slice(1)) ? path.slice(1) : "";
    if (request.method === "GET" && (path === "/" || pageCode)) {
      return new Response(renderWebReceiverHtml(pageCode), {
        status: 200,
        headers: {
          "Content-Type": "text/html; charset=utf-8",
          "Cache-Control": "no-store",
          "X-Content-Type-Options": "nosniff"
        }
      });
    }

    return errorJson("Not found", 404);
  },

  async scheduled(_controller: ScheduledController, env: Env): Promise<void> {
    await cleanupExpired(env.DB);
  }
};

function renderWebReceiverHtml(initialCode: string): string {
  const safeCode = CODE_RE.test(initialCode) ? initialCode : "";
  return `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover" />
<title>Sensei Share — Live P2P Wormhole</title>
<style>
  :root {
    --bg: #070709;
    --card: #0e0e12;
    --surface: #16161c;
    --border: rgba(255,255,255,0.11);
    --border-hi: rgba(255,255,255,0.22);
    --text: #f2f2f5;
    --muted: #a1a1aa;
    --dim: #71717a;
    --ok: #34d399;
    --err: #fb7185;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  html, body {
    min-height: 100%;
    background: radial-gradient(circle at 50% 0%, #1a1a22 0%, #070709 55%);
    color: var(--text);
    font-family: -apple-system, BlinkMacSystemFont, "Inter", "Segoe UI", Roboto, sans-serif;
    -webkit-font-smoothing: antialiased;
  }
  body {
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 20px;
  }
  .wrap { width: 100%; max-width: 440px; }
  .brand {
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 10px;
    margin-bottom: 18px;
  }
  .mark {
    width: 34px; height: 34px; border-radius: 10px;
    background: linear-gradient(145deg, #23232c, #0c0c10);
    border: 1px solid var(--border-hi);
    display: grid; place-items: center;
    font-weight: 800; font-size: 16px; letter-spacing: 0.04em;
  }
  .brand-text { font-size: 14px; font-weight: 650; letter-spacing: 0.16em; text-transform: uppercase; color: var(--text); }
  .card {
    background: var(--card);
    border: 1px solid var(--border-hi);
    border-radius: 28px;
    padding: 24px;
    box-shadow: 0 24px 64px rgba(0,0,0,0.65);
  }
  .pill {
    display: inline-flex; align-items: center; gap: 7px;
    font-size: 10px; font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
    letter-spacing: 0.14em; text-transform: uppercase;
    color: var(--muted);
    background: var(--surface); border: 1px solid var(--border);
    padding: 5px 11px; border-radius: 999px;
    margin-bottom: 14px;
  }
  .dot { width: 6px; height: 6px; border-radius: 50%; background: var(--ok); }
  h1 { font-size: 22px; font-weight: 700; margin-bottom: 6px; letter-spacing: -0.02em; }
  .sub { font-size: 13px; color: var(--muted); line-height: 1.5; margin-bottom: 18px; }
  .row { display: flex; gap: 10px; }
  input.code {
    flex: 1;
    height: 54px;
    border-radius: 16px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
    font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
    font-size: 22px;
    font-weight: 700;
    letter-spacing: 0.24em;
    text-align: center;
    outline: none;
  }
  input.code:focus { border-color: var(--border-hi); }
  button {
    height: 54px;
    padding: 0 22px;
    border: none;
    border-radius: 16px;
    background: var(--text);
    color: #070709;
    font-size: 12px;
    font-weight: 700;
    letter-spacing: 0.12em;
    text-transform: uppercase;
    cursor: pointer;
    transition: transform 0.12s ease, opacity 0.12s ease;
  }
  button:active { transform: scale(0.97); }
  button:disabled { opacity: 0.45; cursor: not-allowed; }
  button.secondary {
    background: var(--surface); color: var(--text);
    border: 1px solid var(--border-hi);
    width: 100%; height: 48px; margin-top: 10px;
  }
  button.full { width: 100%; margin-top: 14px; }
  .files {
    margin-top: 14px;
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 18px;
    padding: 12px;
    max-height: 220px;
    overflow-y: auto;
  }
  .file {
    display: flex; align-items: center; justify-content: space-between;
    gap: 10px; padding: 8px 6px;
    border-bottom: 1px solid rgba(255,255,255,0.06);
  }
  .file:last-child { border-bottom: none; }
  .fname { font-size: 13px; color: var(--text); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .fsize { font-size: 11px; color: var(--dim); font-family: ui-monospace, monospace; white-space: nowrap; }
  .ring-wrap { display: grid; place-items: center; margin: 18px 0 12px; position: relative; }
  .ring-label {
    position: absolute; text-align: center;
    font-family: ui-monospace, monospace;
  }
  .pct { font-size: 30px; font-weight: 700; }
  .spd { font-size: 11px; color: var(--muted); margin-top: 2px; }
  .status {
    margin-top: 12px;
    font-size: 12px;
    color: var(--muted);
    text-align: center;
    line-height: 1.45;
  }
  .status.ok { color: var(--ok); }
  .status.err { color: var(--err); }
  .warn {
    margin-top: 10px;
    padding: 9px 12px;
    border-radius: 12px;
    border: 1px solid rgba(251,191,36,0.28);
    background: rgba(251,191,36,0.08);
    color: #fde68a;
    font-size: 11.5px;
    line-height: 1.4;
  }
  .foot {
    margin-top: 14px; text-align: center;
    font-size: 11px; color: var(--dim);
  }
  .hidden { display: none !important; }
</style>
</head>
<body>
<div class="wrap">
  <div class="brand">
    <div class="mark">S</div>
    <div class="brand-text">Sensei Share</div>
  </div>
  <div class="card">
    <div class="pill"><span class="dot"></span><span>Direct P2P Wormhole • E2EE</span></div>
    <h1>Receive live files</h1>
    <p class="sub">Files stream straight from the sender’s phone to your device over WebRTC — zero cloud storage.</p>

    <div id="lookupView">
      <div class="row">
        <input id="codeInput" class="code" maxlength="7" inputmode="numeric" placeholder="000000" value="${safeCode}" />
        <button id="findBtn">Find</button>
      </div>
    </div>

    <div id="previewView" class="hidden">
      <div id="senderLine" class="sub" style="margin-bottom:8px;"></div>
      <div id="fileList" class="files"></div>
      <div id="bigWarn" class="warn hidden"></div>
      <button id="acceptBtn" class="full">Connect & Receive</button>
      <button id="backBtn" class="secondary">Change Code</button>
    </div>

    <div id="transferView" class="hidden">
      <div class="ring-wrap">
        <svg width="164" height="164" viewBox="0 0 164 164">
          <circle cx="82" cy="82" r="68" fill="none" stroke="#1e1e26" stroke-width="10" />
          <circle id="ringArc" cx="82" cy="82" r="68" fill="none" stroke="#f2f2f5" stroke-width="10"
            stroke-linecap="round" transform="rotate(-90 82 82)"
            stroke-dasharray="427.26" stroke-dashoffset="427.26" />
        </svg>
        <div class="ring-label">
          <div id="pctText" class="pct">0%</div>
          <div id="spdText" class="spd">WAIT</div>
        </div>
      </div>
      <div id="activeFile" class="fname" style="text-align:center;font-weight:600;"></div>
      <div id="byteLine" class="status"></div>
      <button id="cancelBtn" class="secondary">Cancel</button>
    </div>

    <div id="statusMsg" class="status"></div>
  </div>
  <div class="foot">Zero server storage • Direct encrypted WebRTC DataChannel</div>
</div>

<script>
(() => {
  const CHUNK_CRC_TABLE = (() => {
    const t = new Uint32Array(256);
    for (let i = 0; i < 256; i++) {
      let c = i;
      for (let k = 0; k < 8; k++) c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1);
      t[i] = c >>> 0;
    }
    return t;
  })();

  function crcUpdate(crc, u8) {
    let c = crc ^ 0xffffffff;
    for (let i = 0; i < u8.length; i++) {
      c = CHUNK_CRC_TABLE[(c ^ u8[i]) & 0xff] ^ (c >>> 8);
    }
    return (c ^ 0xffffffff) >>> 0;
  }

  function fmtBytes(b) {
    if (b < 1024) return b + " B";
    if (b < 1048576) return (b / 1024).toFixed(1) + " KB";
    if (b < 1073741824) return (b / 1048576).toFixed(1) + " MB";
    return (b / 1073741824).toFixed(2) + " GB";
  }

  function fmtSpeed(bps) {
    if (bps <= 0) return "0 KB/s";
    const mb = bps / 1048576;
    return mb >= 1 ? mb.toFixed(1) + " MB/s" : (bps / 1024).toFixed(0) + " KB/s";
  }

  const $ = (id) => document.getElementById(id);
  const codeInput = $("codeInput");
  const findBtn = $("findBtn");
  const lookupView = $("lookupView");
  const previewView = $("previewView");
  const transferView = $("transferView");
  const senderLine = $("senderLine");
  const fileList = $("fileList");
  const bigWarn = $("bigWarn");
  const acceptBtn = $("acceptBtn");
  const backBtn = $("backBtn");
  const cancelBtn = $("cancelBtn");
  const ringArc = $("ringArc");
  const pctText = $("pctText");
  const spdText = $("spdText");
  const activeFile = $("activeFile");
  const byteLine = $("byteLine");
  const statusMsg = $("statusMsg");
  const CIRC = 2 * Math.PI * 68;

  let currentRoom = null;
  let pc = null;
  let dc = null;
  let pollTimer = null;
  let lastSignalId = 0;
  let cancelled = false;

  // Streaming / blob receive state
  let expectedTotal = 0;
  let receivedTotal = 0;
  let curFile = null;
  let curParts = [];
  let curWritable = null;
  let curCrc = 0;
  let curFileBytes = 0;
  let lastTick = 0;
  let lastBytes = 0;
  let smoothBps = 0;
  let completedCount = 0;

  function setStatus(msg, cls = "") {
    statusMsg.textContent = msg;
    statusMsg.className = "status " + cls;
  }

  function showOnly(view) {
    lookupView.classList.add("hidden");
    previewView.classList.add("hidden");
    transferView.classList.add("hidden");
    view.classList.remove("hidden");
  }

  function cleanCode() {
    return codeInput.value.replace(/\\D/g, "").slice(0, 6);
  }

  function cleanup() {
    if (pollTimer) { clearInterval(pollTimer); pollTimer = null; }
    if (dc) { try { dc.close(); } catch {} dc = null; }
    if (pc) { try { pc.close(); } catch {} pc = null; }
  }

  function updateProgress(force) {
    const now = performance.now();
    const dt = (now - lastTick) / 1000;
    if (force || dt >= 0.16) {
      if (dt > 0.05) {
        const bps = Math.max(0, (receivedTotal - lastBytes) / dt);
        smoothBps = smoothBps > 0 ? smoothBps * 0.65 + bps * 0.35 : bps;
        lastTick = now;
        lastBytes = receivedTotal;
      }
      const frac = expectedTotal > 0 ? Math.min(1, receivedTotal / expectedTotal) : 0;
      ringArc.style.strokeDashoffset = String(CIRC * (1 - frac));
      pctText.textContent = Math.round(frac * 100) + "%";
      spdText.textContent = fmtSpeed(smoothBps);
      byteLine.textContent = fmtBytes(receivedTotal) + " / " + fmtBytes(expectedTotal);
    }
  }

  async function lookupRoom() {
    const code = cleanCode();
    if (code.length !== 6) {
      setStatus("Enter a valid 6-digit code.", "err");
      return;
    }
    findBtn.disabled = true;
    setStatus("Looking up Wormhole " + code + "…");
    try {
      const resp = await fetch("/api/rooms/" + code, { cache: "no-store" });
      const data = await resp.json();
      if (!resp.ok || !data.ok) {
        setStatus(data.error || "Code expired or not found.", "err");
        return;
      }
      currentRoom = data;
      expectedTotal = data.totalBytes || 0;
      senderLine.textContent = "From " + data.senderName + " • " + data.files.length + " file(s) • " + fmtBytes(expectedTotal);
      fileList.textContent = "";
      for (const f of data.files) {
        const row = document.createElement("div");
        row.className = "file";
        const nm = document.createElement("div");
        nm.className = "fname";
        nm.textContent = f.name;
        const sz = document.createElement("div");
        sz.className = "fsize";
        sz.textContent = fmtBytes(f.sizeBytes || 0);
        row.appendChild(nm);
        row.appendChild(sz);
        fileList.appendChild(row);
      }
      if (expectedTotal > 500 * 1024 * 1024 && !("showDirectoryPicker" in window)) {
        bigWarn.textContent = "Large transfer detected. Mobile browsers buffer downloads in RAM; for files over 500 MB use the Sensei Share Android app or desktop Chrome/Edge.";
        bigWarn.classList.remove("hidden");
      } else {
        bigWarn.classList.add("hidden");
      }
      setStatus(data.turnEnabled ? "Ready • TURN relay fallback available" : "Ready • Direct STUN peer-to-peer");
      showOnly(previewView);
    } catch {
      setStatus("Network error. Check your internet connection.", "err");
    } finally {
      findBtn.disabled = false;
    }
  }

  let dirHandle = null;
  let recvChain = Promise.resolve();

  function enqueueRecv(fn) {
    recvChain = recvChain.then(fn).catch((err) => {
      if (!cancelled) setStatus("Save error: " + (err?.message || err), "err");
    });
  }

  async function finalizeFile(expectedCrc) {
    if (!curFile) return;
    const f = curFile;
    curFile = null;
    const matched = expectedCrc == null || curCrc === (expectedCrc >>> 0);
    if (curWritable) {
      await curWritable.close();
      curWritable = null;
    } else {
      const blob = new Blob(curParts, { type: f.mime || "application/octet-stream" });
      curParts = [];
      const a = document.createElement("a");
      const objUrl = URL.createObjectURL(blob);
      a.href = objUrl;
      a.download = f.name || "download";
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(objUrl), 60000);
    }
    completedCount++;
    if (!matched) {
      setStatus("Warning: checksum mismatch on " + f.name, "err");
    }
  }

  async function startReceive() {
    if (!currentRoom) return;
    cancelled = false;
    completedCount = 0;
    receivedTotal = 0;
    lastSignalId = 0;
    lastTick = performance.now();
    lastBytes = 0;
    smoothBps = 0;
    ringArc.style.strokeDashoffset = String(CIRC);
    ringArc.setAttribute("stroke", "#f2f2f5");
    pctText.textContent = "•••";
    spdText.textContent = "LINKING";
    activeFile.textContent = "Opening encrypted tunnel…";
    byteLine.textContent = "Exchanging ICE candidates…";
    cancelBtn.textContent = "Cancel";
    showOnly(transferView);
    setStatus("");

    // Desktop Chromium optional direct-to-disk folder picker for huge files
    if ("showDirectoryPicker" in window && expectedTotal > 150 * 1024 * 1024) {
      try {
        dirHandle = await window.showDirectoryPicker({ mode: "readwrite" });
      } catch {
        dirHandle = null;
      }
    }

    try {
      pc = new RTCPeerConnection({ iceServers: currentRoom.iceServers || [] });
      pc.onicecandidate = async (ev) => {
        if (!ev.candidate || cancelled) return;
        try {
          await fetch("/api/rooms/" + currentRoom.code + "/signals", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
              role: "receiver",
              type: "candidate",
              payload: JSON.stringify({
                sdpMid: ev.candidate.sdpMid,
                sdpMLineIndex: ev.candidate.sdpMLineIndex,
                candidate: ev.candidate.candidate
              })
            })
          });
        } catch {}
      };
      pc.onconnectionstatechange = () => {
        if (!pc) return;
        if (pc.connectionState === "failed") {
          setStatus("Direct P2P failed (strict network NAT). Ask sender to enable TURN or share on Wi-Fi.", "err");
          cancelBtn.textContent = "Done";
          cleanup();
        }
      };
      pc.ondatachannel = (ev) => {
        dc = ev.channel;
        dc.binaryType = "arraybuffer";
        dc.onopen = () => {
          if (pollTimer) { clearInterval(pollTimer); pollTimer = null; }
          spdText.textContent = "READY";
          activeFile.textContent = "Connected! Accepting files…";
          dc.send(JSON.stringify({ t: "accept" }));
        };
        dc.onmessage = (msg) => {
          if (cancelled) return;
          if (typeof msg.data === "string") {
            let obj;
            try { obj = JSON.parse(msg.data); } catch { return; }
            if (obj.t === "manifest") {
              expectedTotal = obj.totalBytes || expectedTotal;
            } else if (obj.t === "file_start") {
              enqueueRecv(async () => {
                curFile = { name: obj.name || "file", size: obj.size || 0, mime: obj.mime || "application/octet-stream" };
                curFileBytes = 0;
                curCrc = 0;
                curParts = [];
                curWritable = null;
                activeFile.textContent = curFile.name;
                if (dirHandle) {
                  try {
                    const fh = await dirHandle.getFileHandle(curFile.name.replace(/[\\\\/:*?"<>|]/g, "_"), { create: true });
                    curWritable = await fh.createWritable();
                  } catch {
                    curWritable = null;
                  }
                }
              });
            } else if (obj.t === "file_end") {
              enqueueRecv(async () => {
                await finalizeFile(obj.crc32);
                updateProgress(true);
              });
            } else if (obj.t === "done") {
              enqueueRecv(async () => {
                ringArc.style.strokeDashoffset = "0";
                ringArc.setAttribute("stroke", "#34d399");
                pctText.textContent = "100%";
                spdText.textContent = "DONE";
                activeFile.textContent = completedCount + " file(s) saved!";
                setStatus("Encrypted P2P transfer complete • Zero cloud storage used", "ok");
                cancelBtn.textContent = "Done";
                cleanup();
              });
            } else if (obj.t === "cancel") {
              setStatus(obj.reason || "Sender cancelled transfer.", "err");
              cancelBtn.textContent = "Done";
              cleanup();
            }
          } else {
            const u8 = new Uint8Array(msg.data);
            enqueueRecv(async () => {
              curCrc = crcUpdate(curCrc, u8);
              curFileBytes += u8.byteLength;
              receivedTotal += u8.byteLength;
              if (curWritable) {
                await curWritable.write(u8);
              } else {
                curParts.push(u8);
              }
              updateProgress(false);
            });
          }
        };
      };

      await pc.setRemoteDescription({ type: "offer", sdp: currentRoom.offerSdp });
      const answer = await pc.createAnswer();
      await pc.setLocalDescription(answer);

      const ansResp = await fetch("/api/rooms/" + currentRoom.code + "/answer", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ answerSdp: answer.sdp })
      });
      if (!ansResp.ok) {
        const errData = await ansResp.json().catch(() => ({}));
        setStatus(errData.error || "Failed to join Wormhole room.", "err");
        cancelBtn.textContent = "Done";
        cleanup();
        return;
      }

      pollTimer = setInterval(async () => {
        if (cancelled || !currentRoom || !pc) return;
        try {
          const r = await fetch("/api/rooms/" + currentRoom.code + "/signals?role=receiver&after=" + lastSignalId, { cache: "no-store" });
          if (!r.ok) return;
          const d = await r.json();
          for (const s of (d.signals || [])) {
            lastSignalId = Math.max(lastSignalId, s.id);
            if (s.type === "candidate") {
              const c = JSON.parse(s.payload);
              await pc.addIceCandidate({
                sdpMid: c.sdpMid,
                sdpMLineIndex: c.sdpMLineIndex,
                candidate: c.candidate
              }).catch(() => {});
            }
          }
        } catch {}
      }, 950);
    } catch (err) {
      setStatus("WebRTC error: " + (err?.message || err), "err");
      cancelBtn.textContent = "Done";
      cleanup();
    }
  }

  findBtn.onclick = lookupRoom;
  codeInput.onkeydown = (e) => { if (e.key === "Enter") lookupRoom(); };
  acceptBtn.onclick = startReceive;
  backBtn.onclick = () => { currentRoom = null; setStatus(""); showOnly(lookupView); };
  cancelBtn.onclick = () => {
    cancelled = true;
    try { if (dc && dc.readyState === "open") dc.send(JSON.stringify({ t: "cancel", reason: "Receiver closed" })); } catch {}
    cleanup();
    showOnly(lookupView);
    setStatus("");
  };

  if (${safeCode ? "true" : "false"}) {
    lookupRoom();
  }
})();
</script>
</body>
</html>`;
}
