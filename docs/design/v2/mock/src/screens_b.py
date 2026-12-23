from core import *

CSS_B = """
.s-conv{background:var(--dg)}
.s-conv .tb{background:var(--dg)}
.cv-threads{position:absolute;left:0;top:100px;width:412px;bottom:96px;z-index:1}
.cv-body{position:absolute;left:0;right:0;top:100px;bottom:96px;display:flex;flex-direction:column;justify-content:flex-end;padding:0 0 10px;z-index:2;overflow:hidden}
.msg{position:relative;max-width:300px;margin:3px 0}
.msg.in{align-self:flex-start;margin-left:32px}
.msg.out{align-self:flex-end;margin-right:14px}
.msg.first{margin-top:12px}
.bub{border-radius:20px;padding:10px 14px 8px;position:relative}
.msg.in .bub{background:var(--dt);color:var(--text)}
.msg.out .bub{background:var(--bubbleOut);color:var(--onBubbleOut)}
.msg.in.first .bub{border-top-left-radius:6px}
.msg.out.first .bub{border-top-right-radius:6px}
.msg.in.first:before{content:"";position:absolute;left:-16px;top:14px;width:16px;height:2.5px;background:var(--d)}
.msg.in.first:after{content:"";position:absolute;left:-22px;top:9px;width:12px;height:12px;border-radius:6px;background:var(--d);box-shadow:0 0 0 2.5px var(--dg)}
.meta{display:inline-flex;align-items:center;gap:4px;float:right;margin:7px 0 -2px 12px;font-size:12px;line-height:14px;font-weight:520;font-feature-settings:"tnum";opacity:.78}
.msg.out .meta{color:var(--bubbleOutMeta);opacity:1}
.quote{border-radius:12px;padding:7px 10px 7px 12px;margin:0 -6px 8px;background:rgba(255,255,255,.09);border-left:3px solid var(--d)}
.dark .quote{background:rgba(0,0,0,.07)}
.quote b{display:block;font-size:13px;line-height:17px;font-weight:650;color:var(--d)}
.dark .msg.out .quote b{color:var(--d)}
.quote span{font-size:14px;line-height:19px;opacity:.85}
.day{align-self:center;display:flex;align-items:center;gap:8px;margin:8px 0 4px;font-size:12.5px;font-weight:600;color:var(--text2);letter-spacing:.4px}
.nowline{position:relative;height:34px;margin:14px 0 2px;display:flex;align-items:center;justify-content:center}
.nowline span{background:var(--dg);padding:0 10px;font-size:12.5px;font-weight:650;color:var(--text);letter-spacing:.4px;position:relative;z-index:2;font-feature-settings:"tnum"}
.nowline svg{position:absolute;left:0;top:0}
.msg.future .bub{background:transparent;color:var(--text);box-shadow:none;border:1.6px dashed var(--lineStrong);border-top-right-radius:6px}
.sched{display:flex;align-items:center;gap:6px;font-size:12.5px;font-weight:650;color:var(--text2);margin:0 4px 5px 0;justify-content:flex-end;font-feature-settings:"tnum"}
.voice{display:flex;align-items:center;gap:10px;width:262px;padding:2px 0}
.voice .pb{width:40px;height:40px;border-radius:20px;background:var(--onBubbleOut);color:var(--bubbleOut);display:flex;align-items:center;justify-content:center;flex:none}
.card{border-radius:20px;overflow:hidden;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line)}
.msg.in.first .card{border-top-left-radius:6px}
.evd{display:flex;gap:14px;padding:14px}
.evd .dt{width:58px;flex:none;border-radius:14px;background:var(--d);color:var(--don);display:flex;flex-direction:column;align-items:center;justify-content:center;height:66px}
.evd .dt b{font-size:30px;line-height:30px;font-weight:600;font-stretch:118%;font-feature-settings:"tnum"}
.evd .dt span{font-size:11px;font-weight:700;letter-spacing:.8px}
.evf{display:flex;align-items:center;gap:8px;padding:0 14px 12px}
.composer{position:absolute;left:0;right:0;bottom:24px;height:72px;display:flex;align-items:center;gap:8px;padding:0 12px 0 8px;background:var(--dg);z-index:4}
.composer .fld{flex:1;height:52px;border-radius:26px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);display:flex;align-items:center;padding:0 8px 0 16px;gap:12px;color:var(--text2)}
.composer .rb{width:52px;height:52px;border-radius:26px;background:var(--ink);color:var(--onInk);display:flex;align-items:center;justify-content:center;flex:none}
.composer .att{width:44px;height:44px;display:flex;align-items:center;justify-content:center;color:var(--text)}
.scrim{position:absolute;inset:0;background:var(--scrim);opacity:.42;z-index:7}
.sheet{position:absolute;left:0;right:0;bottom:0;background:var(--surface);border-radius:32px 32px 0 0;z-index:8;padding:0 20px}
.grab{display:block;margin:0 auto}
.s-attach .rec{display:flex;gap:8px;margin:6px -20px 0;padding:0 20px;overflow:hidden}
.s-attach .rec .t{position:relative;flex:none}
.s-attach .rec .sel{position:absolute;right:8px;top:8px;width:26px;height:26px;border-radius:13px;border:2px solid #fff;background:rgba(0,0,0,.25)}
.s-attach .rec .sel.on{background:var(--ink);color:var(--onInk);display:flex;align-items:center;justify-content:center;font-size:13px;font-weight:700;border-color:var(--bg)}
.s-attach .opts{display:flex;align-items:center;gap:8px;margin:14px 0 6px}
.s-attach .grid{margin-top:16px;display:flex;flex-direction:column;gap:10px}
.s-attach .str{display:grid;grid-template-columns:repeat(4,1fr);position:relative}
.s-attach .sl{position:absolute;left:0;top:28px}
.s-attach .gi{display:flex;flex-direction:column;align-items:center;gap:7px}
.s-attach .gi span.t{position:relative;width:64px;height:64px;border-radius:32px;background:var(--bg);box-shadow:inset 0 0 0 1.5px var(--lineStrong);display:flex;align-items:center;justify-content:center;color:var(--text)}
.s-attach .gi span.l{font-size:14px;font-weight:540;color:var(--text)}
.s-sched .chs{display:flex;gap:8px;flex-wrap:wrap;margin-top:14px}
.s-sched .days{display:flex;gap:6px;margin-top:16px}
.s-sched .days span{flex:1;height:58px;border-radius:16px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);display:flex;flex-direction:column;align-items:center;justify-content:center;font-size:12px;font-weight:560;color:var(--text2)}
.s-sched .days span b{font-size:19px;line-height:21px;font-weight:620;color:var(--text);font-stretch:110%;font-feature-settings:"tnum"}
.s-sched .days span.on{background:var(--ink);color:var(--onInk);box-shadow:none}.s-sched .days span.on b{color:var(--onInk)}
.s-call{background:var(--dg)}
.s-video{background:#111}
.vtop{position:absolute;left:0;right:0;top:0;height:200px;background:linear-gradient(rgba(0,0,0,.55),rgba(0,0,0,0));z-index:2}
.vbar{position:absolute;left:16px;right:16px;bottom:44px;height:88px;border-radius:34px;background:var(--surface);display:flex;align-items:center;justify-content:space-around;padding:0 8px;z-index:4;box-shadow:0 10px 30px rgba(0,0,0,.3)}
.vbar .cb{width:56px;height:56px;border-radius:28px;background:var(--surface2);color:var(--text);display:flex;align-items:center;justify-content:center}
.vbar .cb.on{background:var(--ink);color:var(--onInk)}
.vbar .end{width:76px;height:56px;border-radius:28px;background:var(--danger);color:var(--onDanger);display:flex;align-items:center;justify-content:center}
.s-status{background:#0b0b0b}
"""

def state_glyph(kind):
    g = {"sent": '<circle cx="7" cy="7" r="4.2" fill="none" stroke="currentColor" stroke-width="1.4"/>',
         "delivered": '<circle cx="7" cy="7" r="4.2" fill="none" stroke="currentColor" stroke-width="1.4"/><circle cx="7" cy="7" r="1.7" fill="currentColor"/>',
         "read": '<path d="M2.5 7c0-5.5 9-5.5 9 0s-9 5.5-9 0" fill="currentColor"/>'}[kind]
    return f'<svg width="14" height="14" viewBox="0 0 14 14">{g}</svg>'

def string_wave(w, h, played=0.38, seed=3):
    """Voice note as a plucked string: one continuous line whose amplitude follows the loudness."""
    import random; random.seed(seed)
    env = [0.25 + 0.75*abs(math.sin(i*0.37 + seed)) * (0.5 + 0.5*random.random()) for i in range(60)]
    pts = []
    for i in range(241):
        t = i/240; e = env[min(59, int(t*59))]; y = h/2 + (h/2 - 2)*e*math.sin(t*2*math.pi*22)
        pts.append((t*w, y))
    cut = int(240*played)
    a = "M" + " L".join(f"{x:.1f} {y:.1f}" for x, y in pts[:cut+1]); b = "M" + " L".join(f"{x:.1f} {y:.1f}" for x, y in pts[cut:])
    return f'<svg width="{w}" height="{h}" viewBox="0 0 {w} {h}"><path d="{b}" fill="none" stroke="currentColor" stroke-opacity=".38" stroke-width="1.5"/><path d="{a}" fill="none" stroke="currentColor" stroke-width="1.8"/><circle cx="{pts[cut][0]:.1f}" cy="{h/2}" r="5" fill="currentColor"/></svg>'

def mapcard(w, h, dn):
    return f'''<svg width="{w}" height="{h}" viewBox="0 0 {w} {h}" style="display:block"><rect width="{w}" height="{h}" fill="var(--surface2)"/>
<path d="M-10 {h*.72} C{w*.3} {h*.6} {w*.5} {h*.95} {w+10} {h*.78}" stroke="var(--woad-tint)" stroke-width="16" fill="none"/>
<rect x="{w*.62}" y="{h*.08}" width="{w*.3}" height="{h*.32}" rx="8" fill="var(--moss-tint)"/>
<g stroke="var(--surface)" stroke-width="9" fill="none" stroke-linecap="round"><path d="M-5 {h*.35} H{w+5}"/><path d="M{w*.3} -5 V{h+5}"/><path d="M{w*.55} {h*.35} L{w*.8} {h+5}"/></g>
<g stroke="var(--line)" stroke-width="1" fill="none"><path d="M-5 {h*.18} H{w*.3}M{w*.12} -5 V{h}M{w*.3} {h*.6} H{w+5}"/></g>
<path d="M{w*.14} {h*.84} C{w*.24} {h*.6} {w*.28} {h*.4} {w*.42} {h*.36} S{w*.6} {h*.46} {w*.66} {h*.6}" stroke="var(--{dn})" stroke-width="3" fill="none" stroke-dasharray="1 0" stroke-linecap="round"/>
<circle cx="{w*.66}" cy="{h*.6}" r="15" fill="var(--{dn})" opacity=".18"/><circle cx="{w*.66}" cy="{h*.6}" r="7" fill="var(--{dn})" stroke="var(--surface)" stroke-width="2.5"/></svg>'''

def conv_header(name, status, dn, stroke):
    return f'''<div class="tb back" style="{dye(dn)}"><span class="ib">{ic("back")}</span>{mark(stroke, dn, 40)}<div style="margin-left:10px;flex:1;min-width:0"><div class="title" style="font-stretch:112%;line-height:24px">{name}</div><div class="caption t2">{status}</div></div>
<span class="ib">{ic("video")}</span><span class="ib">{ic("calls")}</span><span class="ib" style="width:40px">{ic("more")}</span></div>'''

def conv_threads(top=100, bottom=96, now=None):
    h = 892 - top - bottom; n = h - 122 if now is None else now
    return f'''<svg class="cv-threads" width="412" height="{h}" viewBox="0 0 412 {h}">{SOFT}{cord(f"M10 -4V{n}", "var(--d)", 4)}
<path d="M10 {n}V{h}" stroke="var(--d)" stroke-width="2.4" stroke-dasharray="3 6" stroke-linecap="round"/></svg>'''

def conv_body():
    return f'''<div class="cv-body">
<div class="day">TODAY</div>
<div class="msg in first"><div class="bub">Are we still on for Sunday?<span class="meta">21:58</span></div></div>
<div class="msg out first"><div class="bub"><div class="quote"><b>Contact</b><span>Are we still on for Sunday?</span></div>Yes. I'll bring the big pot.<span class="meta">22:01 {state_glyph("read")}</span></div></div>
<div class="msg in first"><div style="display:flex;gap:4px">{photo("table", 138, 150, 0, "border-radius:6px 4px 4px 18px")}{photo("dusk", 138, 150, 0, "border-radius:4px 20px 20px 4px")}</div></div>
<div class="msg in"><div class="bub" style="padding-top:8px">The place, from last time<span class="meta">22:05</span></div></div>
<div class="msg out first"><div class="bub" style="padding:8px 12px 6px 8px"><div class="voice"><span class="pb">{ic("play", 0) if False else '<svg width="16" height="16" viewBox="0 0 16 16"><path d="M4 2.5v11l9.5-5.5z" fill="currentColor"/></svg>'}</span>{string_wave(140, 30)}<span style="display:flex;flex-direction:column;align-items:flex-end;gap:2px"><span class="micro" style="color:var(--bubbleOutMeta)">0:42</span><span class="meta" style="margin:0;float:none">22:12 {state_glyph("delivered")}</span></span></div></div></div>
<div class="msg in first"><div class="card" style="width:286px">{mapcard(286, 112, "woad")}<div style="padding:10px 14px 12px;display:flex;align-items:center;gap:10px"><div style="flex:1"><div class="titleS">Live location</div><div class="caption t2">Contact is sharing · 15 min left</div></div><span class="meta" style="margin:0">22:20</span></div></div></div>
<div class="msg in"><div class="card" style="width:286px"><div class="evd"><div class="dt"><span>SUN</span><b>27</b></div><div><div class="titleS">Sunday lunch</div><div class="bodyS t2">13:00 · the usual place</div><div class="caption t2" style="margin-top:4px">Going: Contact, You</div></div></div>
<div class="evf"><span class="chip on" style="height:34px">Going</span><span class="chip" style="height:34px">Maybe</span><span class="sp"></span><span class="meta" style="margin:0">22:24</span></div></div></div>
<div class="nowline"><svg width="412" height="34" viewBox="0 0 412 34"><path d="M10 17 H398" stroke="var(--lineStrong)" stroke-width="1"/><circle cx="10" cy="17" r="8" fill="var(--dg)" stroke="var(--d)" stroke-width="2.5"/><circle cx="10" cy="17" r="3" fill="var(--d)"/></svg><span>NOW · 22:41</span></div>
<div class="msg out first future" style="margin-top:6px"><div class="sched">{ic("clock", 15, 2.2)} Sends Sun 27 Dec, 12:15</div><div class="bub">Leaving now. See you at one.</div></div>
<svg style="position:absolute;left:3px;bottom:36px" width="16" height="16" viewBox="0 0 16 16"><circle cx="7" cy="8" r="6" fill="var(--dg)" stroke="var(--d)" stroke-width="2"/><path d="M7 5v3.2l2 1.3" stroke="var(--d)" stroke-width="1.6" fill="none" stroke-linecap="round"/></svg>
</div>'''

def composer(text=None):
    f = f'<span class="body" style="color:var(--text)">{text}</span>' if text else '<span class="body">Message</span>'
    btn = ic("send", 24, 2.2) if text else ic("mic", 24, 2)
    return f'<div class="composer"><span class="att">{ic("plus", 26, 2)}</span><div class="fld">{f}<span class="sp"></span>{ic("sticker", 22)}{ic("camera", 22)}</div><span class="rb">{btn}</span></div>'

def s_conv(th):
    return f'''<div style="{dye("woad")}position:absolute;inset:0;background:var(--dg)">{statusbar()}{conv_header("Contact", "Here now · encrypted", "woad", "wave")}
{conv_threads()}{conv_body()}{composer()}{gesture()}</div>'''

def s_attach(th):
    rec = ""
    for i, (k, sel) in enumerate([("table", "1"), ("dusk", "2"), ("sea", ""), ("person", "")]):
        rec += f'<span class="t">{photo(k, 112, 140, 18)}<span class="sel{" on" if sel else ""}">{sel}</span></span>'
    items = [("gallery", "Gallery"), ("camera", "Camera"), ("doc", "Document"), ("pin", "Location"), ("contact", "Contact"), ("audio", "Audio"),
             ("poll", "Poll"), ("event", "Event"), ("sticker", "Sticker"), ("draw", "Drawing"), ("list", "List"), ("game", "Game")]
    grid = ""
    for r in range(3):
        grid += f'<div class="str"><svg class="sl" width="372" height="8" viewBox="0 0 372 8">{cord("M-10 4 H382", "var(--lineStrong)", 2, shadow=False)}</svg>'
        grid += "".join(f'<div class="gi"><span class="t">{ic(k, 26, 1.8)}</span><span class="l">{l}</span></div>' for k, l in items[r*4:r*4+4]) + "</div>"
    grab = f'<svg class="grab" width="80" height="28" viewBox="0 0 80 28"><path d="M8 14 C24 14 30 20 40 20 S56 14 72 14" stroke="var(--lineStrong)" stroke-width="2" fill="none" stroke-linecap="round"/><circle cx="40" cy="20" r="3" fill="var(--lineStrong)"/></svg>'
    return f'''<div style="{dye("woad")}position:absolute;inset:0;background:var(--dg)">{statusbar()}{conv_header("Contact", "Here now · encrypted", "woad", "wave")}{conv_threads()}{conv_body()}{composer()}</div>
<div class="scrim"></div>
<div class="sheet" style="top:226px;{dye("woad")}">{grab}
<div style="display:flex;align-items:baseline"><span class="title">Recent</span><span class="sp"></span><span class="label" style="text-decoration:underline;text-underline-offset:4px">All photos</span></div>
<div class="rec" style="margin-top:12px">{rec}</div>
<div class="opts"><span class="chip on">{ic("hd", 18, 1.8)} HD</span><span class="chip">{ic("eye1", 18, 1.8)} View once</span><span class="sp"></span><span class="btn ink" style="height:44px;padding:0 18px;border-radius:15px;font-size:16px">Send 2</span></div>
<div class="caption t2">HD keeps full size. View once: opens a single time on their phone; it cannot stop a photo of the screen.</div>
<div class="grid">{grid}</div></div>{gesture()}'''

def s_sched(th):
    reel = ""
    for i in range(0, 13):
        y = 8 + i*15; hh = 6 + i//4; mm = (i % 4)*15
        major = mm == 0
        reel += f'<path d="M{26 if major else 34} {y} H44" stroke="var(--{"text" if major else "lineStrong"})" stroke-width="{1.6 if major else 1}"/>'
        if major: reel += f'<text x="0" y="{y+4}" font-size="13" font-weight="620" fill="var(--text)" style="font-feature-settings:\'tnum\'">{hh:02d}</text>'
    reel += '<path d="M54 0 V196" stroke="var(--ink)" stroke-width="2"/><circle cx="54" cy="128" r="12" fill="var(--bg)" stroke="var(--ink)" stroke-width="2.5"/><circle cx="54" cy="128" r="4.5" fill="var(--ink)"/><path d="M22 128 H42" stroke="var(--ink)" stroke-width="2.6"/>'
    grab = f'<svg class="grab" width="80" height="28" viewBox="0 0 80 28"><path d="M8 14 C24 14 30 20 40 20 S56 14 72 14" stroke="var(--lineStrong)" stroke-width="2" fill="none" stroke-linecap="round"/><circle cx="40" cy="20" r="3" fill="var(--lineStrong)"/></svg>'
    days = [("Today", "23"), ("Thu", "24"), ("Fri", "25"), ("Sat", "26"), ("Sun", "27"), ("Mon", "28")]
    dd = "".join(f'<span class="{"on" if d == "Thu" else ""}">{d}<b>{n}</b></span>' for d, n in days)
    return f'''<div style="{dye("woad")}position:absolute;inset:0;background:var(--dg)">{statusbar()}{conv_header("Contact", "Here now · encrypted", "woad", "wave")}{conv_threads()}{conv_body()}{composer("Call you at ten tomorrow?")}</div>
<div class="scrim"></div>
<div class="sheet" style="top:214px">{grab}
<div style="display:flex;align-items:center"><span class="headline">Send later</span><span class="sp"></span><span style="width:40px;height:40px;display:flex;align-items:center;justify-content:center">{ic("close")}</span></div>
<div class="chs"><span class="chip">In 1 hour</span><span class="chip on">Tomorrow 08:00</span><span class="chip">Sat 09:00</span><span class="chip">{ic("clock", 16, 2)} Other</span></div>
<div class="s-sched days">{dd}</div>
<div style="display:flex;align-items:center;margin-top:18px;gap:16px">
<div style="flex:1"><div class="caption t2" style="letter-spacing:.4px;font-weight:600">THURSDAY 24 DECEMBER</div><div class="numeral" style="font-size:84px;line-height:84px;margin-top:6px">08:00</div>
<div class="bodyS t2" style="margin-top:8px">Drag the thread, or type a time.</div></div>
<svg width="70" height="200" viewBox="0 0 70 200">{reel}</svg></div>
<div style="margin-top:14px;padding:12px 14px;border-radius:16px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);display:flex;gap:10px;align-items:flex-start">{ic("info", 20)}<span class="bodyS t2">It goes from this phone. If the phone is off at 08:00, it goes as soon as it is back on.</span></div>
<div class="btn ink full" style="margin-top:16px">{ic("clock", 22, 2)} Send tomorrow at 08:00</div></div>{gesture()}'''

def s_call(th):
    a = pluck_path(150, 60, 206, 892, 9, 2.5, 0.4); b = pluck_path(262, 60, 206, 892, 9, 2.5, 2.2)
    return f'''<div style="{dye("woad")}position:absolute;inset:0;background:var(--dg)">{statusbar()}
<svg style="position:absolute;left:0;top:0" width="412" height="892" viewBox="0 0 412 892">
<path d="{catmull([(120,40),(150,180),(206,330),(262,480),(290,640),(300,892)])}" fill="none" stroke="var(--d)" stroke-width="3"/>
<path d="{catmull([(292,40),(262,180),(206,330),(150,480),(122,640),(112,892)])}" fill="none" stroke="var(--ink)" stroke-width="2"/>
<circle cx="206" cy="330" r="96" fill="var(--dg)"/><circle cx="206" cy="330" r="96" fill="none" stroke="var(--d)" stroke-width="1.5" opacity=".5"/><circle cx="206" cy="330" r="112" fill="none" stroke="var(--d)" stroke-width="1" opacity=".22"/></svg>
<div style="position:absolute;left:126px;top:250px">{mark("wave", "woad", 160, sw=6)}</div>
<div style="position:absolute;left:0;right:0;top:96px;text-align:center"><div class="label t2" style="letter-spacing:.6px">VOICE CALL</div><div class="display" style="margin-top:6px;font-size:46px;line-height:50px">Contact</div><div class="bodyS t2" style="margin-top:4px">Encrypted · Messenger</div></div>
<div style="position:absolute;left:28px;right:28px;bottom:64px;display:flex;align-items:flex-end;justify-content:space-between">
<div style="display:flex;flex-direction:column;align-items:center;gap:8px"><span style="width:76px;height:76px;border-radius:38px;background:var(--danger);color:var(--onDanger);display:flex;align-items:center;justify-content:center">{ic("endcall", 32, 0)}</span><span class="label">Decline</span></div>
<div style="display:flex;flex-direction:column;align-items:center;gap:8px;margin-bottom:6px"><span style="width:56px;height:56px;border-radius:28px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);display:flex;align-items:center;justify-content:center">{ic("msg", 22)}</span><span class="caption t2">Message</span></div>
<div style="display:flex;flex-direction:column;align-items:center;gap:8px"><span style="width:76px;height:76px;border-radius:38px;background:var(--success);color:var(--bg);display:flex;align-items:center;justify-content:center">{ic("calls", 30, 2.2)}</span><span class="label">Accept</span></div></div>
<div class="caption t2" style="position:absolute;left:0;right:0;bottom:30px;text-align:center">Or slide the knot to either side</div>{gesture()}</div>'''

def braid(w, y, amp=6, dn="spruce"):
    a = "M" + " L".join(f"{x:.1f} {y + amp*math.sin(x/9)*(0.4+0.6*abs(math.sin(x/37))):.1f}" for x in range(0, w+1, 2))
    b = "M" + " L".join(f"{x:.1f} {y - amp*math.sin(x/9)*(0.4+0.6*abs(math.sin(x/37))):.1f}" for x in range(0, w+1, 2))
    return f'<path d="{a}" stroke="var(--{dn})" stroke-width="2.2" fill="none"/><path d="{b}" stroke="#fff" stroke-width="1.6" fill="none" opacity=".9"/>'

def s_video(th):
    return f'''{photo("person", 412, 892)}<div style="position:absolute;inset:0"><div class="vtop"></div>
<div style="position:relative;z-index:3;color:#fff">{statusbar()}
<div style="display:flex;align-items:center;padding:6px 20px 0 8px;gap:6px"><span style="width:44px;height:44px;display:flex;align-items:center;justify-content:center">{ic("back")}</span>
<div style="flex:1"><div class="title" style="font-stretch:112%">Host</div><div class="caption" style="opacity:.85;font-feature-settings:'tnum'">12:04 · Encrypted</div></div>
<span style="width:44px;height:44px;display:flex;align-items:center;justify-content:center">{ic("people", 22)}</span></div>
<svg style="display:block;margin:8px 0 0 20px" width="160" height="20" viewBox="0 0 160 20">{braid(160, 10, 6)}</svg></div>
<div style="position:absolute;right:16px;bottom:148px;z-index:3;border-radius:22px;overflow:hidden;box-shadow:0 0 0 2px rgba(255,255,255,.85),0 8px 24px rgba(0,0,0,.35)">{photo("self", 112, 156)}</div>
<div class="vbar"><span class="cb">{ic("micoff", 24)}</span><span class="cb on">{ic("video", 24)}</span><span class="cb">{ic("flip", 24)}</span><span class="cb">{ic("speaker", 24)}</span><span class="end">{ic("endcall", 30, 0)}</span></div>{gesture()}</div>'''

def s_status(th):
    segs = ""
    for i in range(4):
        x0 = 16 + i*96; x1 = x0 + 88
        col = "#fff" if i < 1 else "rgba(255,255,255,.4)"
        segs += f'<path d="M{x0} 6 H{x1}" stroke="{col}" stroke-width="2.4" stroke-linecap="round"/>'
        if i == 1: segs += f'<path d="M{x0} 6 H{x0+52}" stroke="#fff" stroke-width="2.4" stroke-linecap="round"/><circle cx="{x0+52}" cy="6" r="4" fill="#fff"/>'
    return f'''{photo("sea", 412, 892)}<div style="position:absolute;inset:0;background:linear-gradient(rgba(0,0,0,.45),rgba(0,0,0,0) 22%,rgba(0,0,0,0) 62%,rgba(0,0,0,.6))"></div>
<div style="position:absolute;inset:0;color:#fff">{statusbar()}<svg style="display:block" width="412" height="12" viewBox="0 0 412 12">{segs}</svg>
<div style="display:flex;align-items:center;gap:10px;padding:10px 8px 0 16px">{mark("hook", "moss", 40)}<div style="flex:1"><div class="titleS">Host</div><div class="caption" style="opacity:.85">2 hours ago</div></div><span style="width:44px;height:44px;display:flex;align-items:center;justify-content:center">{ic("more")}</span><span style="width:44px;height:44px;display:flex;align-items:center;justify-content:center">{ic("close")}</span></div>
<div style="position:absolute;left:24px;right:24px;bottom:120px" class="title">First swim of the winter. Cold, and worth it.</div>
<div style="position:absolute;left:12px;right:12px;bottom:40px;display:flex;gap:8px;align-items:center"><div style="flex:1;height:56px;border-radius:28px;background:var(--surface);color:var(--text2);display:flex;align-items:center;padding:0 20px" class="body">Reply to Host</div><span style="width:56px;height:56px;border-radius:28px;background:var(--surface);color:var(--text);display:flex;align-items:center;justify-content:center">{ic("send", 24, 2.2)}</span></div></div>{gesture()}'''

def s_call(th):
    a = catmull([(-10, 640), (40, 560), (120, 420), (206, 320)])
    b = catmull([(422, 640), (372, 560), (292, 420), (206, 320)])
    return f'''<div style="{dye("woad")}position:absolute;inset:0;background:var(--bg)">
<svg style="position:absolute;left:0;top:0" width="412" height="660" viewBox="0 0 412 660">{SOFT}<rect width="412" height="660" fill="var(--dc)"/>{weave(412, 660)}
{cord(a, "#17150F", 6, "rgba(255,255,255,.18)")}{cord(b, "#F8F6F1", 6)}
<circle cx="206" cy="320" r="92" fill="none" stroke="#F8F6F1" stroke-opacity=".35" stroke-width="1.2"/><circle cx="206" cy="320" r="114" fill="none" stroke="#F8F6F1" stroke-opacity=".16" stroke-width="1"/></svg>
<div style="position:relative;color:var(--dco)">{statusbar()}</div>
<div style="position:absolute;left:136px;top:250px;border-radius:70px;box-shadow:0 0 0 4px #F8F6F1">{mark("wave", "woad", 140, sw=6)}</div>
<div style="position:absolute;left:0;right:0;top:70px;text-align:center;color:var(--dco)"><div class="label" style="letter-spacing:.8px;opacity:.9">VOICE CALL</div><div class="display" style="font-size:52px;line-height:56px;font-stretch:125%;margin-top:6px">Contact</div><div class="body" style="opacity:.92;margin-top:2px">Encrypted · Messenger</div></div>
<div style="position:absolute;left:0;right:0;top:620px;bottom:0;background:var(--bg);border-radius:32px 32px 0 0">
<div style="position:absolute;left:28px;right:28px;top:40px;display:flex;align-items:flex-start;justify-content:space-between">
<div style="display:flex;flex-direction:column;align-items:center;gap:8px"><span style="width:76px;height:76px;border-radius:38px;background:var(--danger);color:var(--onDanger);display:flex;align-items:center;justify-content:center">{ic("endcall", 32, 0)}</span><span class="label">Decline</span></div>
<div style="display:flex;flex-direction:column;align-items:center;gap:8px;margin-top:10px"><span style="width:56px;height:56px;border-radius:28px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);display:flex;align-items:center;justify-content:center">{ic("msg", 22)}</span><span class="caption t2">Message</span></div>
<div style="display:flex;flex-direction:column;align-items:center;gap:8px"><span style="width:76px;height:76px;border-radius:38px;background:var(--success);color:var(--bg);display:flex;align-items:center;justify-content:center">{ic("calls", 30, 2.2)}</span><span class="label">Accept</span></div></div>
<div class="caption t2" style="position:absolute;left:0;right:0;top:182px;text-align:center">Or slide the knot left or right</div></div>{gesture()}</div>'''
