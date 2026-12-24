import { MOJANG_PLAYER_KEYS } from "./mojang-keys.mjs";

const CHALLENGE_TTL = 60_000;
const SESSION_TTL = 45_000;
const ROOM = /^[a-f0-9]{64}$/;
const ID = /^[a-f0-9]{32}$/;
const SECRET = /^[a-f0-9]{64}$/;
const PLAYER_NAME = /^[A-Za-z0-9_]{3,16}$/;
const ROUTES = new Set(["/v1/challenge", "/v1/announce", "/v1/cosmetics", "/v1/peers", "/v1/leave", "/v1/watch"]);
const WATCH_MS = 20_000;
const COSMETIC_IDS = new Set(["vyron_winter_cape"]);
function stamp(value) {
  const text = JSON.stringify(value);
  let a = 2166136261, b = 5381;
  for (let i = 0; i < text.length; i++) {
    a = Math.imul(a ^ text.charCodeAt(i), 16777619);
    b = Math.imul(b, 33) ^ text.charCodeAt(i);
  }
  return (a >>> 0).toString(16) + "-" + (b >>> 0).toString(16);
}

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status, headers: { "content-type": "application/json", "cache-control": "no-store" }
  });
}
function randomHex(bytes) {
  return Array.from(crypto.getRandomValues(new Uint8Array(bytes)),
    x => x.toString(16).padStart(2, "0")).join("");
}
function base64(value, max) {
  if (typeof value !== "string" || value.length > max || !/^[A-Za-z0-9+/]+={0,2}$/.test(value)) throw new Error("base64");
  return Uint8Array.from(atob(value), c => c.charCodeAt(0));
}
function certificatePayload(id, expires, key) {
  const bytes = new Uint8Array(24 + key.length);
  for (let i = 0; i < 16; i++) bytes[i] = parseInt(id.slice(i * 2, i * 2 + 2), 16);
  new DataView(bytes.buffer).setBigUint64(16, BigInt(expires), false);
  bytes.set(key, 24);
  return bytes;
}
function proofPayload(challenge, id, room) {
  return new TextEncoder().encode(`vyron-presence-v1\n${challenge}\n${id}\n${room}`);
}
function cosmetics(value) {
  if (!Array.isArray(value) || value.length > 16) return [];
  return [...new Set(value.filter(item => typeof item === "string" && COSMETIC_IDS.has(item)))];
}
function playerName(value) {
  return typeof value === "string" && PLAYER_NAME.test(value) ? value.toLowerCase() : "";
}
const rsa = { name: "RSASSA-PKCS1-v1_5" };
function importPlayerKeys(keys) {
  return Promise.all(keys.map(k => crypto.subtle.importKey(
    "spki", base64(k, 4096), { ...rsa, hash: "SHA-1" }, false, ["verify"])));
}
let healthKeys;
async function readBody(request) {
  const length = Number(request.headers.get("content-length") || 0);
  if (length > 16_384 || !request.body) throw new Error("body");
  const reader = request.body.getReader();
  const chunks = [];
  let size = 0;
  for (;;) {
    const { value, done } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > 16_384) { await reader.cancel(); throw new Error("body"); }
    chunks.push(value);
  }
  const data = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) { data.set(chunk, offset); offset += chunk.length; }
  return JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(data));
}

// Leases are restored from durable storage after an object restart.
export class PresenceHub {
  constructor(ctx, env, options = {}) {
    this.storage = ctx?.storage;
    this.now = options.now || Date.now;
    this.trustedKeys = options.trustedKeys || MOJANG_PLAYER_KEYS;
    this.importedKeys = null;
    this.challenges = new Map();
    this.sessions = new Map();
    this.byId = new Map();
    this.byName = new Map();
    this.rates = new Map();
    this.watches = new Map();
    this.watchTargets = new Map();
    this.nextPrune = 0;
    // Durable Objects may be evicted between polls. Restore leases and challenges
    // before accepting requests so an active player keeps the same token.
    this.ready = this.storage ? ctx.blockConcurrencyWhile(async () => {
      const stored = await this.storage.list({ prefix: "presence:" });
      const now = this.now();
      for (const [key, value] of stored) {
        if (value.expires <= now) { await this.storage.delete(key); continue; }
        const id = key.slice(key.indexOf(":", 9) + 1);
        if (key.startsWith("presence:challenge:")) this.challenges.set(id, value);
        if (key.startsWith("presence:session:")) {
          value.cosmetics = cosmetics(value.cosmetics);
          this.sessions.set(id, value); this.byId.set(value.id, id);
          if (value.name) {
            let tokens = this.byName.get(value.name);
            if (!tokens) this.byName.set(value.name, tokens = new Set());
            tokens.add(id);
          }
        }
      }
    }) : Promise.resolve();
  }
  async persist() {
    if (!this.storage) return;
    const current = new Map();
    for (const [id, value] of this.challenges) current.set("presence:challenge:" + id, JSON.stringify(value));
    for (const [id, value] of this.sessions) current.set("presence:session:" + id, JSON.stringify(value));
    const old = this.saved || new Map();
    for (const key of old.keys()) if (!current.has(key)) await this.storage.delete(key);
    for (const [key, value] of current) if (old.get(key) !== value) await this.storage.put(key, JSON.parse(value));
    this.saved = current;
  }
  prune(now) {
    if (now < this.nextPrune) return;
    this.nextPrune = now + 5_000;
    for (const [key, value] of this.challenges) if (value.expires <= now) this.challenges.delete(key);
    for (const [key, value] of this.sessions) if (value.expires <= now) this.removeSession(key);
    for (const [key, value] of this.rates) if (value.until <= now) this.rates.delete(key);
  }
  removeSession(token) {
    const session = this.sessions.get(token);
    this.finishWatch(token, 401);
    if (session && this.byId.get(session.id) === token) this.byId.delete(session.id);
    if (session && session.name) {
      const tokens = this.byName.get(session.name);
      if (tokens) {
        tokens.delete(token);
        if (!tokens.size) this.byName.delete(session.name);
      }
    }
    this.sessions.delete(token);
    if (session) this.notify(session);
  }
  async verifyCertificate(body, challenge, now) {
    try {
      if (!Number.isSafeInteger(body.expires) || body.expires <= now) return false;
      const key = base64(body.publicKey, 2048);
      const signature = base64(body.signature, 1024);
      const proof = base64(body.proof, 1024);
      if (key.length < 100 || key.length > 1024 || signature.length < 128 || proof.length < 128) return false;
      if (!this.importedKeys) this.importedKeys = importPlayerKeys(this.trustedKeys);
      const keys = await this.importedKeys;
      const payload = certificatePayload(challenge.id, body.expires, key);
      let verified = false;
      for (const trusted of keys) {
        if (await crypto.subtle.verify(rsa, trusted, signature, payload)) { verified = true; break; }
      }
      if (!verified) return false;
      const playerKey = await crypto.subtle.importKey("spki", key, { ...rsa, hash: "SHA-256" }, false, ["verify"]);
      return await crypto.subtle.verify(rsa, playerKey, proof, proofPayload(challenge.nonce, challenge.id, challenge.room));
    } catch { return false; }
  }
  async fetch(request) {
    // Serialize mutations and persistence across asynchronous request handlers.
    const operation = (this.tail || Promise.resolve()).then(() => this.process(request));
    this.tail = operation.catch(() => {});
    const result = await operation;
    if (result && result.pending) {
      const reply = await result.pending;
      return json(reply.body, reply.status);
    }
    return result;
  }
  snapshot(session, ids, names, now) {
    const candidates = new Set();
    for (const id of ids) { const token = this.byId.get(id); if (token) candidates.add(token); }
    for (const name of names) {
      const tokens = this.byName.get(name.toLowerCase());
      if (tokens) for (const token of tokens) candidates.add(token);
    }
    const peers = new Set(), peerNames = new Set(), cosmetics = {}, cosmeticsByName = {};
    for (const token of candidates) {
      const other = this.sessions.get(token);
      const reciprocal = other && ((other.visibleIds || []).includes(session.id)
        || (session.name && (other.visibleNames || []).includes(session.name)));
      if (!other || other.expires <= now || (other.room !== session.room && !reciprocal)) continue;
      peers.add(other.id);
      if (other.name) peerNames.add(other.name);
      if (other.cosmetics.length) {
        cosmetics[other.id] = other.cosmetics;
        if (other.name) cosmeticsByName[other.name] = other.cosmetics;
      }
    }
    return { ids: [...peers], names: [...peerNames], cosmetics, cosmeticsByName };
  }
  finishWatch(token, status = 409) {
    const watch = this.watches.get(token);
    if (!watch) return;
    this.watches.delete(token);
    clearTimeout(watch.timer);
    for (const key of watch.keys) {
      const set = this.watchTargets.get(key);
      if (set) { set.delete(token); if (!set.size) this.watchTargets.delete(key); }
    }
    const session = this.sessions.get(token);
    if (status === 200 && session && session.expires > this.now()) {
      const body = this.snapshot(session, watch.ids, watch.names, this.now());
      watch.resolve({ status: 200, body: { ...body, stamp: stamp(body) } });
    } else watch.resolve({ status, body: { error: status === 401 ? "unauthorized" : "retry" } });
  }
  notify(changed) {
    const tokens = new Set();
    for (const key of ["i:" + changed.id, "n:" + changed.name]) {
      const set = this.watchTargets.get(key);
      if (set) for (const token of set) tokens.add(token);
    }
    for (const token of tokens) {
      const watch = this.watches.get(token), session = this.sessions.get(token);
      if (!watch || !session) continue;
      const body = this.snapshot(session, watch.ids, watch.names, this.now());
      if (stamp(body) !== watch.stamp) this.finishWatch(token, 200);
    }
  }
  beginWatch(token, session, ids, names, known) {
    this.finishWatch(token);
    const body = this.snapshot(session, ids, names, this.now());
    const current = stamp(body);
    if (known !== current) return json({ ...body, stamp: current });
    const keys = [...new Set([...ids.map(id => "i:" + id), ...names.map(name => "n:" + name)])];
    let resolve;
    const pending = new Promise(r => { resolve = r; });
    const watch = { ids, names, stamp: current, keys, resolve, timer: null };
    this.watches.set(token, watch);
    for (const key of keys) {
      let set = this.watchTargets.get(key);
      if (!set) this.watchTargets.set(key, set = new Set());
      set.add(token);
    }
    watch.timer = setTimeout(() => this.finishWatch(token, 200), WATCH_MS);
    return { pending };
  }
  async process(request) {
    await this.ready;
    // Initialize the change tracker from restored data before processing a request.
    if (this.storage && !this.saved) {
      this.saved = new Map();
      for (const [id, value] of this.challenges) this.saved.set("presence:challenge:" + id, JSON.stringify(value));
      for (const [id, value] of this.sessions) this.saved.set("presence:session:" + id, JSON.stringify(value));
    }
    try { return await this.handle(request); }
    finally { await this.persist(); }
  }
  async handle(request) {
    const path = new URL(request.url).pathname;
    if (request.method !== "POST" || !ROUTES.has(path)) return json({ error: "not_found" }, 404);
    const now = this.now();
    this.prune(now);
    let body;
    try { body = await readBody(request); } catch { return json({ error: "invalid_body" }, 400); }
    if (!body || typeof body !== "object" || Array.isArray(body)) return json({ error: "invalid_body" }, 400);

    if (path === "/v1/challenge") {
      const ip = request.headers.get("CF-Connecting-IP") || "unknown";
      let rate = this.rates.get(ip);
      if (!rate) {
        if (this.rates.size >= 8192) return json({ error: "busy" }, 503);
        this.rates.set(ip, rate = { count: 0, until: now + 60_000 });
      }
      if (++rate.count > 20 || this.challenges.size >= 4096) return json({ error: "rate_limited" }, 429);
      if (typeof body.id !== "string" || !ID.test(body.id) ||
          typeof body.room !== "string" || !ROOM.test(body.room)) return json({ error: "invalid" }, 400);
      const challenge = randomHex(32);
      this.challenges.set(challenge, { id: body.id, room: body.room, nonce: challenge, expires: now + CHALLENGE_TTL });
      return json({ challenge });
    }
    if (path === "/v1/announce") {
      if (typeof body.challenge !== "string" || !SECRET.test(body.challenge)) return json({ error: "invalid" }, 400);
      const challenge = this.challenges.get(body.challenge);
      if (!challenge || challenge.expires <= now) return json({ error: "expired" }, 401);
      this.challenges.delete(body.challenge);
      const guest = body.guest === true && body.id === challenge.id;
      if (!guest && !await this.verifyCertificate(body, challenge, now)) return json({ error: "not_verified" }, 401);
      if (body.name != null && !playerName(body.name)) return json({ error: "invalid_name" }, 400);
      const id = challenge.id;
      if (this.sessions.size >= 20_000) return json({ error: "busy" }, 503);
      const previous = this.byId.get(id);
      if (previous) this.removeSession(previous);
      const token = randomHex(32);
      const name = playerName(body.name);
      this.sessions.set(token, { id, name, room: challenge.room, cosmetics: cosmetics(body.cosmetics), guest,
        expires: this.now() + SESSION_TTL, lastPoll: 0 });
      this.byId.set(id, token);
      if (name) {
        let tokens = this.byName.get(name);
        if (!tokens) this.byName.set(name, tokens = new Set());
        tokens.add(token);
      }
      this.notify(this.sessions.get(token));
      return json({ token, uuid: id });
    }

    const auth = request.headers.get("authorization") || "";
    const token = auth.startsWith("Bearer ") ? auth.slice(7) : "";
    const session = SECRET.test(token) ? this.sessions.get(token) : null;
    if (!session || session.expires <= now) return json({ error: "unauthorized" }, 401);
    if (path === "/v1/leave") {
      this.removeSession(token);
      return json({ ok: true });
    }
    if (path === "/v1/cosmetics") {
      if (!Array.isArray(body.cosmetics) || body.cosmetics.length > 16
          || body.cosmetics.some(item => typeof item !== "string" || !/^[a-z0-9_-]{1,48}$/.test(item)))
        return json({ error: "invalid" }, 400);
      session.cosmetics = cosmetics(body.cosmetics);
      session.expires = this.now() + SESSION_TTL;
      this.notify(session);
      return json({ ok: true });
    }
    if (!Array.isArray(body.ids) || body.ids.length > 256 ||
        body.ids.some(id => typeof id !== "string" || !ID.test(id)) ||
        (body.names != null && (!Array.isArray(body.names) || body.names.length > 256 ||
          body.names.some(name => !playerName(name))))) return json({ error: "invalid" }, 400);
    if (path === "/v1/watch" && (body.known != null && (typeof body.known !== "string" || !/^[a-f0-9-]{1,24}$/.test(body.known))))
      return json({ error: "invalid" }, 400);
    if (path === "/v1/watch") {
      if (!session.watchWindow || now - session.watchWindow >= 60_000) {
        session.watchWindow = now; session.watchCount = 0;
      }
      if (++session.watchCount > 180) return json({ error: "rate_limited" }, 429);
    }
    if (path !== "/v1/watch" && session.lastPoll && now - session.lastPoll < 5_000) return json({ error: "rate_limited" }, 429);
    if (path !== "/v1/watch") session.lastPoll = now;
    session.expires = now + SESSION_TTL;
    // Share only the roster this client actually reports seeing in its Tab list.
    const ids = [...new Set(body.ids)];
    const names = [...new Set((body.names || []).map(name => name.toLowerCase()))];
    const changed = JSON.stringify(session.visibleIds || []) !== JSON.stringify(ids)
      || JSON.stringify(session.visibleNames || []) !== JSON.stringify(names);
    session.visibleIds = ids;
    session.visibleNames = names;
    if (changed) this.notify(session);
    if (path === "/v1/watch") return this.beginWatch(token, session, ids, names, body.known);
    return json(this.snapshot(session, ids, names, now));
  }
}

export default {
  async fetch(request, env) {
    const path = new URL(request.url).pathname;
    if (request.method === "GET" && path === "/health") {
      try {
        if (!healthKeys) healthKeys = importPlayerKeys(MOJANG_PLAYER_KEYS);
        await healthKeys;
        return json({ ok: true, service: "vyron-presence", keysReady: true });
      } catch { return json({ ok: false, service: "vyron-presence" }, 503); }
    }
    if (request.method !== "POST" || !ROUTES.has(path)) return json({ error: "not_found" }, 404);
    const hub = env.PRESENCE.get(env.PRESENCE.idFromName("vyron-presence-v1"));
    return hub.fetch(request);
  }
};

