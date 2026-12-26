// The invitation page and the website, run with stand-ins for the browser: what a person reads on every kind of device.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join, dirname } from "node:path";
import { fileURLToPath } from "node:url";
import vm from "node:vm";
import { invitationPage } from "../src/page.ts";

const site = join(dirname(fileURLToPath(import.meta.url)), "../../site");
const DOWNLOAD = "https://example.test/loom.apk";
const ANDROID = "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 Chrome/143.0 Mobile Safari/537.36";
const IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Version/18.0 Mobile/15E148 Safari/604.1";
const IPAD = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Version/18.0 Safari/605.1.15"; // it says it is a computer
const COMPUTER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/143.0 Safari/537.36";

/** Opens the page as a browser would and returns what it then shows. */
function open(address: string, agent = ANDROID, touch = 0) {
  const { html } = invitationPage("Loom", "loom", DOWNLOAD);
  const parts = new Map<string, { hidden: boolean; textContent: string; href: string; onclick?: unknown }>();
  for (const m of html.matchAll(/<(\w+)([^>]*?) id="(\w+)"([^>]*)>/g)) {
    const all = m[2]! + m[4]!;
    parts.set(m[3]!, { hidden: / hidden/.test(all), textContent: "", href: /href="([^"]*)"/.exec(all)?.[1] ?? "" });
  }
  const url = new URL(address);
  vm.runInNewContext(/<script[^>]*>([\s\S]*)<\/script>/.exec(html)![1]!, {
    location: { hash: url.hash, pathname: url.pathname, origin: url.origin, href: url.href },
    document: { getElementById: (id: string) => { const p = parts.get(id); assert.ok(p, id); return p; } },
    navigator: { userAgent: agent, maxTouchPoints: touch }, setTimeout, decodeURIComponent,
  });
  return (id: string) => parts.get(id)!;
}

describe("the invitation page", () => {
  const link = "https://relay.example.test/#h=relay.example.test&w=Host%20One&s=abcdefgh";

  it("names who invites, on a phone with Android", () => {
    const see = open(link);
    assert.deepEqual([see("yes").hidden, see("no").hidden, see("droid").hidden, see("other").hidden, see("go").hidden], [false, true, false, true, false]);
    assert.equal(see("who").textContent, "Host One invites you to Loom");
    assert.equal(see("go").href, "loom://join?h=relay.example.test&w=Host%20One&s=abcdefgh");
    assert.equal(see("code").textContent, link);
  });

  it("takes every name the app can write into a link", () => {
    // Android's URLEncoder leaves * as it is, and everything else beyond letters, digits and . - _ becomes %XX.
    const see = open("https://relay.example.test/#h=relay.example.test&g=group-id-1&w=St*r&t=5%2A%20%26%20%E0%AE%A4%E0%AE%AE%E0%AE%BF%E0%AE%B4%E0%AF%8D%20*");
    assert.equal(see("who").textContent, "St*r invites you to the group \u201C5* & தமிழ் *\u201D on Loom");
  });

  it("a # that became %23 on the way still opens the invitation", () => {
    for (const a of ["https://relay.example.test/%23h=relay.example.test&w=Host%20One&s=abcdefgh", "https://relay.example.test/%23h%3Drelay.example.test%26w%3DHost%2520One%26s%3Dabcdefgh"]) {
      const see = open(a);
      assert.equal(see("who").textContent, "Host One invites you to Loom", a);
      assert.equal(see("code").textContent, link, "the address to copy is the right one again");
    }
  });

  it("says the truth on an iPhone, an iPad and a computer", () => {
    for (const [agent, touch] of [[IPHONE, 5], [IPAD, 5]] as const) {
      const see = open(link, agent, touch);
      assert.deepEqual([see("droid").hidden, see("other").hidden, see("anyway").hidden, see("go").hidden], [true, false, true, true]);
      assert.match(see("else").textContent, /no Loom for iPhone or iPad/);
    }
    const see = open(link, COMPUTER);
    assert.deepEqual([see("droid").hidden, see("other").hidden, see("anyway").hidden, see("go").hidden], [true, false, false, true]);
    assert.equal(see("anyway").href, DOWNLOAD, "a phone that shows pages as a computer does gets the app all the same");
  });

  it("without an invitation, or with nonsense, it says what it is for", () => {
    for (const a of ["https://relay.example.test/", "https://relay.example.test/#<script>", "https://relay.example.test/#c=only", "https://relay.example.test/%23nothing"]) {
      const see = open(a);
      assert.deepEqual([see("yes").hidden, see("no").hidden], [true, false], a);
    }
  });

  it("without scripts it says how the invitation still gets into the app, and offers the app", () => {
    const { html } = invitationPage("Loom", "loom", DOWNLOAD);
    const no = html.slice(html.indexOf('<div id="no">'));
    assert.match(no, /<noscript>.*Copy the whole address of this page/);
    assert.ok(no.includes(`href="${DOWNLOAD}"`));
    assert.ok(!invitationPage("Loom", "loom").html.includes("Download Loom"), "no button that leads nowhere");
  });
});

describe("the website", () => {
  const js = readFileSync(join(site, "film.js"), "utf8");
  const css = readFileSync(join(site, "style.css"), "utf8") + readFileSync(join(site, "film.css"), "utf8");

  /** What the page's own script does to the page before it looks for anything on it. */
  const run = (win: Record<string, unknown>): { classes: string[]; heard: string[]; hear: Record<string, () => void> } => {
    const classes: string[] = [];
    const hear: Record<string, () => void> = {};
    const list = { add: (c: string) => classes.push(c), remove: (c: string) => classes.splice(classes.indexOf(c), 1) };
    const document = { documentElement: { classList: list }, querySelectorAll: () => [], querySelector: () => { throw new Error("went on"); } };
    const w: Record<string, unknown> = { document, addEventListener: (k: string, f: () => void) => { hear[k] = f; }, ...win };
    w.window = w;
    try { vm.runInNewContext(js, w); } catch { /* the page is only a stand-in: the script ends where it looks for the first thing on it */ }
    return { classes, heard: Object.keys(hear), hear };
  };
  const query = (matches: boolean) => ({ matches, addEventListener: () => undefined });

  it("a browser that lacks something shows the whole page: nothing is hidden that nobody would bring back", () => {
    assert.deepEqual(run({}).classes, [], "cannot tell what the person asked for");
    assert.deepEqual(run({ matchMedia: () => ({ matches: false, addListener: () => undefined }) }).classes, [], "cannot hear of a change");
    assert.deepEqual(run({ matchMedia: () => query(true) }).classes, [], "less movement is asked for");
    assert.deepEqual(run({ matchMedia: () => query(false) }).classes, ["film"]);
  });

  it("printed and without movement everything is there", () => {
    const page = run({ matchMedia: () => query(false) });
    page.hear.beforeprint!();
    assert.deepEqual(page.classes, [], "on paper there is no film");
    assert.ok(page.heard.includes("afterprint"));
    assert.match(css, /@media print \{ \.stage/);
    assert.match(css, /@media \(prefers-reduced-motion: reduce\)/);
    assert.match(css, /@media \(prefers-color-scheme: dark\)/);
  });

  it("asks nobody but itself for anything, and has a way for keyboards and for a wrong address", () => {
    const html = readFileSync(join(site, "index.html"), "utf8");
    assert.ok(!/fetch\(|XMLHttpRequest|sendBeacon/.test(js));
    assert.ok(!/<(script|link|img|iframe)[^>]+(src|href)="https?:/.test(html), "nothing is loaded from elsewhere");
    assert.match(html, /<a class="skip"/);
    assert.ok(readFileSync(join(site, "404.html"), "utf8").includes("<a "));
  });
});
