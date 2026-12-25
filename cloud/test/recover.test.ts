// The recovery script from its first line to its last, with stand-ins for everything that would reach Cloudflare or GitHub:
// the order of its steps, that it stops before anything is changed when a part is bad, and that it shows no secret.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, copyFileSync, existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const HOST = "service.example.test";

/** Plays the script in a folder of its own. Each stand-in writes down how it was called; "gh" also what it was given to store. */
function play(env: Record<string, string>, backup = false, typed = "\n"): { code: number | null; out: string; steps: string[]; dir: string } {
  const dir = mkdtempSync(join(tmpdir(), "relay-recover-"));
  try {
    for (const d of ["scripts", "cloud", "bin", "keys"]) mkdirSync(join(dir, d));
    copyFileSync(join(here, "..", "..", "scripts", "recover.sh"), join(dir, "scripts", "recover.sh"));
    writeFileSync(join(dir, "brand.properties"), `server=${HOST}\n`);
    for (const [f, text] of [["backup.json", "locked"], ["backup-private.jwk", "private"], ["backup-public.jwk", "public-half"]] as const) writeFileSync(join(dir, "keys", f), text);
    const tool = (name: string, body: string): void => {
      writeFileSync(join(dir, "bin", name), `#!/bin/sh\n${body}\n`);
      chmodSync(join(dir, "bin", name), 0o755);
    };
    tool("npm", 'echo "npm $*" >> "$LOG"');
    tool("git", 'echo "git $*" >> "$LOG"');
    tool("node", 'echo "node $*" >> "$LOG"\ncase "$*" in "recovery.mjs token") echo made-up-one;; integrations.mjs) exit "${BAD:-0}";; deploy.mjs) exit "${BROKEN:-0}";; esac');
    tool("gh", 'case "$1 $2" in "auth status") exit "${NO_GH:-0}";; "secret set") echo "gh keeps $3, given: $(cat)" >> "$LOG";; esac');
    const log = join(dir, "log");
    const r = spawnSync("/bin/sh", [join(dir, "scripts", "recover.sh"), ...(backup ? [join(dir, "keys", "backup.json"), join(dir, "keys", "backup-private.jwk")] : [])], {
      cwd: dir, input: typed, encoding: "utf8", env: { PATH: `${join(dir, "bin")}:/usr/bin:/bin`, HOME: dir, LOG: log, ...env },
    });
    return { code: r.status, out: `${r.stdout}${r.stderr}`, steps: existsSync(log) ? readFileSync(log, "utf8").trim().split("\n") : [], dir };
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

describe("the recovery script", { skip: process.platform === "win32" }, () => {
  it("deploys, checks, puts the accounts back and keeps the secrets, in this order", () => {
    const r = play({ CLOUDFLARE_API_TOKEN: "typed-token" }, true);
    assert.equal(r.code, 0, r.out);
    assert.deepEqual(r.steps.filter((x) => !x.startsWith("npm ci")), [
      "node recovery.mjs token", "node integrations.mjs", "npm run check --silent", "node deploy.mjs", `node recovery.mjs check ${HOST}`,
      `node recovery.mjs restore ${join(r.dir, "keys", "backup.json")} ${join(r.dir, "keys", "backup-private.jwk")} ${HOST}`,
      "gh keeps CLOUDFLARE_API_TOKEN, given: typed-token", "gh keeps ADMIN_TOKEN, given: made-up-one", "gh keeps BACKUP_KEY, given: public-half", "git diff --quiet -- ../brand.properties",
    ]);
    assert.match(r.out, /The address stayed https:\/\/service\.example\.test/);
    for (const secret of ["typed-token", "made-up-one", "public-half"]) assert.ok(!r.out.includes(secret), `shown: ${secret}`);
  });

  it("changes nothing when a part is bad, and goes no further when the service cannot be put up", () => {
    const bad = play({ CLOUDFLARE_API_TOKEN: "typed-token", BAD: "1" }, true);
    assert.equal(bad.code, 1);
    assert.match(bad.out, /Nothing was changed/);
    assert.ok(!bad.steps.some((x) => x.includes("deploy") || x.startsWith("gh")), bad.steps.join("; "));
    const broken = play({ CLOUDFLARE_API_TOKEN: "typed-token", BROKEN: "1" }, true);
    assert.notEqual(broken.code, 0);
    assert.ok(!broken.steps.some((x) => x.includes("restore") || x.startsWith("gh")), broken.steps.join("; "));
  });

  it("says what is missing, and shows a new operator token only when nothing else can keep it", () => {
    const none = play({});
    assert.equal(none.code, 1);
    assert.match(none.out, /Without it nothing can be deployed/);
    assert.deepEqual(none.steps, []);
    const alone = play({ CLOUDFLARE_API_TOKEN: "typed-token", NO_GH: "1" });
    assert.equal(alone.code, 0, alone.out);
    assert.match(alone.out, /password manager[\s\S]*made-up-one/);
    assert.match(alone.out, /No accounts were put back/);
    assert.ok(!alone.out.includes("typed-token"));
  });
});
