// The page behind /numbers: the owner's numbers. The page itself is public and holds no number and no key. The key stands in the
// fragment of the owner's link, which browsers never send; the page asks /v1/numbers with it, and GitHub's public list of the
// app's versions for the downloads. One file without a library: colours, type and thread are those of site/style.css.
import { randomId } from "./util.ts";
import { FONT } from "./numbersfont.ts";

const esc = (s: string): string => s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);

/** A sentence is offered for posting from these numbers on; below them it would say less than nothing. */
export const WORTH = { downloads: 100, accounts: 50, month: 50 };

/** [download] is the address of the app's file; when GitHub holds it, its repository is asked how often it was fetched. */
export function numbersPage(name: string, download = ""): { html: string; csp: string } {
  const nonce = randomId(16);
  const n = esc(name);
  const repo = /^https:\/\/github\.com\/([\w.-]+\/[\w.-]+)\/releases\//.exec(download)?.[1] ?? "";
  const about = JSON.stringify({ name, repo, worth: WORTH }).replace(/</g, "\\u003c");
  const html = `<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex,nofollow"><meta name="color-scheme" content="light dark">
<meta name="theme-color" content="#B93A22" media="(prefers-color-scheme: light)"><meta name="theme-color" content="#9C2A12" media="(prefers-color-scheme: dark)">
<title>${n}: the numbers</title><link rel="icon" href="data:image/svg+xml,${ICON}">
<style nonce="${nonce}">@font-face{font-family:Anek;src:url(data:font/woff2;base64,${FONT}) format("woff2");font-weight:360 700;font-stretch:100% 125%}
${CSS}</style>
<body><a class="skip" href="#main">Skip to the numbers</a>
<header class="cloth"><div class="wrap"><p class="brand">${n}</p><h1>The numbers</h1><p class="when" id="when">Totals only. Never who somebody is, never what they write.</p></div>
<div class="pull" aria-hidden="true"><i class="turn"></i><svg width="153" height="80" viewBox="0 0 153 80"><g transform="translate(0 -.3)"><path d="${LOOP}"/><path class="gap" d="${GAP}"/><path d="${OVER}"/></g></svg><i class="tail"></i></div></header>
<main id="main" class="wrap">
<section id="gate"><h2 id="gate-title">One moment</h2><p id="gate-text">The numbers are being fetched.</p><p id="gate-do" hidden><button type="button" class="ink" id="again">Try again</button></p>
<noscript><p>This page needs scripts: it fetches the numbers itself, with the key in your link.</p></noscript></section>
<div id="all" hidden>
<section aria-labelledby="h-get"><h2 id="h-get">Downloads</h2><div class="two"><div>
<p class="big"><b id="get">0</b><span id="get-word">times the app was downloaded</span></p>
<p class="soft" id="get-note"></p></div><div id="versions"></div></div></section>
<section aria-labelledby="h-acc"><h2 id="h-acc">Accounts</h2><div class="two"><div>
<p class="big"><b id="accounts">0</b><span id="accounts-word">accounts at this moment</span></p></div><div>
<p class="lead" id="accounts-more"></p>
<p class="soft">An account is made when somebody opens the app and chooses a name. One person can have more than one. An account that is deleted is no longer counted.</p>
<p class="soft" id="left"></p></div></div></section>
<section aria-labelledby="h-act"><h2 id="h-act">Active</h2>
<dl class="three"><div><dt>Today</dt><dd id="today">0</dd><dd class="sub">so far; the day ends at midnight in India</dd></div>
<div><dt>In 7 days</dt><dd id="week">0</dd><dd class="sub">today and the six days before</dd></div>
<div><dt>In 30 days</dt><dd id="month">0</dd><dd class="sub">today and the 29 days before</dd></div></dl>
<p class="soft">These are accounts whose phone was in touch with the service. A phone is also in touch when it is woken in the background, for a message or a call. So the number says that the app is installed and at work, not that somebody looked at it.</p></section>
<section aria-labelledby="h-line"><h2 id="h-line">Day by day</h2>
<p class="empty" id="no-days"><span>The lines begin tomorrow. Counting has started, and a day is added when it is over.</span></p>
<div id="days"><div class="pick" role="group" aria-label="How many days are shown"><button type="button" data-days="7">7 days</button><button type="button" data-days="30">30 days</button><button type="button" data-days="0">All</button></div>
<div class="two lines"><figure><figcaption>Accounts</figcaption><div class="cloth-of" id="line-accounts"></div></figure>
<figure><figcaption>Active on the day</figcaption><div class="cloth-of" id="line-today"></div></figure></div></div>
<p class="soft" id="line-note"></p>
<details id="table-of"><summary>Every day as a table</summary><div class="scroll" tabindex="0" role="region" aria-label="Every day as a table"><table><thead><tr><th scope="col">Day</th><th scope="col">Accounts</th><th scope="col">New</th><th scope="col">Active</th><th scope="col">In 7 days</th><th scope="col">In 30 days</th><th scope="col">Phones</th></tr></thead><tbody id="rows"></tbody></table></div></details></section>
<section aria-labelledby="h-words" id="words-of" hidden><h2 id="h-words">Words of Hushword</h2><p class="soft" id="words"></p></section>
<section aria-labelledby="h-post"><h2 id="h-post">A sentence you can post</h2><div id="posts"></div></section>
<footer><button type="button" class="ink" id="look">Look again</button><button type="button" id="forget">Forget on this device</button>
<p class="soft">This device keeps the key, so the page opens without the link next time. Whoever has your link sees these numbers and can do nothing else with it.</p></footer>
</div><p class="said" id="said" role="status"></p></main>
<script nonce="${nonce}">(function(C){${SCRIPT}})(${about})</script></body></html>`;
  const csp = `default-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'; connect-src 'self'${repo ? " https://api.github.com" : ""}; font-src data:; img-src data:; style-src 'nonce-${nonce}'; script-src 'nonce-${nonce}'`;
  return { html, csp };
}

const LOOP = "M-1 75.8C5.3 75.7 21.7 76.2 30.8 75.4C39.9 74.7 46.7 73.4 54.6 71.4C62.5 69.3 71.3 66.3 78.4 63.2C85.5 60.1 92.3 57.5 97.1 53C101.9 48.5 106.9 42 107.3 36C107.7 30.1 104.9 21.5 99.5 17.3C94.1 13 82.6 10.2 75 10.5C67.4 10.8 59.2 14.5 53.9 19C48.6 23.5 43.2 31.5 43 37.7C42.9 43.9 47.6 51.3 52.9 56.4C58.2 61.5 67.9 65.3 75 68.3C82.1 71.3 87.5 73.1 95.4 74.4C103.3 75.7 113 75.9 122.6 76.1C132.2 76.3 148.1 75.8 154 75.8";
const OVER = "M52.9 56.4C58.2 61.5 67.9 65.3 75 68.3C82.1 71.3 87.5 73.1 95.4 74.4";
const GAP = "M56 59C61 63 68 65.5 75 68.3C78 69.6 81 70.7 84 71.7"; // where the thread lies over itself, the cloth shows beside it
const ICON = encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108"><rect width="108" height="108" rx="24" fill="#B93A22"/><path transform="translate(-22 14)" d="${LOOP}" fill="none" stroke="#F8F6F1" stroke-width="9"/></svg>`);

const CSS = String.raw`:root{color-scheme:light dark;--bg:#F8F6F1;--surface:#FFFFFF;--surface2:#EFECE5;--line:#E2DED5;--strong:#7C776D;--text:#17150F;--text2:#55514A;--text3:#6B665D;--ink:#17150F;--on-ink:#F8F6F1;--thread:#BF3D24;--tint:#F2E4DC;--cloth-a:#B93A22;--cloth-b:#A8341E;--on-cloth:#F8F6F1;--on-cloth2:#FBECE6;--warp:rgba(0,0,0,.075);--weft:rgba(255,255,255,.06);--gut:clamp(20px,5vw,56px);--in:28px}
@media(prefers-color-scheme:dark){:root{--bg:#121110;--surface:#1B1A18;--surface2:#242220;--line:#2F2C29;--strong:#8A847A;--text:#F1EEE7;--text2:#BAB4A9;--text3:#A29C91;--ink:#F1EEE7;--on-ink:#121110;--thread:#E1715A;--tint:#33201C;--cloth-a:#9C2A12;--cloth-b:#7E1F0B;--on-cloth:#F1EEE7;--on-cloth2:#EBCFC5;--warp:rgba(0,0,0,.16);--weft:rgba(255,255,255,.045)}}
*,*::before,*::after{box-sizing:border-box}html{-webkit-text-size-adjust:100%;text-size-adjust:100%}
body{margin:0;background:var(--bg);color:var(--text);font:420 18px/1.5 Anek,system-ui,sans-serif;overflow-x:clip;text-rendering:optimizeLegibility}
h1,h2,p,dl,dd,figure{margin:0}[hidden]{display:none!important}
.wrap{width:100%;max-width:1120px;margin-inline:auto;padding-inline:var(--gut)}
.skip{position:absolute;left:12px;top:-80px;z-index:9;background:var(--ink);color:var(--on-ink);padding:12px 18px;border-radius:12px;font-weight:600}.skip:focus{top:12px}
:focus-visible{outline:3px solid var(--text);outline-offset:3px;border-radius:8px}
.cloth{position:relative;overflow:hidden;color:var(--on-cloth);background-color:var(--cloth-b);background-image:repeating-linear-gradient(0deg,var(--warp) 0 1px,transparent 1px 4px),repeating-linear-gradient(90deg,var(--weft) 0 1px,transparent 1px 4px),radial-gradient(120% 90% at 28% 22%,var(--cloth-a),var(--cloth-b))}
.brand{padding-top:22px;font-weight:600;font-stretch:112%;font-size:19px}
h1{margin-top:clamp(20px,4vw,44px);font-size:clamp(42px,8.4vw,96px);line-height:1;font-weight:620;font-stretch:122%;letter-spacing:-.02em;text-wrap:balance}
.when{margin-top:14px;font-size:clamp(17px,1.8vw,21px);line-height:1.4;color:var(--on-cloth2);max-width:36em}
.pull{display:flex;align-items:flex-end;height:118px;margin-left:max(var(--gut),calc((100% - 1120px)/2 + var(--gut)))}
.turn{flex:1;height:45px;border:solid var(--on-cloth);border-width:5px 0 0 5px;border-top-left-radius:30px}
.pull svg{flex:none;display:block;margin:0 -1px 38px;overflow:visible}.pull path{fill:none;stroke:var(--on-cloth);stroke-width:5}.pull .gap{stroke:var(--cloth-b);stroke-width:13}
.tail{flex:0 0 clamp(16px,9vw,190px);height:45px;border-top:5px solid var(--on-cloth)}
main{position:relative;padding-bottom:72px}
main::before{content:"";position:absolute;left:var(--gut);top:0;bottom:0;width:5px;background:var(--thread);border-radius:0 0 5px 5px}
section,footer{position:relative;margin-left:var(--in);padding-top:clamp(40px,6vw,68px)}
h2{position:relative;font-size:clamp(25px,3vw,34px);line-height:1.12;font-weight:600;font-stretch:112%;margin-bottom:.55em;text-wrap:balance}
h2::before{content:"";position:absolute;left:calc(-1*var(--in) - 6.5px);top:.12em;width:18px;height:18px;border-radius:50%;background:var(--thread);border:4px solid var(--bg);box-sizing:content-box;margin:-4px}
.two{display:grid;gap:22px clamp(32px,6vw,80px)}
.big>b{display:block;font-size:clamp(72px,14vw,148px);line-height:.92;font-weight:400;font-stretch:125%;letter-spacing:-.03em;font-feature-settings:"tnum"}
.big>b.long{font-size:clamp(46px,9.5vw,112px)}
.big>span{display:block;margin-top:.5em;font-size:20px;font-weight:560}
.lead{font-size:20px;font-weight:560;margin-bottom:10px}
.soft{color:var(--text2);font-size:17px;max-width:40em;text-wrap:pretty}.soft+.soft{margin-top:10px}.two .soft{margin-top:10px}
.v{display:grid;grid-template-columns:1fr auto;gap:2px 16px;padding:10px 0;align-items:baseline}.v b{font-weight:600}.v b+span{font-feature-settings:"tnum";font-weight:600}
.v small{color:var(--text2);font-size:15px;font-weight:420}.v i{grid-column:1/-1;height:6px;border-radius:0 4px 4px 0;background:var(--thread);min-width:4px}
.three{display:grid;gap:0;margin-bottom:18px}.three>div{display:flex;flex-wrap:wrap;justify-content:space-between;align-items:baseline;gap:0 16px;padding:14px 0;border-bottom:1px solid var(--line)}
dt{font-size:20px;font-weight:560}.three dd{font-size:clamp(42px,12.6vw,56px);line-height:1;font-weight:400;font-stretch:125%;letter-spacing:-.02em;font-feature-settings:"tnum"}
.three.wide dd:not(.sub){font-size:clamp(33px,10.4vw,56px)}
.three .sub{flex-basis:100%;font-size:16px;line-height:1.4;font-stretch:100%;font-weight:420;letter-spacing:0;color:var(--text2)}
button{min-height:48px;padding:10px 20px;border:0;border-radius:16px;background:var(--surface2);color:var(--text);font:600 17px/1.2 Anek,system-ui,sans-serif;cursor:pointer}
button.ink,.pick [aria-pressed=true]{background:var(--ink);color:var(--on-ink)}
#gate p+p{margin-top:18px}#gate p{max-width:38em}
.pick{display:inline-flex;gap:4px;padding:4px;border-radius:20px;background:var(--surface2);margin-bottom:22px}.pick button{padding-inline:clamp(12px,4vw,22px)}
figcaption{font-weight:600;font-size:18px;margin-bottom:6px}
.cloth-of{position:relative;min-height:212px;touch-action:pan-y}.cloth-of svg{display:block;width:100%;height:212px;overflow:visible}
.cloth-of text{font:500 14px Anek,system-ui,sans-serif;fill:var(--text2);font-feature-settings:"tnum"}
.warp{stroke:var(--line);stroke-width:1}.fill{stroke:var(--thread);stroke-width:1.5;opacity:.34}.rule{stroke:var(--line);stroke-width:1}.base{stroke:var(--strong);stroke-width:1}
.cord{fill:none;stroke:var(--thread);stroke-width:4;stroke-linejoin:round;stroke-linecap:round}.twist{fill:none;stroke:var(--bg);stroke-width:4;stroke-dasharray:1 6;opacity:.42}
.soon{fill:none;stroke:var(--thread);stroke-width:2.5;stroke-dasharray:1 7;stroke-linecap:round}.knot{fill:var(--thread);stroke:var(--bg);stroke-width:2.5}.open{fill:var(--bg);stroke:var(--thread);stroke-width:3}.hair{stroke:var(--strong);stroke-width:1}
.tip{position:absolute;top:0;left:0;pointer-events:none;padding:8px 12px;border-radius:12px;background:var(--ink);color:var(--on-ink);font-size:15px;line-height:1.3;white-space:nowrap}.tip b{font-size:18px;font-weight:600}
.empty{display:grid;align-content:center;min-height:212px;padding:20px 22px;border-radius:20px;color:var(--text2);background:repeating-linear-gradient(90deg,var(--line) 0 1px,transparent 1px 12px),var(--surface)}.empty span{max-width:24em;padding:4px 0;background:var(--surface)}
summary{min-height:48px;display:inline-flex;align-items:center;font-weight:600;cursor:pointer;text-decoration:underline;text-underline-offset:.2em}
details{margin-top:12px}.scroll{overflow-x:auto;max-height:420px;border:1px solid var(--line);border-radius:16px;background:var(--surface)}table{border-collapse:collapse;width:100%;font-size:16px;font-feature-settings:"tnum"}
th,td{padding:9px 14px;text-align:right;white-space:nowrap}th{font-weight:600}th:first-child,td:first-child{text-align:left}tbody tr{border-top:1px solid var(--line)}
.post{padding:20px 22px;border-radius:20px;background:var(--tint);margin-bottom:12px;display:grid;gap:14px;justify-items:start}.post p{font-size:21px;line-height:1.35;font-weight:540}.post button{background:var(--ink);color:var(--on-ink)}
footer{display:flex;flex-wrap:wrap;gap:12px}footer .soft{flex-basis:100%}
.said{position:sticky;bottom:16px;margin:16px 0 0 var(--in);width:max-content;max-width:calc(100% - var(--in));padding:12px 18px;border-radius:14px;background:var(--ink);color:var(--on-ink);font-weight:560}.said:empty{visibility:hidden}
.sr{position:absolute;width:1px;height:1px;overflow:hidden;clip-path:inset(50%);white-space:nowrap}
#line-note{margin-top:18px}
@media(min-width:780px){:root{--in:44px}.two{grid-template-columns:1fr 1fr}.lines{column-gap:48px}
.three{grid-template-columns:repeat(3,1fr);gap:0 40px}.three>div{flex-direction:column;flex-wrap:nowrap;justify-content:flex-start;align-items:flex-start;gap:10px;border:0;border-top:1px solid var(--line);padding:18px 0}.three dd:not(.sub){font-size:clamp(48px,6.4vw,84px)}.three.wide dd:not(.sub){font-size:clamp(34px,4.2vw,56px)}.three .sub{flex-basis:auto}}`;

// Goes into the page as it stands. C: {name, repo, worth}.
const SCRIPT = String.raw`
var KEY='numbers-key',GOT='numbers-downloads',$=function(i){return document.getElementById(i)},key='',before='',last=null,got=null,range=30,loadedAt=0,turn=0;
var still=!window.matchMedia||matchMedia('(prefers-reduced-motion: reduce)').matches;
function kept(k,v){try{if(v===undefined)return localStorage.getItem(k)||'';if(v)localStorage.setItem(k,v);else localStorage.removeItem(k)}catch(e){}return ''}
function num(n){return n.toLocaleString('en-US')}
function date(iso,o){return new Date(iso+'T00:00:00Z').toLocaleDateString('en-GB',Object.assign({timeZone:'UTC',day:'numeric',month:'long',year:'numeric'},o))}
function brief(iso){return date(iso,{month:'short',year:undefined})}
function make(tag,cls,text){var e=document.createElement(tag);if(cls)e.className=cls;if(text!==undefined)e.textContent=text;return e}
function say(t){$('said').textContent=t;clearTimeout(say.t);if(t)say.t=setTimeout(function(){$('said').textContent=''},5000)}

/* A number that counts up when it is first seen. What a screen reader reads is always the whole number. */
function show(id,n){var e=$(id),from=e.shown||0;e.shown=n;e.classList.toggle('long',num(n).length>4);e.textContent='';
var see=make('span','',num(n)),read=make('span','sr',num(n));see.setAttribute('aria-hidden','true');e.append(see,read);
if(still||n===from||!window.IntersectionObserver)return;
var o=new IntersectionObserver(function(l){if(!l.some(function(x){return x.isIntersecting}))return;o.disconnect();var t0=performance.now(),long=Math.min(1100,300+Math.abs(n-from)*60);
(function step(t){var k=Math.min(1,Math.max(0,(t-t0)/long)),v=1-Math.pow(1-k,3);if(!see.isConnected)return;see.textContent=num(Math.round(from+(n-from)*v));if(k<1)requestAnimationFrame(step)})(t0)});o.observe(e)}

function gate(title,text,again){$('all').hidden=true;$('gate').hidden=false;$('gate-title').textContent=title;$('gate-text').textContent=text;$('gate-do').hidden=!again;$('main').removeAttribute('aria-busy')}
function closed(){gate('Open this page with your link','The numbers are private. Open the link that was made for you, or point the phone\u2019s camera at its square code. This device then remembers it.',false)}

/* The key comes behind the # of the link. It is taken out of the address line at once, so that nobody reads it there. */
function take(){var h=location.hash.slice(1);if(!h||h==='main')return false;history.replaceState(null,'',location.pathname);
if(!/^[A-Za-z0-9_-]{43}$/.test(h))return false;before=kept(KEY);key=h;kept(KEY,h);return true}

function ask(url,o){var c=window.AbortController?new AbortController():null,t=setTimeout(function(){if(c)c.abort()},12000);
return fetch(url,Object.assign({credentials:'omit',referrerPolicy:'no-referrer',signal:c?c.signal:undefined},o)).then(function(r){clearTimeout(t);return r},function(e){clearTimeout(t);throw e})}

function load(){if(!key)return closed();var mine=++turn;if(last===null)gate('One moment','The numbers are being fetched.',false);$('main').setAttribute('aria-busy','true');
ask('/v1/numbers',{headers:{Authorization:'Bearer '+key},cache:'no-store'}).then(function(r){
if(mine!==turn)return;
if(r.status===401){if(before&&before!==key){key=before;before='';kept(KEY,key);say('That link does not open the numbers. The one from before is used.');return load()}last=null;return gate('This link does not open the numbers','It may be incomplete, or a newer one was made. Open the newest link.',true)}
if(r.status===429)return trouble('Too many tries','Wait a minute, then try again.');
if(r.status===404){last=null;return gate('The numbers are not switched on','The service has no operator key, or one that is too short.',true)}
if(!r.ok)return trouble('The service has a problem','It answered, but without the numbers. Try again in some minutes.');
return r.json().then(function(j){if(mine!==turn)return;before='';last=j;loadedAt=Date.now();draw()})
}).catch(function(){if(mine===turn)trouble('The service does not answer','Look whether this device is online, then try again.')});
downloads(mine)}
/* What was there stays on the page: old numbers, with their time in the heading, are better than none. */
function trouble(title,text){$('main').removeAttribute('aria-busy');if(last)say(title+'. '+text);else gate(title,text,true)}

function downloads(mine){if(!C.repo){got={none:true};return drawDownloads()}
var all=[];(function page(n){return ask('https://api.github.com/repos/'+C.repo+'/releases?per_page=100&page='+n,{headers:{Accept:'application/vnd.github+json'}}).then(function(r){if(!r.ok)throw r.status;return r.json()}).then(function(l){all=all.concat(l);if(l.length===100&&n<10)return page(n+1)})})(1).then(function(){
if(mine!==turn)return;
var v=all.map(function(r){var files=(r.assets||[]).filter(function(a){return /[.]apk$/i.test(a.name)});return {name:String(r.name||r.tag_name),date:String(r.published_at||r.created_at||'').slice(0,10),files:files.length,n:files.reduce(function(s,a){return s+(a.download_count||0)},0)}}).filter(function(x){return x.files});
got={at:Date.now(),v:v,n:v.reduce(function(s,x){return s+x.n},0),fresh:true};kept(GOT,JSON.stringify(got));drawDownloads()
},function(){if(mine!==turn)return;got=null;try{got=JSON.parse(kept(GOT))}catch(e){}if(got)got.fresh=false;else got={gone:true};drawDownloads()})}

function drawDownloads(){if(!last||!got)return;var none=got.none||got.gone,box=$('versions');box.textContent='';
$('get').hidden=!!none;$('get-word').textContent=none?(got.none?'There is no list of downloads':'GitHub does not answer just now'):got.n===1?'time the app was downloaded':'times the app was downloaded';
if(none){$('get-note').textContent=got.none?'The app is not given out through GitHub.':'The downloads are counted there. Everything else on this page is up to date.'}
else{show('get',got.n);
$('get-note').textContent=(got.fresh?'':'GitHub does not answer just now. This is its count of '+when(got.at)+'. ')+'GitHub counts every download of the installer. It cannot tell two people from one who downloads twice, or from our own checks.';
var top=Math.max.apply(null,got.v.map(function(x){return x.n}).concat(1)),rest=null;
got.v.forEach(function(x,i){var e=make('div','v'),b=make('b','',x.name+' '),bar=make('i');if(x.date)b.append(make('small','',date(x.date,{month:'short'})));e.append(b,make('span','',num(x.n)),bar);bar.style.width=(100*x.n/top)+'%';if(!x.n)bar.style.visibility='hidden';
if(i===5){rest=make('details');rest.append(make('summary','','Older versions'));box.append(rest)}(rest||box).append(e)});
if(!got.v.length)box.append(make('p','soft','No version has been given out yet.'))}
posts()}

function when(ms){return new Date(ms).toLocaleString('en-GB',{timeZone:'Asia/Kolkata',day:'numeric',month:'long',year:'numeric',hour:'2-digit',minute:'2-digit',hour12:false}).replace(' at ',', ')}
function draw(){$('gate').hidden=true;$('all').hidden=false;$('main').removeAttribute('aria-busy');var n=last.now;
$('when').textContent='As of '+when(last.at)+', India\u2019s time. Every day here is a day in India.';
show('accounts',n.accounts);$('accounts-word').textContent=n.accounts===1?'account at this moment':'accounts at this moment';
$('accounts-more').textContent=(n.fresh?num(n.fresh)+' new today so far':'None new today so far')+'. Signed in on '+num(n.phones)+(n.phones===1?' phone.':' phones.');
$('left').textContent=last.left?(last.left===1?'One account of our own tests is':num(last.left)+' accounts of our own tests are')+' left out, here and everywhere below.':'';
document.querySelector('.three').classList.toggle('wide',num(n.month).length>5);show('today',n.today);show('week',n.week);show('month',n.month);var w=last.words;$('words-of').hidden=!w;if(w)$('words').textContent=num(w.open)+' open, '+num(w.waiting)+' waiting, '+num(w.opened)+' opened this month.';lines(true);rows();drawDownloads();posts()}

function points(what){var l=last.days.map(function(d){return {date:d.date,n:d[what]}}).filter(function(d){return d.date<last.today});l.push({date:last.today,n:last.now[what],open:true});
if(range){var from=Date.parse(last.today)-(range-1)*864e5;l=l.filter(function(d){return Date.parse(d.date)>=from})}return l}
function lines(move){$('no-days').hidden=!!last.days.length;$('days').hidden=!last.days.length;if(!last.days.length){$('line-note').textContent='';return}
[].forEach.call(document.querySelectorAll('.pick button'),function(b){b.setAttribute('aria-pressed',String(+b.dataset.days===range))});
weave($('line-accounts'),points('accounts'),'Accounts',['account','accounts'],move);weave($('line-today'),points('today'),'Active on the day',['active account','active accounts'],move);
var d=last.days;$('line-note').textContent=d.length?'The open knot is today, which is not over yet. The days are kept since '+date(d[0].date)+', for two years.':''}

/* The line: a warp thread for each day, the cord woven through them, a full knot at the last whole day and an open one at today. */
function weave(box,l,name,word,move){box.textContent='';
if(l.length<2){var e=make('p','empty');e.append(make('span','','No whole day lies in this time.'));return void box.append(e)}
var NS='http://www.w3.org/2000/svg',W=Math.max(200,box.clientWidth),H=212,R=W-10,T=26,B=H-28,t=l.map(function(d){return Date.parse(d.date)/864e5}),t0=t[0],t1=t[t.length-1];
var most=Math.max.apply(null,l.map(function(d){return d.n}).concat(1)),step=[1,2,5].reduce(function(a,m){for(var p=1;p<1e9;p*=10)if(m*p>=most/3&&(a===0||m*p<a))a=m*p;return a},0),top=Math.ceil(most/step)*step,L=10+9*num(top).length;
function X(d){return L+8+(R-L-8)*(d-t0)/(t1-t0)}function Y(n){return B-(B-T)*n/top}
function el(tag,at,to){var e=document.createElementNS(NS,tag);for(var k in at)e.setAttribute(k,at[k]);(to||s).appendChild(e);return e}
var s=document.createElementNS(NS,'svg');s.setAttribute('viewBox','0 0 '+W+' '+H);s.setAttribute('role','img');
s.setAttribute('aria-label',name+': '+l[0].n+' on '+date(l[0].date)+', '+l[l.length-1].n+' on '+date(l[l.length-1].date)+' so far. Every day stands in the table below.');box.append(s);
for(var v=step;v<=top;v+=step)el('line',{class:'rule',x1:L,x2:W,y1:Y(v),y2:Y(v)});
var days=t1-t0,each=Math.max(1,Math.ceil(days*7/(R-L))),id='c'+Math.random().toString(36).slice(2),clip=el('clipPath',{id:id}),rect=el('rect',{x:-10,y:0,width:W+20,height:H},clip),g=el('g',{'clip-path':'url(#'+id+')'});
var whole=l.filter(function(d){return !d.open}),path='',was=-9;
l.forEach(function(d,i){if((t1-t[i])%each===0){el('line',{class:'warp',x1:X(t[i]),x2:X(t[i]),y1:T,y2:B},g);el('line',{class:'fill',x1:X(t[i]),x2:X(t[i]),y1:Y(d.n),y2:B},g)}});
el('line',{class:'base',x1:L,x2:W,y1:B,y2:B});
whole.forEach(function(d,i){var gap=t[i]-was!==1;path+=(gap?'M':'L')+X(t[i]).toFixed(1)+' '+Y(d.n).toFixed(1)+(gap?'h.01':'');was=t[i]});
var a=whole[whole.length-1],z=l[l.length-1],ta=t[l.length-2];
el('path',{class:'cord',d:path},g);el('path',{class:'twist',d:path},g);
if(t1-ta===1)el('path',{class:'soon',d:'M'+X(ta)+' '+Y(a.n)+'L'+X(t1)+' '+Y(z.n)},g);
el('circle',{class:'knot',cx:X(ta),cy:Y(a.n),r:6},g);el('circle',{class:'open',cx:X(t1),cy:Y(z.n),r:5},g);
for(v=step;v<=top;v+=step)el('text',{x:0,y:Y(v)+5}).textContent=num(v);
el('text',{x:L,y:H-6}).textContent=brief(l[0].date);el('text',{x:W,y:H-6,'text-anchor':'end'}).textContent='today';
if(days>=6&&W>300){var m=Math.round((t0+t1)/2);el('text',{x:X(m),y:H-6,'text-anchor':'middle'}).textContent=brief(new Date(m*864e5).toISOString().slice(0,10))}
var hair=el('line',{class:'hair',y1:T-8,y2:B,visibility:'hidden'}),dot=el('circle',{class:'knot',r:6,visibility:'hidden'}),tip=make('div','tip');tip.hidden=true;box.append(tip);
function off(){tip.hidden=true;hair.setAttribute('visibility','hidden');dot.setAttribute('visibility','hidden')}
function on(ev){var r=s.getBoundingClientRect(),x=(ev.clientX-r.left)*W/r.width,i=0;t.forEach(function(d,j){if(Math.abs(X(d)-x)<Math.abs(X(t[i])-x))i=j});var d=l[i],px=X(t[i]);
hair.setAttribute('x1',px);hair.setAttribute('x2',px);hair.setAttribute('visibility','visible');dot.setAttribute('cx',px);dot.setAttribute('cy',Y(d.n));dot.setAttribute('visibility','visible');
tip.textContent='';tip.append(make('b','',num(d.n)),' '+word[d.n===1?0:1]+(d.open?' so far':''),make('br'),date(d.date));tip.hidden=false;var w=tip.offsetWidth;tip.style.transform='translate('+Math.max(0,Math.min(W-w,px-w/2))+'px,'+(Y(d.n)>92?0:Math.min(H-60,Y(d.n)+16))+'px)'}
s.onpointermove=on;s.onpointerdown=on;s.onpointerleave=function(ev){if(ev.pointerType!=='touch')off()};s.onpointercancel=off;
if(move&&!still){var b0=performance.now();(function grow(n){var k=Math.min(1,Math.max(0,(n-b0)/900));rect.setAttribute('width',(W+20)*(1-Math.pow(1-k,3)));if(k<1&&s.isConnected)requestAnimationFrame(grow)})(b0)}}

function rows(){var b=$('rows');b.textContent='';var l=last.days.filter(function(d){return d.date<last.today}).concat(Object.assign({date:last.today,open:true},last.now)).reverse();
l.forEach(function(d){var r=make('tr'),h=make('th','',date(d.date,{month:'short'})+(d.open?', so far':''));h.scope='row';r.append(h);['accounts','fresh','today','week','month','phones'].forEach(function(k){r.append(make('td','',num(d[k])))});b.append(r)})}

/* Only what is true to the letter: downloads are downloads, accounts are accounts. */
function posts(){if(!last)return;var box=$('posts'),n=last.now,day=date(last.today),l=[];box.textContent='';
if(got&&got.fresh&&got.n>=C.worth.downloads)l.push(C.name+' has been downloaded '+num(got.n)+' times (as of '+day+').');
if(n.accounts>=C.worth.accounts)l.push(C.name+' has '+num(n.accounts)+' accounts (as of '+day+').');
if(n.month>=C.worth.month)l.push('In the last 30 days, '+C.name+' was at work on the phones of '+num(n.month)+' accounts (as of '+day+').');
if(!l.length)return void box.append(make('p','soft','Not yet, and that is fine: every thread starts short. A sentence appears here once a number helps you, from '+C.worth.downloads+' downloads, '+C.worth.accounts+' accounts, or '+C.worth.month+' accounts active in 30 days.'));
l.forEach(function(x){var e=make('div','post'),b=make('button','','Copy');b.type='button';b.setAttribute('aria-label','Copy: '+x);b.onclick=function(){copy(x,function(ok){say(ok?'Copied':'Please copy it by hand')})};e.append(make('p','',x),b);box.append(e)})}
function copy(t,then){function old(){var e=document.createElement('textarea'),ok=false;e.value=t;e.readOnly=true;document.body.appendChild(e);e.select();try{ok=document.execCommand('copy')}catch(x){}e.remove();then(ok)}
if(navigator.clipboard&&navigator.clipboard.writeText)navigator.clipboard.writeText(t).then(function(){then(true)},old);else old()}

$('again').onclick=load;$('look').onclick=function(){load()};
$('forget').onclick=function(){turn++;key='';before='';last=null;got=null;kept(KEY,'');kept(GOT,'');$('when').textContent='Totals only. Never who somebody is, never what they write.';closed();$('gate-title').tabIndex=-1;$('gate-title').focus();say('Forgotten on this device')};
[].forEach.call(document.querySelectorAll('.pick button'),function(b){b.onclick=function(){range=+b.dataset.days;lines(true)}});
addEventListener('hashchange',function(){if(take())load()});
document.addEventListener('visibilitychange',function(){if(!document.hidden&&key&&Date.now()-loadedAt>3e5)load()});
var wide=innerWidth;addEventListener('resize',function(){if(innerWidth===wide)return;wide=innerWidth;if(last)lines(false)});
if(!take())key=kept(KEY);load();
`;
