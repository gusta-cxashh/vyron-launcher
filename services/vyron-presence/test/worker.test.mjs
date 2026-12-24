import test from "node:test";
import assert from "node:assert/strict";
import { generateKeyPairSync, sign, webcrypto } from "node:crypto";
import { PresenceHub } from "../src/worker.mjs";

if (!globalThis.crypto) globalThis.crypto = webcrypto;
const pair = () => generateKeyPairSync("rsa", { modulusLength: 2048 });
const authority = pair(), player = pair();
const publicDer = player.publicKey.export({ type: "spki", format: "der" });
const trusted = authority.publicKey.export({ type: "spki", format: "der" }).toString("base64");
const room = "a".repeat(64), otherRoom = "b".repeat(64);
const alice = "12345678901234567890123456789012", bob = "2".repeat(32), eve = "3".repeat(32);

function certificate(challenge, id, room, expires) {
  const expiry = Buffer.alloc(8);
  expiry.writeBigUInt64BE(BigInt(expires));
  const payload = Buffer.concat([Buffer.from(id, "hex"), expiry, publicDer]);
  return {
    challenge, expires, publicKey: publicDer.toString("base64"),
    signature: sign("RSA-SHA1", payload, authority.privateKey).toString("base64"),
    proof: sign("RSA-SHA256", Buffer.from(`vyron-presence-v1\n${challenge}\n${id}\n${room}`), player.privateKey).toString("base64")
  };
}
function setup() {
  let now = 1_700_000_000_000;
  const hub = new PresenceHub(null, null, { trustedKeys: [trusted], now: () => now });
  const post = (path, body, token) => {
    const headers = { "content-type": "application/json", "CF-Connecting-IP": "test" };
    if (token) headers.authorization = "Bearer " + token;
    return hub.fetch(new Request("https://presence.test" + path, { method: "POST", headers, body: JSON.stringify(body) }));
  };
  const challenge = async (id, room) => (await (await post("/v1/challenge", { id, room })).json()).challenge;
  return { post, challenge, now: () => now, advance: n => { now += n; } };
}

test("verified players see only requested peers in the same room", async () => {
  const { post, challenge, now, advance } = setup();
  async function signIn(id, room) {
    const nonce = await challenge(id, room);
    const body = certificate(nonce, id, room, now() + 60000);
    const response = await post("/v1/announce", body);
    assert.equal(response.status, 200);
    assert.equal((await post("/v1/announce", body)).status, 401);
    return (await response.json()).token;
  }
  const a = await signIn(alice, room), b = await signIn(bob, room);
  await signIn(eve, otherRoom);
  assert.deepEqual((await (await post("/v1/peers", { ids: [alice, bob, eve] }, a)).json()).ids, [alice, bob]);
  assert.equal((await post("/v1/peers", { ids: [bob] }, a)).status, 429);
  assert.equal((await post("/v1/leave", {}, b)).status, 200);
  advance(10000);
  assert.deepEqual((await (await post("/v1/peers", { ids: [bob] }, a)).json()).ids, []);
  advance(50000);
  assert.equal((await post("/v1/peers", { ids: [alice] }, a)).status, 401);
});

test("online and offline Vyron clients exchange the free cape state", async () => {
  const { post, challenge, now } = setup();
  const onlineNonce = await challenge(alice, room);
  const online = await post("/v1/announce", {
    ...certificate(onlineNonce, alice, room, now() + 60000), name: "Alice", cosmetics: []
  });
  assert.equal(online.status, 200);
  const guestNonce = await challenge(bob, room);
  const guest = await post("/v1/announce", {
    challenge: guestNonce, id: bob, guest: true, name: "OfflineFriend", cosmetics: ["vyron_winter_cape"]
  });
  assert.equal(guest.status, 200);
  // The server may assign a different UUID to an offline-mode player. Name matching
  // is limited to the same Minecraft room and is used only for visual presence.
  const reply = await (await post("/v1/peers", {
    ids: [alice], names: ["alice", "offlinefriend"]
  }, (await online.json()).token)).json();
  assert.deepEqual(reply.ids, [alice, bob]);
  assert.deepEqual(reply.cosmetics, { [bob]: ["vyron_winter_cape"] });
  assert.deepEqual(reply.names, ["alice", "offlinefriend"]);
  assert.deepEqual(reply.cosmeticsByName, { offlinefriend: ["vyron_winter_cape"] });
});

test("cosmetic changes are scoped to the authenticated player's session", async () => {
  const { post, challenge, advance } = setup();
  async function guest(id, name) {
    const nonce = await challenge(id, room);
    const response = await post("/v1/announce", {
      challenge: nonce, id, guest: true, name, cosmetics: ["vyron_winter_cape"]
    });
    assert.equal(response.status, 200);
    return (await response.json()).token;
  }
  const a = await guest(alice, "Alice");
  const b = await guest(bob, "Bob");
  const roster = { ids: [alice, bob], names: ["Alice", "Bob"] };

  assert.deepEqual((await (await post("/v1/peers", roster, a)).json()).cosmeticsByName,
    { alice: ["vyron_winter_cape"], bob: ["vyron_winter_cape"] });
  assert.deepEqual((await (await post("/v1/peers", roster, b)).json()).cosmeticsByName,
    { alice: ["vyron_winter_cape"], bob: ["vyron_winter_cape"] });
  assert.equal((await post("/v1/cosmetics", { cosmetics: [] }, a)).status, 200);

  advance(5001);
  const afterAlice = await (await post("/v1/peers", roster, b)).json();
  assert.deepEqual(afterAlice.ids, [alice, bob]);
  assert.deepEqual(afterAlice.cosmeticsByName, { bob: ["vyron_winter_cape"] });
  advance(5001);
  const afterBob = await (await post("/v1/peers", roster, a)).json();
  assert.deepEqual(afterBob.ids, [alice, bob]);
  assert.deepEqual(afterBob.cosmeticsByName, { bob: ["vyron_winter_cape"] });

  assert.equal((await post("/v1/cosmetics", { cosmetics: [] })).status, 401);
  assert.equal((await post("/v1/cosmetics", { cosmetics: ["made_up_item"] }, b)).status, 200);
  advance(5001);
  const filtered = await (await post("/v1/peers", roster, a)).json();
  assert.deepEqual(filtered.cosmeticsByName, {});
});

test("rejects forged identities, expired certificates, incorrect proofs and malformed requests", async () => {
  const { post, challenge, now } = setup();
  assert.equal((await post("/v1/challenge", { id: "!", room })).status, 400);
  let nonce = await challenge(alice, room);
  assert.equal((await post("/v1/announce", certificate(nonce, bob, room, now() + 60000))).status, 401);
  nonce = await challenge(alice, room);
  assert.equal((await post("/v1/announce", certificate(nonce, alice, otherRoom, now() + 60000))).status, 401);
  nonce = await challenge(alice, room);
  assert.equal((await post("/v1/announce", certificate(nonce, alice, room, now() - 1))).status, 401);
  assert.equal((await post("/v1/peers", { ids: [] })).status, 401);
  assert.equal((await post("/v1/challenge", { data: "x".repeat(20000) })).status, 400);
});

test("challenges and active cape sessions survive durable object eviction", async () => {
  const values = new Map();
  const storage = {
    async list({ prefix }) { return new Map([...values].filter(([k]) => k.startsWith(prefix)).map(([k,v]) => [k, structuredClone(v)])); },
    async put(k,v) { values.set(k, structuredClone(v)); },
    async delete(k) { return values.delete(k); }
  };
  let now = 1_700_000_000_000;
  const restart = () => new PresenceHub({ storage, blockConcurrencyWhile: fn => fn() }, null, { trustedKeys: [trusted], now: () => now });
  let hub = restart();
  const post = (path, body, token) => hub.fetch(new Request("https://presence.test" + path, {
    method: "POST", headers: { "content-type": "application/json", ...(token ? { authorization: "Bearer " + token } : {}) }, body: JSON.stringify(body)
  }));
  const nonce = async id => (await (await post("/v1/challenge", { id, room })).json()).challenge;
  const first = await nonce(alice);
  hub = restart();
  const a = await post("/v1/announce", { ...certificate(first, alice, room, now + 60000), name: "Alice" });
  assert.equal(a.status, 200);
  const token = (await a.json()).token;
  const second = await nonce(bob);
  assert.equal((await post("/v1/announce", { challenge: second, id: bob, guest: true, name: "Bob", cosmetics: ["vyron_winter_cape"] })).status, 200);
  hub = restart();
  const result = await post("/v1/peers", { ids: [], names: ["Bob"] }, token);
  assert.equal(result.status, 200);
  assert.deepEqual((await result.json()).cosmeticsByName, { bob: ["vyron_winter_cape"] });
  now += 6000;
  hub = restart();
  assert.equal((await post("/v1/peers", { ids: [bob] }, token)).status, 200);
  assert.equal((await post("/v1/leave", {}, token)).status, 200);
  hub = restart();
  assert.equal((await post("/v1/peers", { ids: [] }, token)).status, 401);
});

test("different login addresses connect only when both clients report each other in Tab", async () => {
  const { post, challenge, advance } = setup();
  async function guest(id, room, name, cape) {
    const nonce = await challenge(id, room);
    const r = await post("/v1/announce", { challenge: nonce, id, name, guest: true,
      cosmetics: cape ? ["vyron_winter_cape"] : [] });
    assert.equal(r.status, 200);
    return (await r.json()).token;
  }
  const a = await guest(alice, room, "Alice", false);
  const b = await guest(bob, otherRoom, "Bob", true);
  const e = await guest(eve, "c".repeat(64), "Eve", true);
  const first = await (await post("/v1/peers", { ids: [bob, eve], names: ["Bob", "Eve"] }, a)).json();
  assert.deepEqual(first.ids, []);
  const second = await (await post("/v1/peers", { ids: [], names: ["Alice"] }, b)).json();
  assert.deepEqual(second.ids, [alice]);
  advance(6000);
  const third = await (await post("/v1/peers", { ids: [bob, eve], names: ["Bob", "Eve"] }, a)).json();
  assert.deepEqual(third.ids, [bob]);
  assert.deepEqual(third.cosmeticsByName, { bob: ["vyron_winter_cape"] });
  assert.equal((await post("/v1/leave", {}, b)).status, 200);
  advance(6000);
  assert.deepEqual((await (await post("/v1/peers", { ids: [bob], names: ["Bob"] }, a)).json()).ids, []);
});

test("watch wakes immediately when a visible player equips a cape or leaves", async () => {
  const { post, challenge } = setup();
  async function guest(id, room, name, cosmetics) {
    const nonce = await challenge(id, room);
    const response = await post("/v1/announce", { challenge: nonce, id, name, guest: true, cosmetics });
    assert.equal(response.status, 200);
    return (await response.json()).token;
  }
  const a = await guest(alice, room, "Alice", []);
  const b = await guest(bob, otherRoom, "Bob", ["vyron_winter_cape"]);
  const roster = { ids: [bob], names: ["Bob"] };
  const initial = await (await post("/v1/watch", roster, a)).json();
  const waiting = post("/v1/watch", { ...roster, known: initial.stamp }, a);
  await new Promise(resolve => setTimeout(resolve, 25));
  assert.equal((await post("/v1/watch", { ids: [alice], names: ["Alice"] }, b)).status, 200);
  const changed = await Promise.race([waiting, new Promise((_, reject) => setTimeout(() => reject(Error("watch did not wake")), 1500))]);
  const reply = await changed.json();
  assert.deepEqual(reply.ids, [bob]);
  assert.deepEqual(reply.cosmeticsByName, { bob: ["vyron_winter_cape"] });
  const toggling = post("/v1/watch", { ...roster, known: reply.stamp }, a);
  await new Promise(resolve => setTimeout(resolve, 25));
  assert.equal((await post("/v1/cosmetics", { cosmetics: [] }, b)).status, 200);
  const changedCosmetic = await Promise.race([toggling, new Promise((_, reject) => setTimeout(() => reject(Error("cosmetic watch did not wake")), 1500))]);
  const afterToggle = await changedCosmetic.json();
  assert.deepEqual(afterToggle.ids, [bob]);
  assert.deepEqual(afterToggle.names, ["bob"]);
  assert.deepEqual(afterToggle.cosmeticsByName, {});
  const leaving = post("/v1/watch", { ...roster, known: afterToggle.stamp }, a);
  await new Promise(resolve => setTimeout(resolve, 25));
  assert.equal((await post("/v1/leave", {}, b)).status, 200);
  const removed = await Promise.race([leaving, new Promise((_, reject) => setTimeout(() => reject(Error("leave did not wake")), 1500))]);
  assert.deepEqual((await removed.json()).ids, []);
  await post("/v1/leave", {}, a);
});

