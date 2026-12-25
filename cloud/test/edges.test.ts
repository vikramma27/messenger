// Rare situations of the service, each one brought about on purpose (docs/audits/EDGES-SERVICE.md).
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { request as httpRequest } from "node:http";
import { Phone, Server, authText, b64, joined, randomData, sign, solve } from "./harness.ts";
import { LOGIN_NONCE_LIFE_MS, SIGNUP_NONCE_LIFE_MS, issueNonce, readNonce } from "../src/pow.ts";

const none = {};
const pause = (ms: number) => new Promise((r) => setTimeout(r, ms));

describe("limits hit nobody else", () => {
  it("a phone that has not come for weeks: only its own box is full", async () => {
    const s = await Server.start({ vars: { MAILBOX_LIMIT: "3", MAILBOX_SHARE: "3" } });
    try {
      const [a, b, c] = [await joined(s, "host_one"), await joined(s, "guest_one"), await joined(s, "guest_two")];
      const send = (guid: string, to: Phone[]) => a.do("POST", "/v1/messages", { envelopes: to.map((p) => a.env(guid, p, guid)) });
      for (let i = 0; i < 3; i++) await a.want(200, send(`fill-the-box-${i}`, [b]));
      const r = await send("one-too-many-1", [b]);
      assert.equal(r.json?.error, "quota_exceeded", "to that phone alone: the sender hears of it");
      await a.want(200, send("for-the-group-1", [b, c])); // a group in which that phone is one of many
      c.eager = true;
      await c.connect();
      assert.deepEqual((await c.next("msgs")).msgs.map((m: any) => m.guid), ["for-the-group-1"]);
      // The person has a second phone, which is in use: they get it there.
      const second = new Phone(s);
      await second.want(200, second.addTo(b.account, false, b.recovery));
      await a.want(200, send("to-both-phones-1", [b, second]));
      // An own forgotten phone does not stop what one writes; and one's own copy alone is not "sent".
      const old = new Phone(s);
      await old.want(200, old.addTo(a.account, false, a.recovery));
      for (let i = 0; i < 3; i++) await c.want(200, c.do("POST", "/v1/messages", { envelopes: [c.env(`fill-own-old-${i}`, a, "x"), c.env(`fill-own-old-${i}`, old, "x")] }));
      await a.want(200, send("with-own-copy-1", [c, old]));
      const st = (await s.stats()).queued;
      for (let i = 0; i < 3; i++) await a.do("POST", "/v1/messages", { envelopes: [b, second].map((p) => a.env(`fill-second-${i}`, p, "x")) });
      assert.ok((await s.stats()).queued > st);
      const last = await a.do("POST", "/v1/messages", { envelopes: [b, second, old].map((p) => a.env("nobody-gets-it1", p, "x")) });
      assert.equal(last.json?.error, "quota_exceeded", "every phone of the person is full");
    } finally {
      await s.stop();
    }
  });

  it("one sender cannot fill somebody's box, so others still find room in it", async () => {
    const s = await Server.start({ vars: { MAILBOX_LIMIT: "6", MAILBOX_SHARE: "3" } });
    try {
      const [a, b, c] = [await joined(s, "host_one"), await joined(s, "guest_one"), await joined(s, "guest_two")];
      const send = (from: Phone, guid: string) => from.do("POST", "/v1/messages", { envelopes: [from.env(guid, b, guid)] });
      for (let i = 0; i < 3; i++) await a.want(200, send(a, `from-the-one-${i}`));
      for (let i = 3; i < 9; i++) assert.equal((await send(a, `from-the-one-${i}`)).json?.error, "quota_exceeded");
      for (let i = 0; i < 3; i++) await c.want(200, send(c, `from-a-friend-${i}`));
      b.eager = true;
      await b.connect(); // it comes: the box is empty again, for both
      for (let got = 0; got < 6; ) got += (await b.next("msgs")).msgs.length;
      b.close();
      await pause(200);
      await a.want(200, send(a, "after-it-came-1"));
    } finally {
      await s.stop();
    }
  });

  it("whose phone is off still hears the goodbye of a deleted account, and nothing else of it", async () => {
    const s = await Server.start();
    try {
      const [a, b] = [await joined(s, "host_one"), await joined(s, "guest_one")];
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("an-older-word-1", b, "x")] }));
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("goodbye-word-1", b, "x", { ttl: 7 * 86400 })] }));
      await a.want(200, a.do("DELETE", "/v1/accounts/me"));
      b.eager = true;
      await b.connect();
      assert.deepEqual((await b.next("msgs")).msgs.map((m: any) => m.guid), ["goodbye-word-1"]);
    } finally {
      await s.stop();
    }
  });

  it("big messages take as much of the day as they need", async () => {
    const s = await Server.start({ vars: { NO_LIMITS: "false", SENDER_PER_DAY: "60" } });
    try {
      const [a, b] = [await joined(s, "host_one"), await joined(s, "guest_one")];
      const big = (n: number) => a.do("POST", "/v1/messages", { envelopes: [a.env(`big-message-${n}`, b, "x".repeat(200_000))] }); // 25 pieces
      await a.want(200, big(1));
      await a.want(200, big(2));
      assert.equal((await big(3)).status, 507);
      await b.want(200, b.do("POST", "/v1/messages", { envelopes: [b.env("small-from-b-1", a, "x")] }));
    } finally {
      await s.stop();
    }
  });

  it("what writes without being a message counts as well, and giving something back is always possible", async () => {
    const s = await Server.start({ vars: { NO_LIMITS: "false", SENDER_PER_DAY: "8" } });
    try {
      const [a, b] = [await joined(s, "host_one"), await joined(s, "guest_one")];
      const rm = (await a.do("POST", "/v1/rooms", { kind: "beads", clock: 0 })).json;
      const answers: number[] = [];
      for (let i = 0; i < 10; i++) answers.push((await a.do("POST", `/v1/rooms/${rm.id}/set`, { clock: i % 2 ? 0 : 10 })).status);
      assert.ok(answers.includes(200) && answers.at(-1) === 507, answers.join());
      assert.equal((await a.do("POST", "/v1/messages", { envelopes: [a.env("no-more-today-1", b, "x")] })).status, 507, "the same share");
      await a.want(200, a.do("POST", `/v1/rooms/${rm.id}/leave`, none));
      await b.want(200, b.do("POST", "/v1/rooms", { kind: "beads", clock: 0 }));
    } finally {
      await s.stop();
    }
  });

  it("a relay key that Cloudflare refuses does not use up the month", async () => {
    let good = false;
    const s = await Server.start({
      secrets: { TURN_KEY_ID: "key-id", TURN_KEY_TOKEN: "key-token" }, vars: { TURN_MONTHLY_GRANTS: "2" },
      outbound: async () => (good ? Response.json({ iceServers: [{ urls: ["turn:turn.example.test"], username: "u", credential: "c" }] }) : new Response("no", { status: 401 })),
    });
    try {
      const a = await joined(s, "host_one");
      for (let i = 0; i < 4; i++) assert.equal((await a.do("GET", "/v1/turn")).json.username, "");
      assert.equal((await s.stats()).turnGrants, 0);
      good = true; // the owner has put the right key in
      assert.equal((await a.do("GET", "/v1/turn")).json.username, "u");
      assert.equal((await s.stats()).turnGrants, 1);
    } finally {
      await s.stop();
    }
  });
});

describe("the same moment, too late, too often, too new", () => {
  it("two sign-ups in the same moment: one invitation is good for one, and one name belongs to one", async () => {
    const closed = await Server.start({ vars: { OPEN_SIGNUP: "false" } });
    try {
      const code = await closed.invite(true);
      const got = await Promise.all(["guest_one", "guest_two", "guest_three"].map((h) => new Phone(closed).register(h, code)));
      assert.deepEqual(got.sort(), [200, 403, 403]);
      assert.equal((await closed.stats()).accounts, 1);
    } finally {
      await closed.stop();
    }
    const s = await Server.start();
    try {
      const got = await Promise.all([1, 2, 3].map(() => new Phone(s).register("the_same_name")));
      assert.deepEqual(got.sort(), [200, 409, 409]);
      assert.equal((await s.stats()).accounts, 1);
    } finally {
      await s.stop();
    }
  });

  it("a sign-in that ran out is refused and a new one goes on; a riddle that is too old, or from tomorrow, is no riddle", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "host_one");
      await a.want(200, a.do("GET", "/v1/accounts/me"));
      await s.admin("POST", "/admin/test/old", { schema: 0 });
      await a.fails(401, "unauthorized", "GET", "/v1/accounts/me");
      const n = await a.nonce();
      const t = await a.do("POST", "/v1/auth/token", { accountId: a.account, deviceId: a.device, nonce: n, signature: b64(sign(a.auth.priv, authText("token", n, a.account, a.device))) });
      assert.equal(t.status, 200);
      a.tok = t.json.token;
      await a.want(200, a.do("GET", "/v1/accounts/me"));
    } finally {
      await s.stop();
    }
    const key = await crypto.subtle.importKey("raw", new Uint8Array(32).fill(7), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
    const real = Date.now;
    try {
      for (const [purpose, life] of [["login", LOGIN_NONCE_LIFE_MS], ["signup", SIGNUP_NONCE_LIFE_MS]] as const) {
        const { nonce } = await issueNonce(key, purpose, "1.2.3.4", 4);
        const at = real();
        const read = (ms: number) => { Date.now = () => at + ms; return readNonce(key, nonce, purpose, "1.2.3.4"); };
        assert.ok(await read(life - 5_000), purpose);
        assert.equal(await read(life + 5_000), null, `${purpose}, too old`);
        assert.equal(await read(-120_000), null, `${purpose}, from later than now`);
        Date.now = real;
      }
    } finally {
      Date.now = real;
    }
  });

  it("whoever tries sign-ins at random is stopped, and nobody else is", async () => {
    const s = await Server.start({ vars: { NO_LIMITS: "false" } });
    try {
      const a = await joined(s, "host_one");
      const bad = new Phone(s);
      const answers: number[] = [];
      for (let i = 0; i < 130; i++) {
        bad.tok = `${a.account}.1.guess-${i}`;
        answers.push((await bad.do("GET", "/v1/accounts/me")).status);
      }
      assert.equal(answers[0], 401);
      assert.equal(answers.at(-1), 429);
      await a.want(200, a.do("GET", "/v1/accounts/me"));
    } finally {
      await s.stop();
    }
  });

  it("nonsense over the line is left out, and the next message comes all the same", async () => {
    const s = await Server.start();
    try {
      const [a, b] = [await joined(s, "host_one"), await joined(s, "guest_one")];
      await b.connect();
      for (const x of ["{ not even", "null", "[]", "7", "\"text\"", "{}", JSON.stringify({ t: "nothing" }), JSON.stringify({ t: "ack", ids: "all" }), JSON.stringify({ t: "ack", ids: [1.5, -1, "2"] }),
        JSON.stringify({ t: "ack", ids: [] }), JSON.stringify({ t: "got" }), JSON.stringify({ t: "at", room: 7 }), JSON.stringify({ t: "tell" }), JSON.stringify({ t: "send" })]) b.ws!.send(x);
      b.ws!.send(new Uint8Array([0, 255, 7, 200]));
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("after-nonsense-1", b, "x")] }));
      assert.deepEqual((await b.next("msgs")).msgs.map((m: any) => m.guid), ["after-nonsense-1"]);
      assert.equal(b.closeCode, null);
    } finally {
      await s.stop();
    }
  });

  it("odd pieces of a file, and more of it than was said", async () => {
    const s = await Server.start({ vars: { MAX_BLOB_MB: "4" } });
    try {
      const a = await joined(s, "host_one");
      const data = randomData(300);
      const path = `/v1/blobs/${(await a.do("POST", "/v1/blobs", { size: data.length })).json.id}`;
      const r = await a.raw("PATCH", path, Buffer.concat([data, randomData(100)]), { "Upload-Offset": "0" });
      assert.deepEqual([r.status, r.json.received, r.json.complete], [200, 300, true]);
      const part = async (range: string) => { const x = await a.raw("GET", path, undefined, { Range: range }); return [x.status, x.bytes.equals(data)]; };
      assert.ok((await a.raw("GET", path)).bytes.equals(data), "only what was said");
      for (const none of ["bytes=5-2", "bytes=-0", "bytes=300-"]) assert.equal((await part(none))[0], 416, none);
      for (const all of ["abc", "bytes=-", "bytes=0-9,20-29", "bytes=0-", "bytes=-9999"]) assert.equal((await part(all))[1], true, all);
      // The service restarts in the middle of a bigger one, and the phone goes on where it was.
      const big = randomData(3_000_000);
      const id = (await a.do("POST", "/v1/blobs", { size: big.length })).json.id;
      const half = await begin(s, a, `/v1/blobs/${id}`, big, 1_300_000);
      await s.restart();
      half.destroy();
      await a.want(200, a.raw("HEAD", `/v1/blobs/${id}`));
      const from = Number(a.header.get("Upload-Offset"));
      await a.want(200, a.raw("PATCH", `/v1/blobs/${id}`, big.subarray(from), { "Upload-Offset": String(from) }));
      assert.ok((await a.raw("GET", `/v1/blobs/${id}`)).bytes.equals(big));
    } finally {
      await s.stop();
    }
  });

  it("data of a newer version is never touched by an older one", async () => {
    const s = await Server.start();
    try {
      await joined(s, "host_one");
      const newer = { schema: 9_999, tables: {}, settings: {} };
      const r = await s.admin("POST", "/admin/restore", newer);
      assert.equal(r.status, 409);
      assert.match(String(r.json.detail), /newer/);
      await s.admin("POST", "/admin/test/old", { schema: 9_999 });
      await s.restart();
      const x = await new Phone(s).do("GET", "/v1/server").then((y) => y.status, () => 500);
      assert.ok(x >= 500, `it does not work on it: ${x}`);
    } finally {
      await s.stop();
    }
  });

  /** Sends [bytes] of a file and then nothing more, as a phone whose network went. */
  const begin = (s: Server, p: Phone, path: string, data: Buffer, bytes: number) => new Promise<ReturnType<typeof httpRequest>>((ok) => {
    const r = httpRequest(s.url + path, { method: "PATCH", headers: { Authorization: `Bearer ${p.tok}`, "Upload-Offset": "0", "Content-Length": String(data.length) } });
    r.on("error", () => undefined);
    r.on("response", (x) => x.resume());
    r.write(data.subarray(0, bytes), () => setTimeout(() => ok(r), 1500));
  });
});

describe("answers that got lost", () => {
  it("the same sign-up again finds the account it has opened, and only with the same keys", async () => {
    const s = await Server.start({ vars: { POW_DIFFICULTY: "4" } });
    try {
      const body = (p: Phone) => ({ handle: "guest_one", identityKey: b64(new Uint8Array(33).fill(5)), recoveryKey: b64(p.recovery.spki), device: p.deviceBody() });
      const p = new Phone(s);
      const c = (await p.do("GET", "/v1/accounts/challenge")).json;
      assert.equal(await p.register("guest_one", "", { nonce: c.nonce, solution: solve(c.nonce, "guest_one", 4) }), 200);
      const id = p.account;
      p.tok = "";
      const again = await p.fails(409, "already_yours", "POST", "/v1/accounts", body(p)); // without another riddle
      assert.equal(again.json.detail, id);
      assert.equal(again.json.token, undefined, "no way in without the key");
      const other = new Phone(s);
      const d = (await other.do("GET", "/v1/accounts/challenge")).json;
      await other.fails(409, "handle_taken", "POST", "/v1/accounts", { ...body(other), pow: { nonce: d.nonce, solution: solve(d.nonce, "guest_one", 4) } });
      assert.equal((await s.stats()).accounts, 1);
    } finally {
      await s.stop();
    }
  });

  it("a pairing box stays open while the old phone works on the copy", async () => {
    const s = await Server.start({ vars: { PAIR_LIFE_MS: "1500" } });
    try {
      const old = await joined(s, "oldphone");
      const young = new Phone(s);
      const box = (await old.do("POST", "/v1/pair")).json;
      const keep = `/v1/pair/${box.id}/keep`;
      await old.fails(404, "not_found", "POST", keep); // no phone waits in it: a code does not live longer than it says
      await young.want(200, young.do("PUT", `/v1/pair/${box.id}/new`, Buffer.from("public key")));
      await young.fails(401, "unauthorized", "POST", keep);
      for (let i = 0; i < 4; i++) { await pause(800); await old.want(200, old.do("POST", keep)); }
      await old.want(200, old.do("PUT", `/v1/pair/${box.id}/old`, Buffer.from("sealed account")));
      await old.fails(404, "not_found", "POST", keep); // answered
      assert.equal((await young.do("GET", `/v1/pair/${box.id}/old`)).bytes.toString(), "sealed account");
      await pause(1700);
      await young.fails(404, "not_found", "GET", `/v1/pair/${box.id}/old`);
      await old.fails(404, "not_found", "POST", keep); // over is over
    } finally {
      await s.stop();
    }
  });

  it("the same pairing note again is no second phone", async () => {
    const s = await Server.start();
    try {
      const old = await joined(s, "host_one");
      const box = (await old.do("POST", "/v1/pair")).json;
      const young = new Phone(s);
      for (let i = 0; i < 2; i++) await young.want(200, young.do("PUT", `/v1/pair/${box.id}/new`, Buffer.from("public key")));
      await young.fails(409, "already_used", "PUT", `/v1/pair/${box.id}/new`, Buffer.from("somebody else"));
      assert.equal((await old.do("GET", `/v1/pair/${box.id}/new`)).bytes.toString(), "public key");
    } finally {
      await s.stop();
    }
  });
});

describe("things that run out", () => {
  it("signals that ran out of time do not stand in the way of the next message", async () => {
    const s = await Server.start({ vars: { HAND_MS: "2000" } });
    try {
      const [a, b] = [await joined(s, "host_one"), await joined(s, "guest_one")];
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("old-call-sign-1", b, "x", { ttl: 1 })] }));
      await pause(1300);
      b.eager = true;
      await b.connect();
      await b.next("idle");
      assert.deepEqual(b.texts(), [], "it is not delivered any more");
      assert.equal((await s.stats()).queued, 0);
      await s.resetMeter();
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("straight-again1", b, "x")] }));
      assert.equal((await s.meter()).rowsWritten, 0, "straight to the phone, nothing stored");
    } finally {
      await s.stop();
    }
  });

  it("what is old goes: messages, invitations, tables; and files nobody finished", async () => {
    const s = await Server.start();
    try {
      const [a, b] = [await joined(s, "host_one"), await joined(s, "guest_one")];
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("waits-a-month-1", b, "x")] }));
      const code = (await a.do("POST", "/v1/invites", none)).json.code;
      assert.ok(code);
      await a.want(200, a.do("POST", "/v1/rooms", { kind: "beads" }));
      const whole = (await a.do("POST", "/v1/blobs", { size: 1000 })).json.id;
      await a.want(200, a.raw("PATCH", `/v1/blobs/${whole}`, randomData(1000), { "Upload-Offset": "0" }));
      const half = (await a.do("POST", "/v1/blobs", { size: 1000 })).json.id;
      await a.want(200, a.raw("PATCH", `/v1/blobs/${half}`, randomData(400), { "Upload-Offset": "0" }));
      await pause(200);
      const later = async (days: number) => { await s.admin("POST", "/admin/test/later", { days }); await s.admin("POST", "/admin/test/tidy", { days }); };
      await later(3);
      assert.deepEqual([(await s.stats()).queued, (await s.stats()).rooms, (await s.stats()).blobs, (await s.filesMeter()).blobs], [1, 1, 1, 1], "the unfinished file is gone, everything else is there");
      await later(8);
      assert.equal((await s.stats()).rooms, 0, "a table nobody has played at for a week");
      await later(31);
      assert.deepEqual([(await s.stats()).queued, (await s.stats()).blobs, (await s.filesMeter()).blobs, (await s.filesMeter()).chunks], [0, 0, 0, 0]);
    } finally {
      await s.stop();
    }
  });
});

describe("files, when something goes wrong in between", () => {
  /** Sends [bytes] of a file and then nothing more, as a phone whose network went. */
  const begin = (s: Server, p: Phone, path: string, data: Buffer, bytes: number) => new Promise<ReturnType<typeof httpRequest>>((ok) => {
    const r = httpRequest(s.url + path, { method: "PATCH", headers: { Authorization: `Bearer ${p.tok}`, "Upload-Offset": "0", "Content-Length": String(data.length) } });
    r.on("error", () => undefined);
    r.on("response", (x) => x.resume());
    r.write(data.subarray(0, bytes), () => setTimeout(() => ok(r), 1500));
  });

  it("the report that a file is whole gets lost: it is made up for", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "host_one");
      const up = async () => {
        const id = (await a.do("POST", "/v1/blobs", { size: 1000 })).json.id;
        await a.want(200, a.raw("PATCH", `/v1/blobs/${id}`, randomData(1000), { "Upload-Offset": "0" }));
        return id;
      };
      await s.admin("POST", "/admin/test/miss", { times: 1 });
      const first = await up();
      await pause(1500); // tried again by itself
      await s.admin("POST", "/admin/test/miss", { times: 3 });
      const second = await up();
      await pause(4500); // three times in vain; whoever fetches the file makes it known
      await a.want(200, a.raw("GET", `/v1/blobs/${second}`));
      await pause(300);
      await s.admin("POST", "/admin/test/later", { days: 3 });
      for (const id of [first, second]) await a.want(200, a.raw("GET", `/v1/blobs/${id}`));
    } finally {
      await s.stop();
    }
  });

  it("a file deleted while it still comes in leaves nothing behind", async () => {
    const s = await Server.start({ vars: { MAX_BLOB_MB: "4" } });
    try {
      const a = await joined(s, "host_one");
      const data = randomData(3_000_000);
      const id = (await a.do("POST", "/v1/blobs", { size: data.length })).json.id;
      const r = await begin(s, a, `/v1/blobs/${id}`, data, 1_300_000);
      await a.want(200, a.do("DELETE", `/v1/blobs/${id}`));
      r.end(data.subarray(1_300_000));
      await pause(700);
      const m = await s.filesMeter();
      assert.deepEqual([m.blobs, m.chunks], [0, 0]);
    } finally {
      await s.stop();
    }
  });

  it("the service restarts in the middle of a file and the phone never comes back: the bytes go", async () => {
    const s = await Server.start({ vars: { MAX_BLOB_MB: "4" } });
    try {
      const a = await joined(s, "host_one");
      const data = randomData(3_000_000);
      const id = (await a.do("POST", "/v1/blobs", { size: data.length })).json.id;
      const r = await begin(s, a, `/v1/blobs/${id}`, data, 1_300_000);
      await s.restart();
      r.destroy();
      const m = await s.filesMeter();
      assert.ok(m.chunks <= m.blobs * 3 && (m.chunks === 0 || m.blobs === 1), "stored bytes are written down: " + JSON.stringify(m));
      await s.admin("POST", "/admin/test/tidy", { days: 3 });
      const z = await s.filesMeter();
      assert.deepEqual([z.blobs, z.chunks], [0, 0]);
    } finally {
      await s.stop();
    }
  });
});

describe("addresses that are damaged", () => {
  it("a person gets words, a program an error; never a fault of the service", async () => {
    const s = await Server.start({ vars: { NAME: "Loom" } });
    try {
      const p = new Phone(s);
      const page = await p.do("GET", "/%23h=relay.example&c=abc", undefined, { Accept: "text/html,application/xhtml+xml" });
      assert.equal(page.status, 404);
      assert.ok(page.bytes.toString().includes("This page opens invitations"));
      assert.equal((await p.do("GET", "/anything")).json.error, "not_found");
      const a = await joined(s, "host_one");
      assert.equal((await a.do("GET", "/v1/keys/%E0%A4%A")).status, 404);
    } finally {
      await s.stop();
    }
  });
});

describe("tables", () => {
  const table = async (s: Server, kind: string, people: number, vars: object = { clock: 0 }) => {
    const all: Phone[] = [];
    for (let i = 0; i < people; i++) all.push(await joined(s, `guest_${i}`));
    const rm = (await all[0]!.do("POST", "/v1/rooms", { kind, ...vars })).json;
    const path = `/v1/rooms/${rm.id}`;
    for (const p of all.slice(1)) await p.want(200, p.do("POST", `${path}/join`, { secret: rm.secret }));
    return { all, id: rm.id as string, path };
  };

  it("left on one phone: the person's other phone hears it, the first is not told what it did itself", async () => {
    const s = await Server.start();
    try {
      const { all: [a, b], id, path } = await table(s, "beads", 2);
      const second = new Phone(s);
      await second.want(200, second.addTo(a!.account, false, a!.recovery));
      for (const p of [a!, second, b!]) await p.connect();
      await a!.want(200, a!.do("POST", `${path}/start`, none));
      await pause(200);
      for (const p of [a!, second, b!]) p.take("room");
      await a!.want(200, a!.do("POST", `${path}/leave`, none));
      const told = (await second.next("room")).room;
      assert.deepEqual([told.id, told.left, told.you], [id, true, -1]);
      assert.equal((await b!.next("room")).room.status, "done");
      assert.deepEqual(a!.take("room"), []);
      // the last one goes: the table ends, and that person's other phones hear it, too
      const bs = new Phone(s);
      await bs.want(200, bs.addTo(b!.account, false, b!.recovery));
      await bs.connect();
      await bs.next("wake");
      await b!.want(200, b!.do("POST", `${path}/leave`, none));
      assert.equal((await bs.next("room")).room.left, true);
      assert.equal((await s.stats()).rooms, 0);
    } finally {
      await s.stop();
    }
  });

  it("an account deleted during a game does not come back with its result", async () => {
    const s = await Server.start();
    try {
      const { all: [a, b, c], path } = await table(s, "words", 3);
      await a!.want(200, a!.do("POST", `${path}/start`, none));
      await c!.want(200, c!.do("DELETE", "/v1/accounts/me"));
      for (const p of [a!, b!]) await p.want(200, p.do("POST", `${path}/action`, { action: { type: "stop" } }));
      const end = (await a!.do("GET", path)).json;
      assert.equal(end.status, "done");
      assert.ok(!JSON.stringify(end).includes(c!.account));
      assert.deepEqual((await a!.do("GET", "/v1/duels")).json.duels.map((d: any) => d.with), [b!.account]);
    } finally {
      await s.stop();
    }
  });

  it("who still guesses is not nudged and not stopped; who has done nothing for so long is", async () => {
    const s = await Server.start({ vars: { NUDGE_AFTER_MS: "2400" } });
    try {
      const { all: [a, b, c], path } = await table(s, "words", 3);
      await a!.want(200, a!.do("POST", `${path}/start`, none));
      await a!.want(200, a!.do("POST", `${path}/action`, { action: { type: "stop" } }));
      await pause(1600);
      await b!.want(200, b!.do("POST", `${path}/action`, { action: { type: "guess", word: "about" } }));
      await pause(1000); // c has done nothing for longer than the limit, b has
      assert.equal((await a!.do("GET", path)).json.canPlayFor, true);
      const v = (await a!.do("POST", `${path}/playFor`, none)).json;
      assert.deepEqual(v.game.players.map((p: any) => p.done), [true, false, true]);
      assert.equal((await a!.do("GET", path)).json.canNudge, undefined, "b has moved a moment ago");
      await pause(1700);
      const w = (await a!.do("GET", path)).json;
      assert.equal(w.canNudge, true);
      await a!.want(200, a!.do("POST", `${path}/nudge`, none));
      const told = (await b!.do("GET", path)).json;
      assert.ok(told.nudged === 1 && told.nudgeAt > 0 && told.turnAt > 0, JSON.stringify(told));
      assert.equal((await c!.do("GET", path)).json.turnAt, undefined);
    } finally {
      await s.stop();
    }
  });

  it("a stored table that cannot be read harms nobody", async () => {
    const s = await Server.start();
    try {
      const { all: [a, b], path } = await table(s, "beads", 2);
      for (const [i, text] of [JSON.stringify({ id: "damaged-1", kind: "beads", status: "playing" }), "{ not even", JSON.stringify({ id: "damaged-3", seats: "none" })].entries()) {
        await s.admin("POST", "/admin/test/damage", { id: `damaged-${i + 1}`, text });
      }
      await s.admin("POST", "/admin/test/forget");
      await b!.connect();
      assert.equal((await b!.next("room")).room.status, "lobby");
      await a!.want(200, a!.do("POST", `${path}/start`, none));
      assert.equal((await a!.do("GET", "/v1/rooms")).json.rooms.length, 1);
    } finally {
      await s.stop();
    }
  });

  it("ten open tables, a full table, computers alone, a host who leaves in the middle", async () => {
    const s = await Server.start();
    try {
      const { all: [a, b, c], path } = await table(s, "words", 3);
      for (let i = 0; i < 9; i++) await a!.want(200, a!.do("POST", "/v1/rooms", { kind: "beads" }));
      await a!.fails(409, "too_many_rooms", "POST", "/v1/rooms", { kind: "beads" });
      await a!.want(200, a!.do("POST", `${path}/start`, none));
      await a!.want(200, a!.do("POST", `${path}/leave`, none));
      const v = (await b!.do("GET", path)).json;
      assert.deepEqual([v.status, v.host], ["playing", 1], "the next person leads the table");
      for (const p of [b!, c!]) await p.want(200, p.do("POST", `${path}/action`, { action: { type: "stop" } }));
      await b!.want(200, b!.do("POST", `${path}/rematch`, none));
      const full = await table2(s);
      await full.p.fails(409, "room_full", "POST", `${full.path}/addBot`, none);
      const before = (await s.stats()).rooms;
      await full.p.want(200, full.p.do("POST", `${full.path}/leave`, none));
      assert.equal((await s.stats()).rooms, before - 1, "computers do not play on alone");
    } finally {
      await s.stop();
    }
  });
  const table2 = async (s: Server) => {
    const p = await joined(s, "with_computers");
    const rm = (await p.do("POST", "/v1/rooms", { kind: "beads", clock: 0 })).json;
    await p.want(200, p.do("POST", `/v1/rooms/${rm.id}/addBot`, none));
    return { p, path: `/v1/rooms/${rm.id}` };
  };
});

describe("the half that opens a person's own copy", () => {
  const half = (n: number) => b64(new Uint8Array(32).fill(n));
  const proof = (n: number) => b64(new Uint8Array(32).fill(100 + n));
  const ok = async (r: ReturnType<Phone["do"]>) => {
    const x = await r;
    assert.equal(x.status, 200, x.bytes.toString());
    return x;
  };

  it("comes for the right code only, and is gone for good after ten wrong ones", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "host_one");
      const id = (await ok(a.do("POST", "/v1/halves", { proof: proof(1), half: half(1) }))).json.id;
      const fresh = new Phone(s); // no account: a new phone after the old one was lost
      for (let left = 9; left > 0; left--) {
        const r = await fresh.fails(403, "wrong_code", "POST", `/v1/halves/${id}/open`, { proof: proof(2) });
        assert.equal(r.json.detail.left, left);
      }
      assert.equal((await a.do("GET", `/v1/halves/${id}`)).json.left, 1, "the old phone sees that somebody tries");
      assert.equal((await ok(fresh.do("POST", `/v1/halves/${id}/open`, { proof: proof(1) }))).json.half, half(1));
      assert.equal((await a.do("GET", `/v1/halves/${id}`)).json.left, 10, "the right code starts the count again");
      for (let left = 9; left >= 0; left--) assert.equal((await fresh.fails(403, "wrong_code", "POST", `/v1/halves/${id}/open`, { proof: proof(3) })).json.detail.left, left);
      await fresh.fails(404, "not_found", "POST", `/v1/halves/${id}/open`, { proof: proof(1) });
      await a.fails(404, "not_found", "GET", `/v1/halves/${id}`);
    } finally {
      await s.stop();
    }
  });

  it("belongs to its account: others neither see nor remove it, a new code leaves the old one until it is written down, and it goes with the account", async () => {
    const s = await Server.start();
    try {
      const [a, b] = [await joined(s, "host_one"), await joined(s, "guest_one")];
      const put = async (n: number) => (await ok(a.do("POST", "/v1/halves", { proof: proof(n), half: half(n) }))).json.id as string;
      const open = (id: string, n: number) => new Phone(s).do("POST", `/v1/halves/${id}/open`, { proof: proof(n) });
      const one = await put(1), two = await put(2);
      await b.fails(404, "not_found", "GET", `/v1/halves/${one}`);
      await ok(b.do("DELETE", "/v1/halves"));
      assert.equal((await open(one, 1)).json.half, half(1), "still there, and so is the newer one");
      await ok(a.do("DELETE", `/v1/halves?but=${two}`));
      assert.equal((await open(one, 1)).status, 404);
      assert.equal((await open(two, 2)).json.half, half(2));
      await put(3); await put(4); await put(5);
      assert.equal((await open(two, 2)).status, 404, "three of an account stay, the newest");
      const last = await put(6);
      for (const [name, body] of [["proof", { proof: "AAAA", half: half(1) }], ["half", { proof: proof(1), half: "AAAA" }]] as const) await a.fails(400, name, "POST", "/v1/halves", body);
      await new Phone(s).fails(401, "unauthorized", "POST", "/v1/halves", { proof: proof(1), half: half(1) });
      await ok(a.do("DELETE", "/v1/accounts/me"));
      assert.equal((await open(last, 6)).status, 404);
    } finally {
      await s.stop();
    }
  });
});
