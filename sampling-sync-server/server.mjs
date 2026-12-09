// Sample-Notes Sync-Server (standalone, keine Abhaengigkeiten).
//
// Endpunkt: POST /api/sampling/sync
//   Request : Sync-Payload der App oder der Erweiterung:
//             { history, tombstones, ratings } (auch im Sync-Datei-Format
//             mit app/version/updatedAt). ratings: { songKey: { stars, at } }.
//   Response: zusammengefuehrter Stand, Sync-Datei-Format (pretty-printed)
//   Auth    : Header "X-Sample-Notes-Token: <TOKEN>" (env SAMPLE_NOTES_TOKEN)
//
// Merge-Regeln: identisch zu sync.js der Erweiterung (kommutativ, idempotent,
// Tombstones mit 180 Tagen TTL, Dopeness: neuere "at" gewinnt). Die
// ID-Bildungsformel fuer Altdaten (cyrb53) ist EINGEFROREN und darf nicht
// veraendert werden.
//
// Zustand: JSON-Datei unter DATA_DIR (Standard /data, als Volume einzubinden).
// Eine unlesbare Zustandsdatei wird NIEMALS ueberschrieben (wie die Sync-Datei
// der Erweiterung); der Endpunkt antwortet dann mit 500, bis jemand nachsieht.

import http from "node:http";
import { readFile, writeFile, rename } from "node:fs/promises";
import { createHash, timingSafeEqual } from "node:crypto";
import path from "node:path";

const PORT = Number(process.env.PORT || 8080);
const DATA_DIR = process.env.DATA_DIR || "/data";
const STATE_FILE = path.join(DATA_DIR, "state.json");
const TOKEN = process.env.SAMPLE_NOTES_TOKEN || "";
const MAX_BODY_BYTES = 64 * 1024 * 1024;
const TOMBSTONE_TTL_MS = 180 * 24 * 3600 * 1000;

/* =====================================================
   Merge-Logik: 1:1 aus sync.js der Erweiterung uebernommen.
   NICHT veraendern: Geraete mit anderen Formeln erzeugen
   doppelte IDs und damit doppelte Eintraege.
   ===================================================== */

function getSongKey(title) {
  return (title || "").trim().toLowerCase();
}

const ENTRY_STRING_FIELDS = [
  "title",
  "timestamp",
  "bpm",
  "musicKey",
  "speed",
  "tags",
  "notes",
  "related",
  "source",
  "url",
  "dateTime"
];

function hashString(str) {
  let h1 = 0xdeadbeef;
  let h2 = 0x41c6ce57;
  for (let i = 0; i < str.length; i++) {
    const ch = str.charCodeAt(i);
    h1 = Math.imul(h1 ^ ch, 2654435761);
    h2 = Math.imul(h2 ^ ch, 1597334677);
  }
  h1 = Math.imul(h1 ^ (h1 >>> 16), 2246822507) ^ Math.imul(h2 ^ (h2 >>> 13), 3266489909);
  h2 = Math.imul(h2 ^ (h2 >>> 16), 2246822507) ^ Math.imul(h1 ^ (h1 >>> 13), 3266489909);
  return (4294967296 * (2097151 & h2) + (h1 >>> 0)).toString(36);
}

function parseLegacyDateTime(str) {
  const m = /(\d{1,2})\.(\d{1,2})\.(\d{2,4})[,\s]+(\d{1,2}):(\d{2})/.exec(String(str || ""));
  if (!m) return 0;
  const year = Number(m[3]) < 100 ? 2000 + Number(m[3]) : Number(m[3]);
  const t = Date.UTC(year, Number(m[2]) - 1, Number(m[1]), Number(m[4]), Number(m[5]));
  return Number.isFinite(t) ? t : 0;
}

function legacyIdSignature(e) {
  return [e.timestamp, e.notes, e.bpm, e.tags, e.musicKey, e.related, e.speed]
    .map((x) => x || "")
    .join("\u0001");
}

function ensureEntryFields(key, e) {
  if (typeof e.id !== "string" || !e.id) {
    e.id = "l" + hashString(`${key}|${legacyIdSignature(e)}|${e.dateTime || ""}`);
  }
  const created = Number(e.createdAt);
  e.createdAt = Number.isFinite(created) && created > 0 ? created : parseLegacyDateTime(e.dateTime);
  const updated = Number(e.updatedAt);
  e.updatedAt = Number.isFinite(updated) && updated > 0 ? updated : e.createdAt;
  return e;
}

function canonicalEntry(e) {
  const out = {
    id: e.id,
    createdAt: e.createdAt,
    updatedAt: e.updatedAt,
    inObsidian: e.inObsidian === true
  };
  for (const f of ENTRY_STRING_FIELDS) out[f] = e[f] == null ? "" : String(e[f]);
  return out;
}

function sanitizeEntry(key, raw) {
  return canonicalEntry(ensureEntryFields(key, { ...raw }));
}

function normalizeData(obj) {
  if (!obj || typeof obj !== "object" || Array.isArray(obj)) throw new Error("Ungültiges Format");
  const rawHistory =
    obj.history && typeof obj.history === "object" && !Array.isArray(obj.history)
      ? obj.history
      : obj.app || obj.version || obj.tombstones
        ? {}
        : obj;

  const history = {};
  for (const [rawKey, list] of Object.entries(rawHistory)) {
    const key = getSongKey(rawKey);
    if (!key || !Array.isArray(list)) continue;
    const entries = list
      .filter((e) => e && typeof e === "object")
      .map((e) => sanitizeEntry(key, e));
    if (entries.length) history[key] = (history[key] || []).concat(entries);
  }

  const tombstones = {};
  if (obj.tombstones && typeof obj.tombstones === "object") {
    for (const [id, ts] of Object.entries(obj.tombstones)) {
      const t = Number(ts);
      if (id && Number.isFinite(t) && t > 0) tombstones[id] = t;
    }
  }

  /* Dopeness-Bewertungen: 1..5 Sterne je Song, "at" = Zeitpunkt */
  const ratings = {};
  if (obj.ratings && typeof obj.ratings === "object") {
    for (const [key, r] of Object.entries(obj.ratings)) {
      const songKey = getSongKey(key);
      const stars = Math.round(Number(r?.stars));
      const at = Number(r?.at);
      if (songKey && Number.isInteger(stars) && stars >= 1 && stars <= 5 && Number.isFinite(at) && at > 0) {
        ratings[songKey] = { stars, at };
      }
    }
  }
  return { history, tombstones, ratings };
}

function mergeData(a, b, now = Date.now()) {
  const tombstones = {};
  for (const src of [a?.tombstones, b?.tombstones]) {
    for (const [id, ts] of Object.entries(src || {})) {
      const t = Number(ts) || 0;
      if (t > (tombstones[id] || 0)) tombstones[id] = t;
    }
  }

  const history = {};
  const keys = new Set([...Object.keys(a?.history || {}), ...Object.keys(b?.history || {})]);
  for (const key of [...keys].sort()) {
    const byId = new Map();
    for (const src of [a?.history?.[key], b?.history?.[key]]) {
      for (const raw of Array.isArray(src) ? src : []) {
        if (!raw || typeof raw !== "object") continue;
        const e = canonicalEntry(ensureEntryFields(key, { ...raw }));
        if (tombstones[e.id]) continue; // gelöscht
        const old = byId.get(e.id);
        if (!old) {
          byId.set(e.id, e);
        } else {
          const newer = e.updatedAt > old.updatedAt ? e : old;
          byId.set(e.id, {
            ...newer,
            inObsidian: old.inObsidian || e.inObsidian, // wurde einmal gesendet, bleibt gesendet
            updatedAt: Math.max(old.updatedAt, e.updatedAt)
          });
        }
      }
    }
    const list = [...byId.values()]
      .sort((x, y) => y.createdAt - x.createdAt || (x.id < y.id ? -1 : x.id > y.id ? 1 : 0));
    if (list.length) history[key] = list;
  }

  const pruned = {};
  for (const id of Object.keys(tombstones).sort()) {
    if (now - tombstones[id] <= TOMBSTONE_TTL_MS) pruned[id] = tombstones[id];
  }

  /* Dopeness: je Song die neuere Bewertung gewinnt ("at"); fehlende Seiten bleiben unberuehrt */
  const ratingsMerged = {};
  for (const src of [a?.ratings, b?.ratings]) {
    if (!src || typeof src !== "object") continue;
    for (const [key, r] of Object.entries(src)) {
      const stars = Math.round(Number(r?.stars));
      const at = Number(r?.at);
      if (!Number.isInteger(stars) || stars < 1 || stars > 5 || !Number.isFinite(at) || at <= 0) continue;
      const old = ratingsMerged[key];
      if (!old || at > old.at) ratingsMerged[key] = { stars, at };
    }
  }
  const ratings = {}; // sortiert, damit das Ergebnis unabhaengig von der Argumentreihenfolge ist
  for (const key of Object.keys(ratingsMerged).sort()) ratings[key] = ratingsMerged[key];
  return { history, tombstones: pruned, ratings };
}

function countEntries(history) {
  let n = 0;
  for (const list of Object.values(history)) if (Array.isArray(list)) n += list.length;
  return n;
}

/* =====================================================
   Server
   ===================================================== */

let state = null; // { history, tombstones, ratings } oder null, solange unlesbar
let stateBroken = "";

async function loadState() {
  let text;
  try {
    text = await readFile(STATE_FILE, "utf8");
  } catch (err) {
    if (err.code === "ENOENT") {
      state = { history: {}, tombstones: {}, ratings: {} };
      console.log("Sync-Server: keine Zustandsdatei, starte leer (" + STATE_FILE + ")");
      return;
    }
    throw err;
  }
  try {
    state = normalizeData(JSON.parse(text));
  } catch (err) {
    state = null;
    stateBroken = String(err && err.message ? err.message : err);
    console.error("Sync-Server: Zustandsdatei unlesbar, wird NICHT ueberschrieben:", STATE_FILE, stateBroken);
  }
}

async function saveState(data = null) {
  const d = data ?? state;
  const tmp = STATE_FILE + ".tmp";
  await writeFile(tmp, JSON.stringify({ history: d.history, tombstones: d.tombstones, ratings: d.ratings }), "utf8");
  await rename(tmp, STATE_FILE);
}

// Abgleiche laufen nacheinander, wie syncChain in popup.js: kein paralleles
// Read-Modify-Write auf der Zustandsdatei.
let queue = Promise.resolve();
function enqueue(job) {
  const run = queue.then(job);
  queue = run.then(() => {}, () => {});
  return run;
}

const sha256 = (s) => createHash("sha256").update(s, "utf8").digest();
function tokenOk(given) {
  return !!TOKEN && !!given && timingSafeEqual(sha256(given), sha256(TOKEN));
}

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "POST, GET, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, X-Sample-Notes-Token"
};

function sendJson(res, status, obj) {
  const body = JSON.stringify(obj);
  res.writeHead(status, { "Content-Type": "application/json; charset=utf-8", ...CORS_HEADERS });
  res.end(body);
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on("data", (c) => {
      size += c.length;
      if (size > MAX_BODY_BYTES) {
        reject(Object.assign(new Error("Anfrage zu groß"), { statusCode: 413 }));
        req.destroy();
        return;
      }
      chunks.push(c);
    });
    req.on("end", () => resolve(Buffer.concat(chunks).toString("utf8")));
    req.on("error", reject);
  });
}

async function handleSync(req, res) {
  const given = req.headers["x-sample-notes-token"];
  if (!tokenOk(typeof given === "string" ? given : "")) {
    sendJson(res, 401, { error: "Token fehlt oder stimmt nicht" });
    return;
  }
  if (state === null) {
    sendJson(res, 500, {
      error: "Zustandsdatei auf dem Server unlesbar – wird nicht überschrieben, bitte prüfen",
      detail: stateBroken
    });
    return;
  }
  const text = await readBody(req);
  let incoming;
  try {
    incoming = normalizeData(text.trim() ? JSON.parse(text) : null);
  } catch (err) {
    sendJson(res, 400, { error: "Ungültiges JSON", detail: String(err && err.message ? err.message : err).slice(0, 120) });
    return;
  }
  const merged = mergeData(state, incoming);
  await saveState(merged); // zuerst sichern, dann uebernehmen: sonst ging beim Neustart der letzte Sync verloren
  state = merged;
  sendJson(res, 200, {
    app: "sample-notes",
    version: 2,
    updatedAt: new Date().toISOString(),
    history: merged.history,
    tombstones: merged.tombstones,
    ratings: merged.ratings
  });
}

const server = http.createServer((req, res) => {
  const url = new URL(req.url, "http://localhost");
  const p = req.method === "OPTIONS" || req.method === "POST" || req.method === "GET";
  if (!p) {
    sendJson(res, 405, { error: "Methode nicht erlaubt" });
    return;
  }
  if (req.method === "OPTIONS") {
    res.writeHead(204, CORS_HEADERS);
    res.end();
    return;
  }
  if (req.method === "GET" && (url.pathname === "/health" || url.pathname === "/")) {
    sendJson(res, 200, {
      ok: state !== null,
      songs: state ? Object.keys(state.history).length : -1,
      entries: state ? countEntries(state.history) : -1,
      broken: stateBroken || null
    });
    return;
  }
  if (req.method === "POST" && url.pathname === "/api/sampling/sync") {
    enqueue(() => handleSync(req, res)).catch((err) => {
      const statusCode = err && err.statusCode ? err.statusCode : 500;
      if (!res.headersSent) sendJson(res, statusCode, { error: "Sync fehlgeschlagen", detail: String(err && err.message ? err.message : err).slice(0, 200) });
      else res.destroy();
      console.error("Sync-Server:", err);
    });
    return;
  }
  sendJson(res, 404, { error: "Unbekannter Pfad" });
});

await loadState();
server.listen(PORT, () => {
  console.log(`Sync-Server bereit auf Port ${PORT}, Zustand: ${STATE_FILE}`);
});
