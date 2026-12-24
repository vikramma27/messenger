import { randomId } from "./util.ts";

const esc = (s: string): string => s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);

/** The page behind every invitation link. Its secret part is in the URL fragment, which browsers never send. */
export function invitationPage(name: string, scheme: string): { html: string; csp: string } {
  const nonce = randomId(16);
  const n = esc(name);
  const html = `<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>${n}</title>
<style nonce="${nonce}">:root{color-scheme:light dark}body{font:17px/1.5 system-ui,sans-serif;max-width:30rem;margin:18vh auto;padding:0 1.5rem}
a{display:inline-block;margin-top:1rem;padding:.8rem 1.4rem;border-radius:.9rem;border:2px solid;color:inherit;text-decoration:none;font-weight:600}
[hidden]{display:none}</style>
<h1>${n}</h1><p id="i" hidden>You have an invitation. Open it on the phone where the app is installed.</p>
<p id="n">The service is running. Open an invitation link to meet the person who sent it.</p><a id="a" hidden>Open invitation</a>
<script nonce="${nonce}">var h=location.hash.slice(1);if(/^[A-Za-z0-9_=&%.:~-]+$/.test(h)){var a=document.getElementById('a');
a.href=${JSON.stringify(scheme).replace(/</g, "\\u003c")}+'://join?'+h;a.hidden=false;document.getElementById('i').hidden=false;document.getElementById('n').hidden=true}</script></html>`;
  const csp = `default-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'; style-src 'nonce-${nonce}'; script-src 'nonce-${nonce}'`;
  return { html, csp };
}
