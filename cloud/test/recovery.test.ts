// Recovery of the service: the locked backup and its restore into a service made from nothing,
// the checks of the optional parts, and a log that never holds what a person sent.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { ADMIN, Phone, Server, authText, b64, joined, sign } from "./harness.ts";
import { lock, newOwnerKeys, unlock, type Locked } from "../src/lock.ts";
import { checkAdmin, checkBackupKey, checkTurn, settled } from "../src/checks.ts";
import { fault, scrub } from "../src/log.ts";

const here = dirname(fileURLToPath(import.meta.url));

describe("the backup of the service", () => {
  it("is locked to the owner's key and holds nothing readable", async () => {
    const keys = await newOwnerKeys();
    const s = await Server.start({ secrets: { BACKUP_KEY: JSON.stringify(keys.publicJwk) } });
    try {
      const a = await joined(s, "backup_host");
      const b = await joined(s, "backup_guest");
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("g-backup-1", b, "a waiting text")] }));
      const waiting = b64(Buffer.from("a waiting text"));
      const r = await s.admin("GET", "/admin/backup");
      assert.equal(r.status, 200, JSON.stringify(r.json));
      const box = r.json as Locked;
      assert.deepEqual(Object.keys(box).sort(), ["data", "iv", "key", "kind", "made", "v"]);
      const raw = JSON.stringify(box);
      for (const clear of ["backup_host", "backup_guest", a.account, waiting, "accounts", "handle"]) assert.ok(!raw.includes(clear), `readable: ${clear}`);
      // another key cannot open it
      const other = await newOwnerKeys();
      await assert.rejects(unlock(box, other.privateJwk));
      const plain = (await unlock(box, keys.privateJwk)) as { tables: Record<string, { handle?: string }[]> };
      assert.deepEqual(plain.tables.accounts!.map((x) => x.handle).sort(), ["backup_guest", "backup_host"]);
      assert.ok(!JSON.stringify(plain).includes(waiting), "waiting messages are not kept");
      assert.ok(!("messages" in plain.tables) && !("blobs" in plain.tables));
    } finally {
      await s.stop();
    }
  });

  it("is refused without the owner's key, never given in the clear", async () => {
    const s = await Server.start();
    try {
      const r = await s.admin("GET", "/admin/backup");
      assert.equal(r.status, 409);
      assert.equal(r.json.error, "backup_key");
    } finally {
      await s.stop();
    }
  });

  it("restores into a service made from nothing: the same accounts sign in with their own keys", async () => {
    const keys = await newOwnerKeys();
    const old = await Server.start({ secrets: { BACKUP_KEY: JSON.stringify(keys.publicJwk) } });
    let a: Phone;
    let box: Locked;
    try {
      a = await joined(old, "restored_one");
      await joined(old, "restored_two");
      box = (await old.admin("GET", "/admin/backup")).json as Locked;
    } finally {
      await old.stop();
    }
    const fresh = await Server.start();
    try {
      const plain = await unlock(box, keys.privateJwk);
      const r = await fresh.admin("POST", "/admin/restore", plain);
      assert.equal(r.status, 200, JSON.stringify(r.json));
      assert.equal(r.json.restored.accounts, 2);
      const st = await fresh.stats();
      assert.equal(st.accounts, 2);
      // the phone's sign-in token is not kept; it signs in again with its key and is the same account
      const again = new Phone(fresh);
      Object.assign(again, { auth: a!.auth, account: a!.account, device: a!.device });
      const n = await again.nonce();
      const t = await again.do("POST", "/v1/auth/token", { accountId: a!.account, deviceId: a!.device, nonce: n, signature: b64(sign(a!.auth.priv, authText("token", n, a!.account, a!.device))) });
      assert.equal(t.status, 200, t.bytes.toString());
      // a second restore would overwrite: refused
      const twice = await fresh.admin("POST", "/admin/restore", plain);
      assert.equal(twice.status, 409);
    } finally {
      await fresh.stop();
    }
  });
});

describe("the optional parts are checked for real", () => {
  const answer = (status: number, body: unknown) => async () => ({ ok: status < 300, status, json: async () => body });
  it("says which relay key is wrong instead of falling back in silence", async () => {
    assert.equal((await checkTurn(undefined, undefined, answer(200, {}))).state, "off");
    assert.match((await checkTurn("id", undefined, answer(200, {}))).say, /Only TURN_KEY_ID/);
    const refused = await checkTurn("id", "wrong", answer(401, {}));
    assert.equal(refused.state, "bad");
    assert.match(refused.say, /refused the key/);
    assert.equal((await checkTurn("gone", "t", answer(404, {}))).state, "bad");
    assert.equal((await checkTurn("id", "t", answer(201, { iceServers: [{ urls: ["turn:x"], username: "u", credential: "c" }] }))).state, "ok");
    assert.equal((await checkTurn("id", "t", async () => { throw new Error("offline"); })).state, "bad");
  });

  it("waits until a new operator token is known everywhere: the first answers after it is set may still be refusals", async () => {
    const good = { ok: true, integrations: [checkAdmin(ADMIN)] };
    const answers: (() => Promise<any>)[] = [async () => ({ error: "not_found" }), async () => ({ error: "unauthorized" }), async () => { throw new Error("no answer"); }, async () => null, async () => good];
    let asked = 0;
    assert.equal(await settled(() => answers[asked++]!(), 9, 1), good);
    assert.equal(asked, 5, "asked on after the good answer");
    asked = 0;
    assert.equal(await settled(async () => { asked++; return { error: "unauthorized" }; }, 3, 1), null);
    assert.equal(asked, 3);
  });

  it("knows a weak operator token and a private key given as the public one", async () => {
    assert.equal(checkAdmin("short").state, "weak");
    assert.equal(checkAdmin(ADMIN).state, "ok");
    const k = await newOwnerKeys();
    assert.equal(checkBackupKey(JSON.stringify(k.publicJwk)).state, "ok");
    assert.match(checkBackupKey(JSON.stringify(k.privateJwk)).say, /private key/);
    assert.equal(checkBackupKey("{").state, "bad");
  });

  it("the running service tries its relay key and keeps the refusal for the operator", async () => {
    const s = await Server.start({
      secrets: { TURN_KEY_ID: "key-id", TURN_KEY_TOKEN: "revoked" },
      outbound: () => new Response(JSON.stringify({ success: false }), { status: 401 }),
    });
    try {
      const r = await s.admin("GET", "/admin/integrations");
      assert.equal(r.status, 200);
      assert.equal(r.json.ok, false);
      const relay = r.json.integrations.find((x: { name: string }) => x.name.startsWith("relay"));
      assert.equal(relay.state, "bad");
      const p = await joined(s, "relay_asker");
      const t = await p.do("GET", "/v1/turn");
      assert.equal(t.status, 200);
      assert.equal(t.json.username, "", "the call still gets the direct ways");
      const after = await s.admin("GET", "/admin/integrations");
      assert.match(after.json.relayLastRefused, /401/);
    } finally {
      await s.stop();
    }
  });
});

describe("the service's log", () => {
  it("holds no names, numbers, texts, keys or addresses", () => {
    const personal = ["Contact Name", "+91 98765 43210", "4155550123", "a secret text", "q83vEjRWeJq83vEjRWeJ", "dGhpcyBpcyBhIGtleQ==", "203.0.113.7", "2001:db8::1", "someone@example.org", "https://example.org/x?id=7"];
    const lines: string[] = [];
    const was = console.error;
    console.error = (...a: unknown[]) => void lines.push(a.join(" "));
    try {
      fault("request failed", new SyntaxError(`Unexpected token in "${personal[0]}" at ${personal[1]} ${personal[2]} '${personal[3]}' ${personal[4]} ${personal[5]}`), "/v1/messages/{id}");
      fault("gate", new Error(`no room for ${personal[6]} or ${personal[7]} from ${personal[8]} via ${personal[9]}`));
      fault("A name chosen at run time: Contact Name", new Error("x"));
      fault("rooms", { status: 409, code: "taken" });
    } finally {
      console.error = was;
    }
    const all = lines.join("\n");
    for (const p of personal) assert.ok(!all.includes(p), `in the log: ${p}\n${all}`);
    assert.match(lines[0]!, /^request failed \/v1\/messages\/\{id\}: SyntaxError: /);
    assert.match(lines[2]!, /^other: /, "a kind that is not a fixed word is not written");
    assert.equal(lines[3], "rooms: 409 taken");
    assert.ok(lines.every((l) => l.length < 200));
    assert.equal(scrub("Durable Object reset because its code was updated."), "Durable Object reset because its code was updated.");
  });

  it("every line of the service goes through that one door", () => {
    const src = join(here, "..", "src");
    const files = readdirSync(src, { recursive: true, encoding: "utf8" }).filter((f) => f.endsWith(".ts") && !f.endsWith("log.ts"));
    for (const f of files) {
      const t = readFileSync(join(src, f), "utf8");
      assert.ok(!/console\.(log|error|warn|info|debug)\(/.test(t), `${f} writes to the log by itself`);
    }
  });
});

describe("the owner's recovery tool", () => {
  it("makes keys, saves a locked backup, opens it and restores it into a new service", async () => {
    const { spawnSync } = await import("node:child_process");
    const { mkdtempSync } = await import("node:fs");
    const { tmpdir } = await import("node:os");
    const dir = mkdtempSync(join(tmpdir(), "relay-recovery-"));
    const tool = (...a: string[]) => {
      const r = spawnSync(process.execPath, [join(here, "..", "recovery.mjs"), ...a], { env: { ...process.env, ADMIN_TOKEN: ADMIN }, encoding: "utf8" });
      return { code: r.status, out: `${r.stdout}${r.stderr}` };
    };
    assert.equal(tool("key", dir).code, 0);
    assert.notEqual(tool("key", dir).code, 0, "a private key is never overwritten");
    const old = await Server.start({ secrets: { BACKUP_KEY: readFileSync(join(dir, "backup-public.jwk"), "utf8") } });
    const file = join(dir, "backup.json");
    try {
      await joined(old, "tool_one");
      const check = tool("check", old.url);
      assert.equal(check.code, 0, check.out);
      assert.match(check.out, /stored part: all \d+ steps taken/);
      const saved = tool("fetch", old.url, file);
      assert.equal(saved.code, 0, saved.out);
    } finally {
      await old.stop();
    }
    assert.ok(!readFileSync(file, "utf8").includes("tool_one"));
    const shown = tool("open", file, join(dir, "backup-private.jwk"));
    assert.match(shown.out, /accounts: 1/);
    assert.notEqual(tool("open", file, join(dir, "backup-public.jwk")).code, 0, "the public key opens nothing");
    const fresh = await Server.start();
    try {
      const r = tool("restore", file, join(dir, "backup-private.jwk"), fresh.url);
      assert.equal(r.code, 0, r.out);
      assert.equal((await fresh.stats()).accounts, 1);
      assert.notEqual(tool("restore", file, join(dir, "backup-private.jwk"), fresh.url).code, 0, "never over accounts that are there");
    } finally {
      await fresh.stop();
    }
  });
});
