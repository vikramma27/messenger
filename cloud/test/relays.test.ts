// The relays for calls: which one a phone is given, how each is counted, and that nobody else hears of the secrets. All providers are pretended.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "node:net";
import { createHmac } from "node:crypto";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { Server, joined } from "./harness.ts";
import { EXPRESS_URLS, checkExpress, checkMetered } from "../src/checks.ts";

// The try-out runs in plain Node, beside deploy.mjs: it has no types of its own.
interface Said { type: number; found: Map<number, Buffer>; code: number; end: number }
interface TryOut {
  message(type: number, attributes: Buffer[], key?: Buffer, id?: Buffer): Buffer;
  read(data: Buffer): Said | null;
  signingKey(user: string, realm: string, password: string): Buffer;
  tryRelay(host: string, port: number, user: string, password: string, wait?: number): Promise<string>;
}
const { message, read, signingKey, tryRelay } = (await import(new URL("../relaytry.mjs", import.meta.url).href)) as TryOut;

const here = dirname(fileURLToPath(import.meta.url));
const pretend = (what: string): string => `fixed-${what}`; // no real name or password of any relay
const EXPRESS = { EXPRESSTURN_USERNAME: pretend("name"), EXPRESSTURN_PASSWORD: pretend("password") };
const METERED = { METERED_SECRET_KEY: "metered-secret" };
const HOST = { METERED_HOST: "calls.metered.example" };
const RESERVE_URLS = ["turn:relay.example:80", "turn:relay.example:80?transport=tcp", "turn:relay.example:443", "turns:relay.example:443?transport=tcp"];
const STUN = ["stun:stun.cloudflare.com:3478"];

/** Metered as its documents describe it. */
function metered(use: { quotaInGB: number; usageInGB: number } | null = { quotaInGB: 0.5, usageInGB: 0.01 }) {
  const asked: { method: string; url: string; body: string }[] = [];
  const answers = { ok: true, n: 0 };
  return {
    asked, answers,
    made: () => asked.filter((x) => x.method === "POST").length,
    outbound: async (r: Request): Promise<Response> => {
      const u = new URL(r.url);
      asked.push({ method: r.method, url: r.url, body: await r.text() });
      if (u.pathname === "/api/v1/turn/credentials" && u.searchParams.get("apiKey") === "one-key") return Response.json(["stun:stun.example:80", ...RESERVE_URLS].map((urls) => ({ urls, username: `m-${answers.n}`, credential: `p-${answers.n}` })));
      if (u.searchParams.get("secretKey") !== "metered-secret") return Response.json({ error: "Invalid API Key" }, { status: 401 });
      if (u.pathname === "/api/v1/turn/current_usage") return use ? Response.json({ ...use, overageInGB: 0 }) : new Response("no", { status: 500 });
      if (!answers.ok) return new Response("no", { status: 500 });
      answers.n++; // the real one gives the same name and password here as in its list (tried on 27 December 2026); here they differ, so that the test sees which are handed on
      return Response.json({ username: pretend("nothing"), password: pretend("nothing"), expiryInSeconds: 172800, label: "calls", apiKey: "one-key" });
    },
  };
}

describe("relays for calls", () => {
  it("gives ExpressTURN first, in the form the installed apps read, and counts it", async () => {
    let out = 0;
    const s = await Server.start({ secrets: { ...EXPRESS, TURN_KEY_ID: "k", TURN_KEY_TOKEN: "t" }, vars: { EXPRESS_MONTHLY_GRANTS: "2" }, outbound: () => { out++; return new Response("no", { status: 401 }); } });
    try {
      assert.equal(((await (await fetch(s.url + "/v1/server")).json()) as { turn: boolean }).turn, true);
      const a = await joined(s, "guest_one");
      const t = (await a.do("GET", "/v1/turn")).json;
      assert.deepEqual(Object.keys(t).sort(), ["credential", "ttl", "urls", "username"]);
      assert.deepEqual(t.urls, [...STUN, ...EXPRESS_URLS]);
      assert.equal(t.username, "fixed-name");
      assert.equal(t.credential, "fixed-password");
      assert.ok(t.ttl > 0);
      assert.equal(out, 0, "nobody has to be asked for it");
      await a.do("GET", "/v1/turn"); // the next call of the same phone within half an hour
      assert.equal(((await s.stats()) as unknown as { expressGrants: number }).expressGrants, 1);
      await (await joined(s, "guest_two")).do("GET", "/v1/turn");
      // The month is used up: the next relay in the list is tried, and refuses here.
      const over = (await (await joined(s, "guest_three")).do("GET", "/v1/turn")).json;
      assert.equal(over.username, "");
      assert.deepEqual(over.urls, STUN);
      assert.equal(out, 1);
      await s.restart();
      assert.equal((await (await joined(s, "guest_four")).do("GET", "/v1/turn")).json.username, "", "the count is stored");
    } finally {
      await s.stop();
    }
  });

  it("gives nothing to who is not signed in, and nothing when only one half is set", async () => {
    const s = await Server.start({ secrets: EXPRESS });
    try {
      const r = await fetch(s.url + "/v1/turn");
      assert.equal(r.status, 401);
      assert.ok(!(await r.text()).includes("fixed-"));
      assert.ok(!(await (await fetch(s.url + "/v1/server")).text()).includes("fixed-"));
      const said = JSON.stringify((await s.admin("GET", "/admin/integrations")).json);
      assert.ok(!said.includes("fixed-"), "not even the operator's page repeats it");
      assert.ok(!JSON.stringify((await s.admin("GET", "/admin/stats")).json).includes("fixed-"));
    } finally {
      await s.stop();
    }
    const half = await Server.start({ secrets: { EXPRESSTURN_USERNAME: "fixed-name" } });
    try {
      assert.equal(((await (await fetch(half.url + "/v1/server")).json()) as { turn: boolean }).turn, false);
      assert.equal((await (await joined(half, "guest_one")).do("GET", "/v1/turn")).json.username, "");
    } finally {
      await half.stop();
    }
  });

  it("the reserve is only given when it is asked for, was made ahead, and is not made anew for every call", async () => {
    const m = metered();
    const s = await Server.start({ secrets: { ...EXPRESS, ...METERED }, vars: HOST, outbound: m.outbound });
    try {
      const a = await joined(s, "guest_one");
      const first = (await a.do("GET", "/v1/turn")).json;
      assert.equal(first.username, "fixed-name");
      assert.ok(!first.urls.some((u: string) => u.includes("metered")), "an ordinary call never gets it: older apps cannot know that it is only for the voice");
      for (let i = 0; i < 50 && m.made() < 1; i++) await new Promise((r) => setTimeout(r, 20));
      assert.equal(m.made(), 1, "the first call of the day has it made ready");
      assert.deepEqual(JSON.parse(m.asked.find((x) => x.method === "POST")!.body), { expiryInSeconds: 172800, label: "calls" });
      assert.match(m.asked.find((x) => x.method === "POST")!.url, /^https:\/\/calls\.metered\.example\/api\/v1\/turn\/credential\?secretKey=/);
      const r = (await a.do("GET", "/v1/turn?reserve=1")).json;
      assert.deepEqual(r.urls, [...STUN, ...RESERVE_URLS]);
      assert.equal(r.username, "m-1");
      assert.equal(r.credential, "p-1");
      assert.ok(r.ttl > 40 * 3600, "it lasts longer than any call");
      assert.ok(!JSON.stringify(r).includes("metered-secret"));
      const b = await joined(s, "guest_two");
      assert.equal((await b.do("GET", "/v1/turn?reserve=1")).json.username, "m-1");
      await b.do("GET", "/v1/turn?reserve=1"); // the same call asks again
      assert.equal(m.made(), 1);
      assert.equal(((await s.stats()) as unknown as { reserveGrants: number }).reserveGrants, 2);
      await s.restart();
      assert.equal((await b.do("GET", "/v1/turn?reserve=1")).json.username, "m-1", "kept over a restart");
      assert.equal(m.made(), 1);
    } finally {
      await s.stop();
    }
  });

  it("on a new day the reserve is made before anybody calls", async () => {
    const m = metered();
    const s = await Server.start({ secrets: METERED, vars: HOST, outbound: m.outbound });
    try {
      const a = await joined(s, "guest_one");
      assert.equal(m.made(), 0);
      await s.admin("POST", "/admin/test/clock", { ms: 86400000 });
      await a.do("GET", "/v1/accounts/me");
      for (let i = 0; i < 50 && m.made() < 1; i++) await new Promise((r) => setTimeout(r, 20));
      assert.equal(m.made(), 1);
      assert.equal((await a.do("GET", "/v1/turn?reserve=1")).json.username, "m-1");
      assert.equal(m.made(), 1);
    } finally {
      await s.stop();
    }
  });

  it("the reserve stops at its count, when Metered says the month is nearly used up, and when Metered fails", async () => {
    const m = metered();
    const s = await Server.start({ secrets: METERED, vars: { ...HOST, RESERVE_MONTHLY_GRANTS: "1" }, outbound: m.outbound });
    try {
      assert.equal(((await (await fetch(s.url + "/v1/server")).json()) as { turn: boolean }).turn, false, "a reserve for the voice alone is no relay for every call");
      assert.equal((await (await joined(s, "guest_one")).do("GET", "/v1/turn?reserve=1")).json.username, "m-1");
      const over = (await (await joined(s, "guest_two")).do("GET", "/v1/turn?reserve=1")).json;
      assert.equal(over.username, "");
      assert.deepEqual(over.urls, STUN);
    } finally {
      await s.stop();
    }
    const used = metered({ quotaInGB: 0.5, usageInGB: 0.46 });
    const f = await Server.start({ secrets: METERED, vars: HOST, outbound: used.outbound });
    try {
      assert.equal((await (await joined(f, "guest_one")).do("GET", "/v1/turn?reserve=1")).json.username, "");
    } finally {
      await f.stop();
    }
    const gone = metered(null);
    gone.answers.ok = false;
    const g = await Server.start({ secrets: METERED, vars: HOST, outbound: gone.outbound });
    try {
      const a = await joined(g, "guest_one");
      const t = await a.do("GET", "/v1/turn?reserve=1");
      assert.equal(t.status, 200);
      assert.equal(t.json.username, "", "the call still gets the direct ways");
      await a.do("GET", "/v1/turn?reserve=1");
      assert.equal(gone.made(), 1, "not asked again and again");
      assert.equal(((await g.stats()) as unknown as { reserveGrants: number }).reserveGrants, 0);
      assert.match((await g.admin("GET", "/admin/integrations")).json.relayLastRefused, /reserve 500/);
    } finally {
      await g.stop();
    }
  });

  it("without the secrets the reserve is not offered", async () => {
    let out = 0;
    const s = await Server.start({ vars: HOST, outbound: () => { out++; return new Response("no"); } });
    try {
      const a = await joined(s, "guest_one");
      assert.equal((await a.do("GET", "/v1/turn")).json.username, "");
      assert.equal((await a.do("GET", "/v1/turn?reserve=1")).json.username, "");
      assert.equal(out, 0);
    } finally {
      await s.stop();
    }
  });
});

describe("the relays are tried before a deployment", () => {
  /** A relay that does what RFC 8656 says for the first two steps. */
  async function pretended(user: string, password: string, wrong = 1, old = 0): Promise<{ port: number; close: () => void }> {
    const at = (type: number, v: Buffer) => { const h = Buffer.alloc(4); h.writeUInt16BE(type, 0); h.writeUInt16BE(v.length, 2); return Buffer.concat([h, v, Buffer.alloc((4 - (v.length % 4)) % 4)]); };
    const no = (code = 1) => [at(9, Buffer.from([0, 0, 4, code])), at(0x14, Buffer.from("relay.test")), at(0x15, Buffer.from("nonce-1"))];
    const srv = createServer((c) => {
      c.on("error", () => undefined);
      c.on("data", (d: Buffer) => {
        const m = read(d);
        const sign = m?.found.get(8);
        if (!m || !sign) return c.write(message(0x0113, no()));
        const signed = Buffer.from(d.subarray(0, m.end - 24));
        if (old-- > 0) return c.write(message(0x0113, no(38)));
        const good = createHmac("sha1", signingKey(user, "relay.test", password)).update(signed).digest().equals(sign) && m.found.get(6)!.toString() === user;
        c.write(good ? message(0x0103, [at(0x16, Buffer.from([0, 1, 9, 9, 9, 9, 9, 9]))]) : message(0x0113, no(wrong)));
      });
    });
    await new Promise<void>((r) => srv.listen(0, "127.0.0.1", r));
    return { port: (srv.address() as { port: number }).port, close: () => srv.close() };
  }

  it("knows a good password from a wrong one and from a relay that is silent", async () => {
    const r = await pretended("fixed-name", "right");
    try {
      assert.equal(await tryRelay("127.0.0.1", r.port, "fixed-name", "right", 2000), "ok");
      assert.equal(await tryRelay("127.0.0.1", r.port, "fixed-name", "wrong", 2000), "refused");
      assert.equal(await tryRelay("127.0.0.1", r.port, "another", "right", 2000), "refused");
    } finally {
      r.close();
    }
    assert.equal(await tryRelay("127.0.0.1", r.port, "fixed-name", "right", 500), "silent");
    const e = await pretended("fixed-name", "right", 38); // what ExpressTURN really answers to a wrong password: 438
    try {
      assert.equal(await tryRelay("127.0.0.1", e.port, "fixed-name", "right", 2000), "ok");
      assert.equal(await tryRelay("127.0.0.1", e.port, "fixed-name", "wrong", 2000), "refused");
    } finally {
      e.close();
    }
    const twice = await pretended("fixed-name", "right", 38, 2); // and it said 438 to the right one too, now and then
    try {
      assert.equal(await tryRelay("127.0.0.1", twice.port, "fixed-name", "right", 2000), "ok");
    } finally {
      twice.close();
    }
  });

  it("says what is wrong in plain words and never holds a deployment back", async () => {
    const answer = (status: number, body: unknown) => async () => ({ ok: status < 300, status, json: async () => body });
    assert.equal(checkExpress(undefined, undefined).state, "off");
    assert.match(checkExpress("name", undefined).say, /Only EXPRESSTURN_USERNAME/);
    assert.equal(checkExpress("name", "word", "ok").state, "ok");
    for (const x of [checkExpress("name", undefined), checkExpress("name", "word", "refused"), checkExpress("name", "word", "silent")]) assert.equal(x.state, "weak");
    assert.equal((await checkMetered("h.example", undefined, answer(200, {}))).state, "off");
    assert.equal((await checkMetered("", "key", answer(200, {}))).state, "weak");
    assert.match((await checkMetered("h.example", "key", answer(200, { quotaInGB: 0.5, usageInGB: 0.12 }))).say, /120 of 500 MB/);
    const refused = await checkMetered("h.example", "the-key", answer(401, {}));
    assert.equal(refused.state, "weak");
    assert.ok(!refused.say.includes("the-key"));
    assert.equal((await checkMetered("h.example", "key", async () => { throw new Error("offline"); })).state, "weak");
  });

  it("the secrets are handed through to the service", () => {
    const flow = readFileSync(join(here, "../../.github/workflows/service.yml"), "utf8");
    const deploy = readFileSync(join(here, "../deploy.mjs"), "utf8");
    for (const k of ["EXPRESSTURN_USERNAME", "EXPRESSTURN_PASSWORD", "METERED_SECRET_KEY"]) {
      assert.ok(flow.includes(`${k}: \${{ secrets.${k} }}`), k);
      assert.ok(deploy.includes(`"${k}"`), k);
    }
  });
});
