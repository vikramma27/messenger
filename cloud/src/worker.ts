// The Worker is stateless and only routes: it has 10 ms of CPU per request. Everything with
// state is in the Home object; file bytes are in the Files objects, chosen by the file id.
import { shardOf, loadConfig, type Env } from "./config.ts";
import { drain } from "./body.ts";
import { failBody, Fail } from "./errors.ts";
import type { GateResult } from "./home.ts";
import { secretEquals } from "./util.ts";
import { fault } from "./log.ts";

export { Home } from "./home.ts";
export { Files } from "./files.ts";

const SECURITY: Record<string, string> = {
  "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "no-referrer",
  "Cache-Control": "no-store",
  "Strict-Transport-Security": "max-age=31536000",
};

const reply = (status: number, v: unknown, extra?: Record<string, string>): Response =>
  new Response(JSON.stringify(v), { status, headers: { ...SECURITY, "Content-Type": "application/json", ...extra } });

const BLOB_PATH = /^\/v1\/blobs\/([^/]+)$/;

function homeStub(env: Env): DurableObjectStub<import("./home.ts").Home> {
  return env.HOME.get(env.HOME.idFromName("home"), { locationHint: "apac" });
}

function filesStub(env: Env, id: string): DurableObjectStub<import("./files.ts").Files> {
  const shard = shardOf(id, loadConfig(env).fileShards);
  return env.FILES.get(env.FILES.idFromName(`f${shard}`), { locationHint: "apac" });
}

export default {
  async fetch(req: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    const url = new URL(req.url);
    if (url.pathname === "/healthz" && (req.method === "GET" || req.method === "HEAD")) return reply(200, { status: "ok" });
    // Android reads this when the app is installed: it proves that this address and the app belong together, and invitations open in the app at once.
    if (url.pathname === "/.well-known/assetlinks.json" && (req.method === "GET" || req.method === "HEAD")) {
      const c = loadConfig(env);
      if (!c.appId || !/^([0-9A-F]{2}:){31}[0-9A-F]{2}$/.test(c.appCert)) return reply(404, { error: "not_found" });
      return reply(200, [{ relation: ["delegate_permission/common.handle_all_urls"], target: { namespace: "android_app", package_name: c.appId, sha256_cert_fingerprints: [c.appCert] } }]);
    }

    // Headers that start with x-relay- are ours alone: whatever the caller sent is dropped.
    const h = new Headers(req.headers);
    for (const k of [...h.keys()]) if (k.startsWith("x-relay-")) h.delete(k);
    const test = env.TEST_HOOKS === "true" || env.TEST_HOOKS === "1";
    h.set("x-relay-ip", (test ? req.headers.get("x-test-ip") : null) ?? req.headers.get("cf-connecting-ip") ?? "");

    if (url.pathname.startsWith("/admin/")) {
      if (!env.ADMIN_TOKEN) return reply(404, { error: "not_found" }); // no secret: no admin
      const given = /^Bearer (.+)$/.exec(req.headers.get("Authorization") ?? "")?.[1] ?? "";
      if (!(await secretEquals(given, env.ADMIN_TOKEN))) return reply(401, { error: "unauthorized" });
      h.set("x-relay-admin", "1");
      if (url.pathname === "/admin/files" && req.method === "GET") {
        const shards = loadConfig(env).fileShards;
        const all = await Promise.all(Array.from({ length: shards }, (_, i) => env.FILES.get(env.FILES.idFromName(`f${i}`), { locationHint: "apac" }).meter()));
        return reply(200, { shards: all });
      }
      if (url.pathname === "/admin/test/tidy" && req.method === "POST" && loadConfig(env).testHooks) { // the files' daily tidying, {days} from now
        const { days } = (await req.json()) as { days: number };
        const shards = loadConfig(env).fileShards;
        await Promise.all(Array.from({ length: shards }, (_, i) => env.FILES.get(env.FILES.idFromName(`f${i}`), { locationHint: "apac" }).tidy(Date.now() + days * 86400000)));
        return reply(200, {});
      }
    }

    const blob = BLOB_PATH.exec(url.pathname);
    if (blob && ["HEAD", "PATCH", "GET", "DELETE"].includes(req.method)) return blobRequest(req, env, ctx, blob[1]!, h);

    return homeStub(env).fetch(new Request(req, { headers: h }));
  },
} satisfies ExportedHandler<Env>;

/** Says that a file is whole; tried again, because nothing else says it later unless somebody fetches the file. */
async function tellDone(env: Env, id: string): Promise<void> {
  for (const pause of [500, 3000, 0]) {
    try {
      return await homeStub(env).blobDone(id);
    } catch (e) {
      if (pause === 0) fault("blob done", e);
      else await new Promise((r) => setTimeout(r, pause));
    }
  }
}

/** A file request: Home checks the token and the owner (one call), then the Files object does the bytes. */
async function blobRequest(req: Request, env: Env, ctx: ExecutionContext, id: string, h: Headers): Promise<Response> {
  const home = homeStub(env);
  let gate: GateResult;
  try {
    gate = await home.gateBlob({ method: req.method, id, authorization: req.headers.get("Authorization") ?? "", ip: h.get("x-relay-ip") ?? "" });
  } catch (e) {
    fault("gate", e);
    return reply(500, JSON.parse(failBody(new Fail(500, "internal"))));
  }
  if (!gate.ok) {
    await drain(req.body);
    return new Response(gate.body, { status: gate.status, headers: { ...SECURITY, "Content-Type": "application/json", ...(gate.retryAfter ? { "Retry-After": "30" } : {}) } });
  }
  const fh = new Headers();
  fh.set("x-blob-size", String(gate.size));
  fh.set("x-blob-created", String(gate.created));
  for (const k of ["upload-offset", "range", "content-length", "content-type"]) {
    const v = req.headers.get(k);
    if (v !== null) fh.set(k, v);
  }
  const init: RequestInit = { method: req.method, headers: fh };
  if (req.method === "PATCH") init.body = req.body;
  const res = await filesStub(env, id).fetch(new Request(`https://files.invalid/${id}`, init));
  // Told again when a file that was never said to be whole can be read: otherwise it would go after two days instead of thirty.
  const whole = res.headers.get("X-Blob-Complete") === "1";
  if (whole || (req.method === "GET" && res.ok && !gate.complete)) ctx.waitUntil(tellDone(env, id));
  if (whole) {
    const out = new Response(res.body, res);
    out.headers.delete("X-Blob-Complete");
    return out;
  }
  return res;
}
