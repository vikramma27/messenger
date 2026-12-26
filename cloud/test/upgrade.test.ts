// The service in use (branch main) is replaced by this one on the same stored data: nothing is lost, the new steps run.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { ADMIN, Server, joined } from "./harness.ts";
import { numbersKey } from "../src/numbers.ts";
import { standInGoogle } from "./standin.ts";

/** The `src` folder of the version in use, taken from git; null when this checkout has no way to it. */
function live(): string | null {
  const git = (...a: string[]) => execFileSync("git", a, { stdio: ["ignore", "pipe", "ignore"] });
  const dir = mkdtempSync(join(tmpdir(), "relay-live-"));
  for (const ref of ["origin/main", "FETCH_HEAD"]) {
    try {
      if (ref === "FETCH_HEAD") git("fetch", "-q", "--depth=1", "origin", "main");
      for (const f of git("ls-tree", "-r", "--name-only", "--full-tree", ref, "cloud/src").toString().split("\n").filter(Boolean)) {
        const to = join(dir, f.slice("cloud/".length));
        mkdirSync(dirname(to), { recursive: true });
        writeFileSync(to, git("show", `${ref}:${f}`));
      }
      return join(dir, "src");
    } catch { /* the next way */ }
  }
  return null;
}

describe("an upgrade of the service in use", () => {
  it("keeps accounts and waiting messages, and can then wake phones", async (t) => {
    const src = live();
    if (!src) return t.skip("the version in use cannot be read from git here");
    const g = standInGoogle();
    const s = await Server.start({ src, secrets: { FCM_KEY: g.key }, outbound: (r) => g.outbound(r) });
    try {
      const a = await joined(s, "host_one");
      const b = await joined(s, "guest_one");
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("before-upgrade-guid", b, "text before")] }));
      await s.upgrade();
      const n = (await fetch(`${s.url}/v1/numbers`, { headers: { Authorization: `Bearer ${await numbersKey(ADMIN)}` } }).then((r) => r.json())) as { now: Record<string, number> };
      assert.deepEqual([n.now.accounts, n.now.week, n.now.phones], [2, 2, 2], "the numbers know who was there before the upgrade");
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-upgrade" }));
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("after-upgrade-guid", b, "text after")] }));
      await new Promise((r) => setTimeout(r, 150));
      assert.equal(g.wakes.length, 1, "the sleeping phone is woken after the upgrade");
      b.eager = true;
      await b.connect();
      const got: string[] = [];
      while (got.length < 2) for (const m of (await b.next("msgs")).msgs) got.push(Buffer.from(m.body, "base64").toString());
      assert.deepEqual(got, ["text before", "text after"]);
    } finally {
      await s.stop();
    }
  });
});
