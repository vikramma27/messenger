import { randomId } from "./util.ts";

const esc = (s: string): string => s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);

/**
 * The page behind every invitation link, in the light look of the app. Its secret part is in the URL fragment, which browsers
 * never send: the service does not see who invites whom. The name of the person who invites is read from the fragment on the
 * phone. [name] is the name of the app.
 */
export function invitationPage(name: string, scheme: string): { html: string; csp: string } {
  const nonce = randomId(16);
  const n = esc(name);
  const s = JSON.stringify(scheme).replace(/</g, "\\u003c");
  const a = JSON.stringify(name).replace(/</g, "\\u003c");
  const html = `<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>${n}</title>
<style nonce="${nonce}">:root{color-scheme:light;--bg:#F8F6F1;--surface:#FFFFFF;--surface2:#EFECE5;--line:#E2DED5;--text:#17150F;--text2:#55514A;--ink:#17150F;--on-ink:#F8F6F1}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font:17px/1.5 "Anek Tamil",system-ui,sans-serif}
main{max-width:28rem;margin:0 auto;padding:14vh 1.5rem 3rem}
.mark{width:3.2rem;height:3.2rem;border-radius:1rem;background:var(--ink);color:var(--on-ink);display:grid;place-items:center;font-weight:700;font-size:1.5rem}
h1{font-size:2rem;line-height:1.15;font-weight:640;letter-spacing:-.01em;margin:1.4rem 0 .6rem}
p{margin:.4rem 0;color:var(--text2)}
.open{display:block;margin:1.8rem 0 1rem;padding:1rem 1.4rem;border-radius:1.1rem;background:var(--ink);color:var(--on-ink);text-align:center;text-decoration:none;font-weight:620;font-size:1.1rem}
.open:focus-visible,button:focus-visible{outline:3px solid var(--text2);outline-offset:3px}
.code{margin-top:2rem;padding:1rem;border-radius:1rem;background:var(--surface);border:1px solid var(--line)}
.code p{font-size:.9rem;margin:0 0 .6rem}
code{display:block;font:14px/1.4 ui-monospace,monospace;word-break:break-all;color:var(--text)}
button{margin-top:.8rem;padding:.6rem 1rem;border-radius:.8rem;border:0;background:var(--surface2);color:var(--text);font:inherit;font-weight:600}
[hidden]{display:none}</style>
<main><div class="mark" aria-hidden="true">${esc(name.slice(0, 1))}</div>
<div id="yes" hidden><h1 id="who">You are invited to ${n}</h1>
<p>A private messenger. The invitation opens in the app on this phone.</p>
<a class="open" id="go">Open in ${n}</a>
<p>No app yet? Ask the person who invited you for it, install it, then open this link again.</p>
<div class="code"><p>Or copy the invitation and paste it in the app:</p><code id="code"></code><button id="copy" type="button">Copy</button></div></div>
<div id="no"><h1>${n}</h1><p>This page opens invitations. Ask the person who wants to talk to you for their invitation link, and open it on your phone.</p></div>
</main>
<script nonce="${nonce}">(function(){var h=location.hash.slice(1);if(!/^[A-Za-z0-9_=&%.:~+-]+$/.test(h)||h.indexOf('h=')<0)return;
var q={};h.split('&').forEach(function(p){var i=p.indexOf('=');if(i>0){try{q[p.slice(0,i)]=decodeURIComponent(p.slice(i+1))}catch(e){}}});
var link=${s}+'://join?'+h;document.getElementById('go').href=link;document.getElementById('code').textContent=location.href;
if(q.g){document.getElementById('who').textContent=(q.w?q.w.slice(0,60)+' invites you to the group ':'You are invited to the group ')+(q.t?'\u201C'+q.t.slice(0,80)+'\u201D ':'')+'on '+${a}}
else if(q.w){document.getElementById('who').textContent=q.w.slice(0,60)+' invites you to '+${a}}
document.getElementById('yes').hidden=false;document.getElementById('no').hidden=true;
document.getElementById('copy').onclick=function(){var b=this;navigator.clipboard.writeText(location.href).then(function(){b.textContent='Copied'})}})()</script></html>`;
  const csp = `default-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'; style-src 'nonce-${nonce}'; script-src 'nonce-${nonce}'`;
  return { html, csp };
}
