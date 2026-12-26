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

const WINDOWS = process.platform === "win32";

/** The stand-ins, in the words of Node: one file that is told which of them it is. They write to the error stream too, as the real ones do. */
const TOOLS = `import { appendFileSync, readFileSync } from "node:fs";
const [name, ...rest] = process.argv.slice(2), all = rest.join(" "), log = (x) => appendFileSync(process.env.LOG, x + "\\n");
if (name === "gh") {
  if (all === "auth status") { console.error("the state of the sign-in"); process.exit(Number(process.env.NO_GH ?? 0)); }
  if (all.startsWith("secret set")) { log("gh keeps " + rest[2] + ", given: " + readFileSync(0, "utf8").trim()); console.error("kept"); }
  process.exit(0);
}
log(name + " " + all);
if (name === "node" && all === "recovery.mjs token") console.log("made-up-one");
if (name === "node" && all === "integrations.mjs") process.exit(Number(process.env.BAD ?? 0));
if (name === "node" && all === "deploy.mjs") process.exit(Number(process.env.BROKEN ?? 0));
`;

/** Plays the script of this computer's kind in a folder of its own. Each stand-in writes down how it was called; "gh" also what it was given to store. */
function play(env: Record<string, string>, backup = false, typed = "\n"): { code: number | null; out: string; steps: string[]; dir: string } {
  const dir = mkdtempSync(join(tmpdir(), "relay-recover-"));
  try {
    for (const d of ["scripts", "cloud", "bin", "keys"]) mkdirSync(join(dir, d));
    const script = join(dir, "scripts", WINDOWS ? "recover.ps1" : "recover.sh");
    copyFileSync(join(here, "..", "..", "scripts", WINDOWS ? "recover.ps1" : "recover.sh"), script);
    writeFileSync(join(dir, "brand.properties"), `server=${HOST}\n`);
    for (const [f, text] of [["backup.json", "locked"], ["backup-private.jwk", "private"], ["backup-public.jwk", "public-half"]] as const) writeFileSync(join(dir, "keys", f), text);
    writeFileSync(join(dir, "bin", "tools.mjs"), TOOLS);
    for (const name of ["npm", "git", "node", "gh"]) {
      const f = join(dir, "bin", WINDOWS ? `${name}.cmd` : name);
      writeFileSync(f, WINDOWS ? `@"${process.execPath}" "%~dp0tools.mjs" ${name} %*\r\n` : `#!/bin/sh\nexec "${process.execPath}" "${join(dir, "bin", "tools.mjs")}" ${name} "$@"\n`);
      chmodSync(f, 0o755);
    }
    const log = join(dir, "log");
    const given = backup ? [join(dir, "keys", "backup.json"), join(dir, "keys", "backup-private.jwk")] : [];
    const own = WINDOWS
      ? { PATH: `${join(dir, "bin")};${process.env.SystemRoot}\\System32;${process.env.SystemRoot}\\System32\\WindowsPowerShell\\v1.0`, SystemRoot: process.env.SystemRoot!, PATHEXT: ".COM;.EXE;.BAT;.CMD", TEMP: dir, USERPROFILE: dir }
      : { PATH: `${join(dir, "bin")}:/usr/bin:/bin`, HOME: dir };
    const r = WINDOWS
      ? spawnSync("powershell.exe", ["-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File", script, ...given], { cwd: dir, input: typed, encoding: "utf8", env: { ...own, LOG: log, ...env }, windowsHide: true })
      : spawnSync("/bin/sh", [script, ...given], { cwd: dir, input: typed, encoding: "utf8", env: { ...own, LOG: log, ...env } });
    return { code: r.status, out: `${r.stdout}${r.stderr}`, steps: existsSync(log) ? readFileSync(log, "utf8").trim().split("\n") : [], dir };
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

describe("the recovery script", () => {
  it("deploys, checks, puts the accounts back and keeps the secrets, in this order", () => {
    const r = play({ CLOUDFLARE_API_TOKEN: "typed-token" }, true);
    assert.equal(r.code, 0, r.out);
    assert.deepEqual(r.steps.filter((x) => !x.startsWith("npm ci")), [
      "node recovery.mjs token", "node integrations.mjs", "npm run check --silent", "node deploy.mjs", `node recovery.mjs check ${HOST}`,
      `node recovery.mjs restore ${join(r.dir, "keys", "backup.json")} ${join(r.dir, "keys", "backup-private.jwk")} ${HOST}`,
      "gh keeps CLOUDFLARE_API_TOKEN, given: typed-token", "gh keeps ADMIN_TOKEN, given: made-up-one", "gh keeps BACKUP_KEY, given: public-half", `git diff --quiet -- ${WINDOWS ? "..\\brand.properties" : "../brand.properties"}`,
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
    if (!WINDOWS) assert.match(none.out, /Without it nothing can be deployed/); // Windows asks in a window of its own, which a test has not
    assert.deepEqual(none.steps, []);
    const alone = play({ CLOUDFLARE_API_TOKEN: "typed-token", NO_GH: "1" });
    assert.equal(alone.code, 0, alone.out);
    assert.match(alone.out, /password manager[\s\S]*made-up-one/);
    assert.match(alone.out, /No accounts were put back/);
    assert.ok(!alone.out.includes("typed-token"));
  });
});
