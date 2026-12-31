// Open sign-up protection, the quota guard, TURN,
// the admin door, state that survives the object being evicted, and alarms.
import { describe, it } from "node:test";
import { createHash } from "node:crypto";
import assert from "node:assert/strict";
import { ADMIN, Phone, Server, b64, joined, randomData, solve, fastClock } from "./harness.ts";
import { migrations } from "../src/schema.ts";

const withIp = (p: Phone, ip: string): Phone => {
  const raw = p.raw.bind(p);
  p.raw = (m, path, body, headers = {}) => raw(m, path, body, { "x-test-ip": ip, ...headers });
  return p;
};
const phoneAt = (s: Server, ip: string): Phone => withIp(new Phone(s), ip);

describe("the stored data", () => {
  // The service in use has done these steps already. A change in one of them, or a new one between them, would stop it:
  // that happened on 24 December 2026. New steps go to the end, and their fingerprint goes to the end of this list.
  it("database steps that are in use never change", () => {
    const now = migrations.map((s) => createHash("sha256").update(s).digest("hex").slice(0, 16));
    assert.deepEqual(now, ["da8747db8412c24f", "3a01dc32df7ea206", "5918db4a9b5d7650", "f6c36b9f9e536f5a", "fc6ba113f9ca7a26", "5cdb822a7f6ed0fc", "48e626ae9f1727a9", "22a50ba447b1f486", "253040bd2e5b032d", "d8fbf6bd0c8408b0", "a03b27b303210120"]);
  });
});

describe("sign-up protection", () => {
  it("proof of work: required, checked, single use, bound to the address", async () => {
    const s = await Server.start({ vars: { POW_DIFFICULTY: "10" } });
    try {
      const info = (await new Phone(s).do("GET", "/v1/server")).json;
      assert.equal(info.openSignup, true);
      assert.equal(info.powDifficulty, 10);
      const p = phoneAt(s, "203.0.113.5");
      const c = (await p.do("GET", "/v1/accounts/challenge")).json;
      assert.equal(c.difficulty, 10);
      assert.ok(c.nonce && c.expires > Date.now());
      await p.fails(403, "pow_required", "POST", "/v1/accounts", signupBody(p, "guest_one"));
      const bad = { nonce: c.nonce, solution: "x-not-a-solution" };
      assert.equal(await p.register("guest_one", "", bad), 403);
      assert.equal(p.header.get("content-type")?.includes("json"), true);
      const good = { nonce: c.nonce, solution: solve(c.nonce, "guest_one", 10) };
      // Another address cannot use this nonce.
      const other = phoneAt(s, "203.0.113.99");
      assert.equal(await other.register("guest_one", "", good), 403);
      // The solution is for this handle only.
      assert.equal(await p.register("guest_two", "", good), 403);
      assert.equal(await p.register("guest_one", "", good), 200);
      // And a nonce is spent once.
      const p2 = phoneAt(s, "203.0.113.5");
      assert.equal(await p2.register("guest_one_b", "", good), 403);
      const c2 = (await p2.do("GET", "/v1/accounts/challenge")).json;
      assert.equal(await p2.register("guest_one_b", "", { nonce: c2.nonce, solution: solve(c2.nonce, "guest_one_b", 10) }), 200);
    } finally {
      await s.stop();
    }
  });

  it("difficulty 0 needs no work", async () => {
    const s = await Server.start();
    try {
      const p = phoneAt(s, "203.0.113.5");
      assert.equal((await p.do("GET", "/v1/accounts/challenge")).json.difficulty, 0);
      assert.equal(await p.register("guest_one"), 200);
    } finally {
      await s.stop();
    }
  });

  it("an address may sign up only a few times a day, also after a restart or eviction", async () => {
    const s = await Server.start({ vars: { NO_LIMITS: "false", SIGNUP_PER_ADDRESS_PER_DAY: "2" } });
    try {
      const ip = "198.51.100.7";
      assert.equal(await phoneAt(s, ip).register("guest_one"), 200);
      assert.equal(await phoneAt(s, ip).register("guest_two"), 200);
      const third = phoneAt(s, ip);
      await third.fails(429, "signup_today", "POST", "/v1/accounts", signupBody(third, "guest_three"));
      assert.equal(third.header.get("Retry-After"), "30");
      await s.admin("POST", "/admin/test/forget"); // as if evicted: the count lives in storage
      assert.equal(await phoneAt(s, ip).register("guest_three"), 429);
      await s.restart();
      assert.equal(await phoneAt(s, ip).register("guest_three"), 429);
      assert.equal(await phoneAt(s, "198.51.100.8").register("guest_three"), 200); // others are not affected
      // IPv6: a whole /64 is one address.
      assert.equal(await phoneAt(s, "2001:db8:1:2::1").register("guest_four"), 200);
      assert.equal(await phoneAt(s, "2001:db8:1:2:aaaa::2").register("guest_five"), 200);
      assert.equal(await phoneAt(s, "2001:db8:1:2:bbbb::3").register("guest_six"), 429);
    } finally {
      await s.stop();
    }
  });

  it("one account cannot use up the day of everybody, also after an eviction", async () => {
    const s = await Server.start({ vars: { NO_LIMITS: "false", SENDER_PER_DAY: "60" } });
    try {
      const a = phoneAt(s, "198.51.100.1");
      const b = phoneAt(s, "198.51.100.2");
      assert.equal(await a.register("guest_one"), 200);
      assert.equal(await b.register("guest_two"), 200);
      const pack = (from: Phone, to: Phone, n: number, tag: string) => ({ envelopes: Array.from({ length: n }, (_, i) => from.env(`guid-${tag}-${i}`, to, "x")) });
      await a.want(200, a.do("POST", "/v1/messages", pack(a, b, 50, "one")));
      await a.fails(507, "quota_exceeded", "POST", "/v1/messages", pack(a, b, 11, "two")); // all or nothing
      await s.admin("POST", "/admin/test/forget"); // the count is kept in storage
      await a.fails(507, "quota_exceeded", "POST", "/v1/messages", pack(a, b, 11, "two"));
      await a.want(200, a.do("POST", "/v1/messages", pack(a, b, 10, "three")));
      await a.fails(507, "quota_exceeded", "POST", "/v1/messages", pack(a, b, 1, "four"));
      await b.want(200, b.do("POST", "/v1/messages", pack(b, a, 5, "five"))); // others are not affected
    } finally {
      await s.stop();
    }
  });

  it("the message store has a limit and takes messages again once it is emptied", async () => {
    const s = await Server.start({ vars: { MAIL_QUOTA_BYTES: "3000000" } });
    try {
      const a = await joined(s, "guest_one");
      const b = await joined(s, "guest_two");
      const big = "x".repeat(200_000);
      let sent = 0;
      while (sent < 40) {
        const r = await a.do("POST", "/v1/messages", { envelopes: [a.env(`guid-big-${sent}`, b, big)] });
        if (r.status === 507) break;
        assert.equal(r.status, 200);
        sent++;
      }
      assert.ok(sent > 5 && sent < 40, `${sent} were taken`);
      await b.want(200, b.do("DELETE", "/v1/accounts/me")); // everything waiting for this account goes
      const c = await joined(s, "guest_three");
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-after", c, "x")] }));
    } finally {
      await s.stop();
    }
  });

  it("one account can hold a quarter of the file store at most", async () => {
    const s = await Server.start({ vars: { BLOB_QUOTA_BYTES: "4000000" } });
    try {
      const a = await joined(s, "guest_one");
      const b = await joined(s, "guest_two");
      await a.want(200, a.do("POST", "/v1/blobs", { size: 900_000 }));
      await a.fails(507, "quota_exceeded", "POST", "/v1/blobs", { size: 200_000 });
      await a.want(200, a.do("POST", "/v1/blobs", { size: 100_000 }));
      await b.want(200, b.do("POST", "/v1/blobs", { size: 900_000 }));
    } finally {
      await s.stop();
    }
  });

  it("the account ceiling closes sign-up, but an owner invitation still works", async () => {
    const s = await Server.start({ vars: { ACCOUNT_CEILING: "2" } });
    try {
      await joined(s, "guest_one");
      await joined(s, "guest_two");
      const x = new Phone(s);
      await x.fails(403, "signup_full", "POST", "/v1/accounts", signupBody(x, "guest_three"));
      assert.equal((await x.do("GET", "/v1/server")).json.openSignup, false);
      const code = await s.invite(true);
      assert.equal(await x.register("guest_three", code), 200);
      assert.equal((await s.stats()).accounts, 3);
    } finally {
      await s.stop();
    }
  });

  it("an invitation still connects two people when sign-up is open", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one");
      const code = (await a.do("POST", "/v1/invites")).json.code;
      await joined(s, "guest_two", code);
      await new Phone(s).fails(403, "invite_invalid", "POST", "/v1/accounts", { ...signupBody(new Phone(s), "guest_x"), invite: "wrong" });
    } finally {
      await s.stop();
    }
  });
});

function signupBody(p: Phone, handle: string): Record<string, unknown> {
  return { handle, identityKey: b64(new Uint8Array(33).fill(5)), recoveryKey: b64(p.recovery.spki), device: p.deviceBody() };
}

describe("file quota guard", () => {
  it("refuses new uploads once the store is full", async () => {
    const s = await Server.start({ vars: { BLOB_QUOTA_BYTES: "2500000", MAX_BLOB_MB: "1" } });
    try {
      const a = await joined(s, "guest_one");
      const b = await joined(s, "guest_two");
      const c = await joined(s, "guest_three");
      const d = await joined(s, "guest_four");
      const id = (await a.do("POST", "/v1/blobs", { size: 1_000_000 })).json.id;
      await b.want(200, b.do("POST", "/v1/blobs", { size: 1_000_000 }));
      await c.fails(507, "quota_exceeded", "POST", "/v1/blobs", { size: 1_000_000 });
      await c.want(200, c.do("POST", "/v1/blobs", { size: 400_000 })); // still fits
      await a.want(200, a.do("DELETE", `/v1/blobs/${id}`));
      await d.want(200, d.do("POST", "/v1/blobs", { size: 1_000_000 })); // room again
      assert.equal(typeof (await s.stats()).blobBytes, "number");
    } finally {
      await s.stop();
    }
  });

  it("deleting an account removes its files from the file objects", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one");
      const id = (await a.do("POST", "/v1/blobs", { size: 5000 })).json.id;
      await a.want(200, a.raw("PATCH", `/v1/blobs/${id}`, randomData(5000), { "Upload-Offset": "0" }));
      assert.equal((await s.filesMeter()).blobs, 1);
      await a.want(200, a.do("DELETE", "/v1/accounts/me"));
      for (let i = 0; i < 50 && (await s.filesMeter()).blobs > 0; i++) await new Promise((r) => setTimeout(r, 50));
      assert.equal((await s.filesMeter()).blobs, 0);
    } finally {
      await s.stop();
    }
  });
});

describe("TURN", () => {
  it("answers with STUN only when no secrets are set", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one");
      const t = (await a.do("GET", "/v1/turn")).json;
      assert.deepEqual(t.urls, ["stun:stun.cloudflare.com:3478"]);
      assert.equal(t.username, "");
    } finally {
      await s.stop();
    }
  });

  it("hands out Cloudflare credentials, counts them, and stops at the monthly ceiling", async () => {
    const calls: { url: string; auth: string; body: string }[] = [];
    const s = await Server.start({
      secrets: { TURN_KEY_ID: "key-id", TURN_KEY_TOKEN: "key-token" },
      vars: { TURN_MONTHLY_GRANTS: "2" },
      outbound: async (r) => {
        calls.push({ url: r.url, auth: r.headers.get("authorization") ?? "", body: await r.text() });
        return Response.json({ iceServers: [{ urls: ["stun:stun.cloudflare.com:3478"] }, { urls: ["turn:turn.cloudflare.com:3478?transport=udp", "turns:turn.cloudflare.com:443?transport=tcp"], username: "u-1", credential: "c-1" }] });
      },
    });
    try {
      const a = await joined(s, "guest_one");
      const b = await joined(s, "guest_two");
      const c = await joined(s, "guest_three");
      assert.equal((await (await fetch(s.url + "/v1/server")).json() as { turn: boolean }).turn, true);
      const t = (await a.do("GET", "/v1/turn")).json;
      assert.equal(t.username, "u-1");
      assert.equal(t.credential, "c-1");
      assert.equal(t.urls.length, 3);
      assert.equal(t.urls[0], "stun:stun.cloudflare.com:3478");
      assert.ok(t.ttl > 0);
      assert.equal(calls.length, 1);
      assert.equal(calls[0]!.url, "https://rtc.live.cloudflare.com/v1/turn/keys/key-id/credentials/generate-ice-servers");
      assert.equal(calls[0]!.auth, "Bearer key-token");
      assert.equal(JSON.parse(calls[0]!.body).ttl, 3600);
      await a.do("GET", "/v1/turn"); // served from the account's cache: no new grant
      assert.equal(calls.length, 1);
      assert.equal((await b.do("GET", "/v1/turn")).json.username, "u-1");
      assert.equal((await s.stats()).turnGrants, 2);
      const over = (await c.do("GET", "/v1/turn")).json; // the ceiling is two
      assert.equal(over.username, "");
      assert.deepEqual(over.urls, ["stun:stun.cloudflare.com:3478"]);
      assert.equal(calls.length, 2);
      // The app's settings say whether a relay is there: used up for the month counts as none.
      assert.equal((await (await fetch(s.url + "/v1/server")).json() as { turn: boolean }).turn, false);
      await s.restart(); // the counter is stored
      assert.equal((await (await joined(s, "guest_four")).do("GET", "/v1/turn")).json.username, "");
      assert.equal(calls.length, 2);
    } finally {
      await s.stop();
    }
  });

  it("falls back to STUN when Cloudflare fails", async () => {
    const s = await Server.start({ secrets: { TURN_KEY_ID: "k", TURN_KEY_TOKEN: "t" }, outbound: () => new Response("no", { status: 500 }) });
    try {
      assert.equal((await (await fetch(s.url + "/v1/server")).json() as { turn: boolean }).turn, true);
      const t = (await (await joined(s, "guest_one")).do("GET", "/v1/turn")).json;
      assert.equal(t.username, "");
      assert.equal(t.urls.length, 1);
    } finally {
      await s.stop();
    }
  });
});

describe("admin", () => {
  it("is off without the secret", async () => {
    const s = await Server.start({ secrets: { ADMIN_TOKEN: "" } });
    try {
      const r = await fetch(s.url + "/admin/stats", { headers: { Authorization: `Bearer ${ADMIN}` } });
      assert.equal(r.status, 404);
    } finally {
      await s.stop();
    }
  });

  it("needs the token, and does invite, list, remove and statistics", async () => {
    const s = await Server.start();
    try {
      for (const h of [{} as Record<string, string>, { Authorization: "Bearer wrong" }, { Authorization: ADMIN }, { Authorization: `Bearer ${ADMIN}x` }]) {
        assert.equal((await fetch(s.url + "/admin/stats", { headers: h })).status, 401);
      }
      // The caller cannot reach it by forging the internal header.
      const forged = await fetch(s.url + "/admin/stats", { headers: { "x-relay-admin": "1" } });
      assert.equal(forged.status, 401);
      const inv = await s.admin("POST", "/admin/invite", { uses: 2, days: 3, admin: false });
      assert.equal(inv.status, 200);
      assert.ok(inv.json.code);
      const a = await joined(s, "guest_one", inv.json.code);
      await joined(s, "guest_two", inv.json.code);
      await new Phone(s).fails(403, "invite_invalid", "POST", "/v1/accounts", { ...signupBody(new Phone(s), "guest_three"), invite: inv.json.code });
      const list = await s.admin("GET", "/admin/accounts");
      assert.equal(list.json.accounts.length, 2);
      assert.equal((await s.stats()).accounts, 2);
      await a.fails(404, "not_found", "GET", "/v1/handles/guest_two");
      assert.equal((await s.admin("DELETE", "/admin/accounts/guest_two")).status, 200);
      assert.equal((await s.admin("DELETE", "/admin/accounts/guest_two")).status, 404);
      assert.equal((await s.stats()).accounts, 1);
      assert.equal((await s.admin("DELETE", `/admin/accounts/${a.account}`)).status, 200);
      await a.fails(401, "unauthorized", "GET", "/v1/accounts/me");
      assert.equal((await s.stats()).accounts, 0);
    } finally {
      await s.stop();
    }
  });
});

describe("hibernation and alarms", () => {
  it("answers ping without waking the object", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one");
      await a.connect();
      await a.next("idle");
      const got = new Promise<string>((res) => a.ws!.addEventListener("message", (e) => String(e.data) === "pong" && res("pong")));
      a.ws!.send("ping");
      assert.equal(await Promise.race([got, new Promise((r) => setTimeout(() => r("none"), 3000))]), "pong");
      a.close();
    } finally {
      await s.stop();
    }
  });

  it("a connected phone keeps receiving after the object forgot its memory", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one");
      const b = await joined(s, "guest_two");
      await b.connect();
      await b.next("idle");
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-0001", b, "one")] }));
      const f1 = await b.next("msgs");
      await s.admin("POST", "/admin/test/forget"); // in-memory state gone, sockets and storage kept
      b.ack(f1.msgs);
      await b.next("idle");
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-0002", b, "two")] }));
      const f2 = await b.next("msgs");
      assert.equal(Buffer.from(f2.msgs[0].body, "base64").toString(), "two");
      b.ack(f2.msgs);
      await b.next("idle");
      // The page counter in the socket survives too: a full page is held back until acknowledged.
      for (let i = 0; i < 60; i++) await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env(`guid-b-${String(i).padStart(4, "0")}`, b, String(i))] }));
      let seen = 0;
      while (seen < 60) {
        const f = await b.next("msgs");
        assert.ok(f.msgs.length <= 50);
        seen += f.msgs.length;
        b.ack(f.msgs);
      }
      b.close();
    } finally {
      await s.stop();
    }
  });

  it("a game with computer players finishes even if the object is restarted in between", async () => {
    const s = await Server.start({ vars: { ...fastClock, BOT_DELAY_MS: "40" } });
    try {
      const a = await joined(s, "guest_one");
      const b = await joined(s, "guest_two");
      let rm = (await a.do("POST", "/v1/rooms", { kind: "ludo", quick: true })).json;
      const path = `/v1/rooms/${rm.id}`;
      await b.want(200, b.do("POST", `${path}/join`, { secret: rm.secret }));
      await a.want(200, a.do("POST", `${path}/addBot`, {}));
      await a.want(200, a.do("POST", `${path}/start`, {}));
      await new Promise((r) => setTimeout(r, 300));
      await s.restart(); // the alarm is stored with the object
      const end = Date.now() + 120_000;
      while (rm.status !== "done") {
        assert.ok(Date.now() < end, "the game stalled after the restart");
        await new Promise((r) => setTimeout(r, 100));
        rm = (await a.do("GET", path)).json;
        if (rm.resting) await a.want(200, a.do("POST", `${path}/back`, {})); // nobody moves: the table rests until one is back
      }
    } finally {
      await s.stop();
    }
  });

  it("a new connection replaces the old one with close code 1001", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one");
      await a.connect();
      await a.next("idle");
      const first = a.ws!;
      let code = 0;
      first.addEventListener("close", (e) => (code = e.code));
      await a.connect();
      await a.next("idle");
      // The server sent its close frame at once: the old socket is closing, and when it ends the code is 1001.
      for (let i = 0; i < 50 && first.readyState === 1; i++) await new Promise((r) => setTimeout(r, 50));
      assert.ok(first.readyState >= 2, "the old connection was kept");
      assert.equal(a.ws!.readyState, 1);
      a.close();
      await new Promise((r) => setTimeout(r, 300));
      assert.ok(code === 0 || code === 1001, String(code));
      a.close();
    } finally {
      await s.stop();
    }
  });
});
