from core import *
from screens_b import state_glyph

CSS_C = """
.s-play .sec{display:flex;align-items:baseline;padding:14px 20px 8px}
.s-play .yt{margin:0 16px 10px;border-radius:26px;background:var(--dt);display:flex;align-items:center;padding:16px 14px 16px 18px;gap:12px;position:relative;overflow:hidden}
.s-play .wt{display:flex;align-items:center;gap:12px;padding:0 20px;height:64px}
.s-play .tiles{display:grid;grid-template-columns:1fr 1fr 1fr;gap:10px;padding:0 16px}
.s-play .tile{border-radius:22px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);height:150px;padding:12px;display:flex;flex-direction:column;justify-content:space-between}
.s-game .pls{display:grid;grid-template-columns:1fr 1fr;gap:8px;padding:4px 16px 0}
.s-game .pl{height:40px;border-radius:13px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);display:flex;align-items:center;gap:8px;padding:0 12px;font-size:15px;font-weight:600}
.s-game .pl.on{box-shadow:inset 0 0 0 2px var(--ink)}
.s-game .pl span{font-weight:460;color:var(--text2);font-size:13px;margin-left:auto}
.s-game .peek{margin:6px 16px 0;display:flex;flex-direction:column;gap:6px}
.s-game .pk{display:flex;align-items:center;gap:8px;font-size:15px;line-height:20px;color:var(--text2)}
.s-game .pk b{color:var(--text);font-weight:620}
.s-game .turn{position:absolute;left:12px;right:12px;bottom:36px;border-radius:28px;background:var(--surface);box-shadow:0 0 0 1px var(--line);padding:14px;display:flex;align-items:center;gap:14px}
.s-asst .q{align-self:flex-end;margin:0 20px 0 60px;background:var(--bubbleOut);color:var(--onBubbleOut);border-radius:20px 6px 20px 20px;padding:10px 14px}
.s-asst .a{margin:18px 20px 0 44px;position:relative}
.s-asst .src{display:inline-flex;align-items:center;gap:6px;margin-top:10px;height:34px;padding:0 12px;border-radius:12px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);font-size:14px;font-weight:560}
.s-asst .draft{margin:16px 20px 0 44px;border-radius:22px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);padding:14px}
.s-asst .sug{display:flex;gap:8px;padding:0 20px;flex-wrap:wrap}
.s-vault .keys{position:absolute;left:44px;right:44px;bottom:84px;display:grid;grid-template-columns:repeat(3,76px);justify-content:space-between;row-gap:14px}
.s-vault .k{width:76px;height:76px;border-radius:38px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);display:flex;align-items:center;justify-content:center;font-size:30px;font-weight:480;font-stretch:112%;font-feature-settings:"tnum"}
.s-vault .k.g{background:transparent;box-shadow:none}
.s-set .me{margin:4px 16px 0;border-radius:26px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);padding:16px;display:flex;align-items:center;gap:14px}
.s-set .seg{display:flex;margin:14px 16px 6px;border-radius:16px;background:var(--surface2);padding:4px}
.s-set .seg span{flex:1;height:44px;border-radius:13px;display:flex;align-items:center;justify-content:center;gap:6px;font-size:15px;font-weight:580;color:var(--text2)}
.s-set .seg span.on{background:var(--surface);color:var(--text);box-shadow:0 1px 3px rgba(0,0,0,.12)}
.s-set .r{display:flex;align-items:center;gap:14px;min-height:62px;padding:0 16px 0 20px}
.s-set .r .tx{flex:1}
.s-set .r .v{font-size:14px;color:var(--text2);font-weight:500}
.s-set .hd{font-size:12.5px;font-weight:650;letter-spacing:.5px;color:var(--text2);padding:14px 20px 2px}
.s-later .day2{font-size:12.5px;font-weight:650;letter-spacing:.5px;color:var(--text2);padding:18px 0 8px 44px}
.s-later .it{margin:0 16px 0 44px;border-radius:22px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);padding:14px;position:relative}
.s-later .it:before{content:"";position:absolute;left:-26px;top:22px;width:26px;border-top:2px dashed var(--lineStrong)}
.s-later .it:after{content:"";position:absolute;left:-32px;top:17px;width:8px;height:8px;border-radius:6px;background:var(--bg);box-shadow:0 0 0 2px var(--ink)}
.s-later .acts{display:flex;gap:8px;margin-top:12px}
"""

def homeward_mini(size, dn="marigold"):
    c = size/2; r = size*0.42
    g = f'<circle cx="{c}" cy="{c}" r="{r}" fill="none" stroke="var(--{dn})" stroke-width="2"/>'
    for i in range(20):
        a = 2*math.pi*i/20; g += f'<circle cx="{c+r*math.cos(a):.1f}" cy="{c+r*math.sin(a):.1f}" r="{2.2 if i%5 else 3.6}" fill="var(--{dn})"/>'
    for i in range(4):
        a = 2*math.pi*i/4; g += f'<path d="M{c+r*math.cos(a):.1f} {c+r*math.sin(a):.1f} L{c:.1f} {c:.1f}" stroke="var(--{dn})" stroke-width="1.2" stroke-dasharray="2 3"/>'
    return f'<svg width="{size}" height="{size}" viewBox="0 0 {size} {size}">{g}<circle cx="{c}" cy="{c}" r="{size*0.08}" fill="var(--{dn})"/></svg>'

def shades_mini(w, h):
    g = ""
    for i, (dn, rot) in enumerate([("rose", -14), ("woad", -2), ("marigold", 10)]):
        g += f'<g transform="translate({w/2-18+i*14} {h/2+6}) rotate({rot})"><rect x="-17" y="-26" width="34" height="48" rx="6" fill="var(--surface)" stroke="var(--{dn})" stroke-width="2"/><circle cx="0" cy="-2" r="6" fill="var(--{dn})"/></g>'
    return f'<svg width="{w}" height="{h}" viewBox="0 0 {w} {h}">{g}</svg>'

def bazaar_mini(w, h):
    g = ""
    cols = ["spruce", "marigold", "plum", "moss", "rose", "woad"]
    for i in range(3):
        for j in range(2):
            dn = cols[i*2+j]
            g += f'<rect x="{w/2-36+i*25}" y="{h/2-24+j*25}" width="22" height="22" rx="5" fill="var(--{dn}-tint)" stroke="var(--{dn})" stroke-width="1.6"/>'
    g += f'<path d="M{w/2-40} {h/2+2} H{w/2+40}" stroke="var(--ink)" stroke-width="1.4" stroke-dasharray="3 3"/>'
    return f'<svg width="{w}" height="{h}" viewBox="0 0 {w} {h}">{g}</svg>'

def s_play(th):
    return f'''{statusbar()}<div class="tb"><span class="headline" style="font-stretch:118%;font-size:30px">Play</span><span class="sp"></span><span class="ib">{ic("rules")}</span></div>
<div class="sec"><span class="label" style="letter-spacing:.5px;font-weight:650">YOUR TURN</span></div>
<div class="yt" style="{dye("marigold")}"><div style="flex:1"><div class="title" style="font-stretch:112%">Homeward</div><div class="bodyS t2">Weekend circle · 4 players</div>
<div style="display:flex;align-items:center;gap:6px;margin-top:10px" class="label"><svg width="12" height="12"><circle cx="6" cy="6" r="5" fill="var(--indigo)"/></svg>Your turn since 21:12</div>
<div class="btn ink" style="height:44px;width:120px;border-radius:15px;margin-top:12px;font-size:16px">Play</div></div>{homeward_mini(128)}</div>
<div class="yt" style="{dye("rose")};padding:12px 14px 12px 18px"><div style="flex:1"><div class="titleS">Shades</div><div class="bodyS t2">Contact · your turn since 20:40</div></div>{shades_mini(96, 64)}</div>
<div class="sec"><span class="label" style="letter-spacing:.5px;font-weight:650">WAITING FOR OTHERS</span></div>
<div class="wt">{mark("group", "plum", 44)}<div style="flex:1"><div class="titleS">Bazaar · Family group</div><div class="bodyS t2">Host is thinking · move 14</div></div><span style="color:var(--text2)">{ic("chev", 20)}</span></div>
<div class="sec"><span class="label" style="letter-spacing:.5px;font-weight:650">START A GAME IN A CHAT</span></div>
<div class="tiles"><div class="tile" style="{dye("marigold")}">{homeward_mini(64)}<div><div class="titleS">Homeward</div><div class="caption t2">Race home, 2 to 4</div></div></div>
<div class="tile">{shades_mini(70, 64)}<div><div class="titleS">Shades</div><div class="caption t2">Match colours, 2 to 6</div></div></div>
<div class="tile">{bazaar_mini(90, 64)}<div><div class="titleS">Bazaar</div><div class="caption t2">Trade stalls, 2 to 4</div></div></div></div>
{bottombar("play")}{gesture()}'''

def token(shape, dn, x, y, s=12):
    if shape == "circle": g = f'<circle cx="{x}" cy="{y}" r="{s}"/>'
    elif shape == "square": g = f'<rect x="{x-s*.9}" y="{y-s*.9}" width="{s*1.8}" height="{s*1.8}" rx="3.5"/>'
    elif shape == "triangle": g = f'<path d="M{x} {y-s*1.1} L{x+s*1.1} {y+s*.85} L{x-s*1.1} {y+s*.85}z" stroke-linejoin="round"/>'
    else: g = f'<path d="M{x} {y-s*1.2} L{x+s*1.05} {y} L{x} {y+s*1.2} L{x-s*1.05} {y}z" stroke-linejoin="round"/>'
    return f'<g fill="var(--{dn})" stroke="var(--surface)" stroke-width="2.4">{g}</g>'

def s_game(th):
    S = 400; c = S/2; r = 168
    P = [("indigo", "circle"), ("marigold", "square"), ("moss", "triangle"), ("rose", "diamond")]
    g = f'<circle cx="{c}" cy="{c}" r="{r+22}" fill="var(--surface)" stroke="var(--line)"/>'
    g += f'<circle cx="{c}" cy="{c}" r="{r}" fill="none" stroke="var(--ink)" stroke-width="2"/>'
    def pt(i, rr=r): a = -math.pi/2 + 2*math.pi*i/40; return c+rr*math.cos(a), c+rr*math.sin(a)
    for i in range(40):
        x, y = pt(i)
        if i % 10 == 0:
            dn = P[i//10][0]; g += f'<circle cx="{x:.1f}" cy="{y:.1f}" r="11" fill="var(--{dn})"/>'
        elif i % 10 == 5: g += f'<path d="M{x:.1f} {y-8:.1f} L{x+7:.1f} {y:.1f} L{x:.1f} {y+8:.1f} L{x-7:.1f} {y:.1f}z" fill="var(--surface)" stroke="var(--text2)" stroke-width="1.5"/>'
        else: g += f'<circle cx="{x:.1f}" cy="{y:.1f}" r="5.5" fill="var(--surface)" stroke="var(--ink)" stroke-width="1.6"/>'
    for k in range(4):
        dn = P[k][0]; x0, y0 = pt(k*10, r-18)
        g += f'<path d="M{x0:.1f} {y0:.1f} L{c} {c}" stroke="var(--{dn})" stroke-width="2"/>'
        for j in range(5):
            x, y = pt(k*10, r-36-j*22); g += f'<circle cx="{x:.1f}" cy="{y:.1f}" r="7.5" fill="var(--{dn}-tint)" stroke="var(--{dn})" stroke-width="1.6"/>'
    g += f'<circle cx="{c}" cy="{c}" r="24" fill="var(--ink)"/><circle cx="{c}" cy="{c}" r="10" fill="var(--bg)"/>'
    # pieces
    x, y = pt(13); tx, ty = pt(18)
    g += f'<circle cx="{tx:.1f}" cy="{ty:.1f}" r="17" fill="none" stroke="var(--ink)" stroke-width="2" stroke-dasharray="4 4"/>'
    arc = f'M{x:.1f} {y:.1f} A{r} {r} 0 0 1 {tx:.1f} {ty:.1f}'
    g += f'<path d="{arc}" fill="none" stroke="var(--indigo)" stroke-width="5" stroke-linecap="round" opacity=".45"/>'
    g += f'<circle cx="{x:.1f}" cy="{y:.1f}" r="19" fill="none" stroke="var(--indigo)" stroke-width="2.2"/>' + token("circle", "indigo", x, y)
    for (i, k) in [(27, 1), (33, 2), (7, 3), (36, 1)]:
        x, y = pt(i); g += token(P[k][1], P[k][0], x, y)
    x, y = pt(0, r-36-22*3); g += token("circle", "indigo", x, y, 9)
    x, y = pt(20, r-36-22*2); g += token("triangle", "moss", x, y, 8)
    die = '<svg width="60" height="60" viewBox="0 0 60 60"><rect x="2" y="2" width="56" height="56" rx="16" fill="var(--ink)"/>' + "".join(f'<circle cx="{px}" cy="{py}" r="5" fill="var(--onInk)"/>' for px, py in [(18, 18), (42, 18), (30, 30), (18, 42), (42, 42)]) + "</svg>"
    pl = [("You", "indigo", "circle", "1 home", True), ("Host", "marigold", "square", "0 home", False), ("Guest", "moss", "triangle", "1 home", False), ("Contact", "rose", "diamond", "0 home", False)]
    chips = "".join(f'<div class="pl{" on" if on else ""}"><svg width="22" height="22" viewBox="0 0 22 22">{token(sh, dn, 11, 11, 8)}</svg>{n}<span>{h}</span></div>' for n, dn, sh, h, on in pl)
    return f'''{statusbar()}<div class="tb back"><span class="ib">{ic("back")}</span><div style="flex:1"><div class="title" style="font-stretch:112%;line-height:24px">Homeward</div><div class="caption t2">Weekend circle · no timer</div></div><span class="ib">{ic("rules")}</span><span class="ib">{ic("chats")}</span><span class="ib" style="width:40px">{ic("more")}</span></div>
<div class="pls">{chips}</div>
<svg style="display:block;margin:8px auto 0" width="{S}" height="{S}" viewBox="0 0 {S} {S}">{g}</svg>
<div class="peek"><div class="pk"><svg width="14" height="14"><rect x="2" y="2" width="10" height="10" rx="2.5" fill="var(--marigold)"/></svg><span><b>Host</b> moved 4 · 21:10</span></div><div class="pk"><svg width="14" height="14"><path d="M7 1.5L12.5 11.5H1.5z" fill="var(--moss)"/></svg><span><b>Guest:</b> careful, I'm right behind you</span><span class="sp"></span><span class="label" style="text-decoration:underline;text-underline-offset:4px">Chat</span></div></div>
<div class="turn">{die}<div style="flex:1"><div class="titleS">You rolled 5</div><div class="caption t2">Move your circle 5 steps to the dashed ring</div></div><div class="btn line" style="height:48px;padding:0 12px;font-size:15px;border-radius:15px">Other</div><div class="btn ink" style="height:48px;padding:0 16px;font-size:15px;border-radius:15px">Move</div></div>{gesture()}'''

def needle(size=28):
    return f'<svg width="{size}" height="{size}" viewBox="0 0 28 28"><path d="M5 23 L20 8" stroke="var(--ink)" stroke-width="2.4" stroke-linecap="round"/><ellipse cx="21.6" cy="6.4" rx="2.2" ry="3.6" transform="rotate(45 21.6 6.4)" fill="none" stroke="var(--ink)" stroke-width="2"/><path d="M3 18 c3 -2 5 2 8 0" stroke="var(--madder)" stroke-width="2" fill="none" stroke-linecap="round"/></svg>'

def s_asst(th):
    dots = '<svg style="position:absolute;left:21px;top:168px" width="4" height="420" viewBox="0 0 4 420"><path d="M2 0V420" stroke="var(--lineStrong)" stroke-width="2" stroke-dasharray="1 6" stroke-linecap="round"/></svg>'
    return f'''{statusbar()}<div class="tb"><span class="headline" style="font-stretch:118%;font-size:30px">Assistant</span><span class="sp"></span><span class="ib">{ic("more")}</span></div>
<div class="caption t2" style="padding:0 20px;display:flex;gap:6px;align-items:center">{ic("phonefull" if False else "lockscreen", 16)} Runs on this phone. It reads your chats here and sends nothing anywhere.</div>
{dots}
<div style="display:flex;flex-direction:column;margin-top:22px">
<div class="q body">What did Weekend circle decide about Sunday?</div>
<div class="a"><div style="position:absolute;left:-36px;top:-2px">{needle()}</div>
<div class="body">Lunch on <b>Sunday 27 Dec at 13:00</b>, at the usual place. Host brings the big pot. Guest is driving and has two free seats.</div>
<span class="src" style="{dye("marigold")}"><svg width="10" height="10"><circle cx="5" cy="5" r="4.5" fill="var(--d)"/></svg>From 14 messages in Weekend circle</span></div>
<div class="draft"><div class="caption t2" style="font-weight:600;letter-spacing:.4px">DRAFT REPLY TO WEEKEND CIRCLE</div><div class="body" style="margin-top:6px">Count me in for 13:00. I'll take one of Guest's seats.</div>
<div style="display:flex;gap:8px;margin-top:12px"><span class="chip">{ic("pen", 16)} Edit</span><span class="chip">{ic("clock", 16, 2)} Send later</span><span class="sp"></span><span class="btn ink" style="height:40px;padding:0 16px;font-size:15px;border-radius:14px">Send</span></div></div>
</div>
<div style="position:absolute;left:0;right:0;bottom:180px" class="sug"><span class="chip">Summarise unread</span><span class="chip">Translate to Tamil</span><span class="chip">Find the lunch photo</span></div>
<div style="position:absolute;left:12px;right:12px;bottom:112px;height:56px;border-radius:28px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--line);display:flex;align-items:center;padding:0 6px 0 20px;color:var(--text2)" class="body">Ask about your chats<span class="sp"></span><span style="width:44px;height:44px;border-radius:22px;background:var(--ink);color:var(--onInk);display:flex;align-items:center;justify-content:center">{ic("mic", 22, 2)}</span></div>
{bottombar("assist")}{gesture()}'''

def knot_svg(size, done=4):
    """Trefoil knot in six arcs; each PIN digit ties one arc. Under-crossings break the lower strand."""
    c = size/2; s = size/7.2
    def P(t): return (c + s*(math.sin(t) + 2*math.sin(2*t)), c + s*(math.cos(t) - 2*math.cos(2*t)) + s*0.3)
    g = ""
    full = "M" + " L".join(f"{P(2*math.pi*i/360)[0]:.1f} {P(2*math.pi*i/360)[1]:.1f}" for i in range(361))
    g += f'<path d="{full}" fill="none" stroke="var(--lineStrong)" stroke-width="2" stroke-dasharray="2 6" stroke-linecap="round"/>'
    for k in range(done):
        seg = "M" + " L".join(f"{P(2*math.pi*(k*60+i)/360)[0]:.1f} {P(2*math.pi*(k*60+i)/360)[1]:.1f}" for i in range(0, 61))
        g += f'<path d="{seg}" fill="none" stroke="var(--bg)" stroke-width="15" stroke-linecap="butt"/>' + cord(seg, "var(--madder)", 7, shadow=False)
    x, y = P(2*math.pi*done*60/360)
    g += f'<circle cx="{x:.1f}" cy="{y:.1f}" r="7" fill="var(--madder)" stroke="var(--bg)" stroke-width="3"/>'
    return f'<svg width="{size}" height="{size}" viewBox="0 0 {size} {size}">{SOFT}{g}</svg>'

def s_vault(th):
    keys = "".join(f'<span class="k">{n}</span>' for n in "123456789")
    keys += f'<span class="k g">{ic("finger", 30, 1.7)}</span><span class="k">0</span><span class="k g">{ic("backspace", 28, 1.7)}</span>'
    dots = "".join(f'<circle cx="{8+i*22}" cy="8" r="6" fill="{"var(--ink)" if i < 4 else "none"}" stroke="var(--{"ink" if i < 4 else "lineStrong"})" stroke-width="1.5"/>' for i in range(6))
    return f'''{statusbar()}<div class="tb back"><span class="ib">{ic("close")}</span><span class="sp"></span><span class="caption t2" style="padding-right:14px">Hidden from recent apps</span></div>
<div style="display:flex;justify-content:center;margin-top:0">{knot_svg(210)}</div>
<div style="text-align:center;margin-top:2px"><div class="headline">Vault</div><div class="body t2" style="margin-top:2px">Tie the knot with your PIN</div>
<svg style="margin-top:12px" width="126" height="16" viewBox="0 0 126 16">{dots}</svg></div>
<div class="keys">{keys}</div>
<div class="caption t2" style="position:absolute;left:24px;right:24px;bottom:30px;text-align:center">Locks again the moment you leave. Without the PIN it cannot be opened.</div>{gesture()}'''

def s_set(th):
    rows = [("text", "Text size", "Default · preview below"), ("dye", "Chats and colours", "Thread colours, wallpapers"), ("bell", "Notifications and sounds", "Pluck · soft · haptics on"),
            ("shield", "Privacy", "Read receipts on · last seen: circle"), ("clock", "Scheduled messages", "2 waiting"), ("vault", "Vault", "PIN · fingerprint"),
            ("key", "Backup and recovery key", "Last backup today 03:00"), ("access", "Accessibility", "Reduce motion: system"), ("devices", "Devices", "This phone and 1 tablet")]
    rr = "".join(f'<div class="r"><span>{ic(i, 24)}</span><div class="tx"><div class="titleS" style="font-weight:560">{t}</div><div class="v">{v}</div></div><span style="color:var(--text2)">{ic("chev", 18)}</span></div>' for i, t, v in rows)
    return f'''{statusbar()}<div class="tb back"><span class="ib">{ic("back")}</span><span class="headline" style="font-stretch:118%;margin-left:4px">Settings</span><span class="sp"></span><span class="ib">{ic("search")}</span></div>
<div class="me">{mark("loop", "madder", 64)}<div style="flex:1"><div class="title">Local User</div><div class="bodyS t2">@localuser · Madder thread</div></div><span style="width:44px;height:44px;border-radius:22px;background:var(--surface2);display:flex;align-items:center;justify-content:center">{ic("pen", 20)}</span></div>
<div class="seg"><span class="{"on" if th=="light" else ""}">{ic("sun", 18)} Day</span><span class="{"on" if th=="dark" else ""}">{ic("lockdots", 0) if False else '<svg width="18" height="18" viewBox="0 0 24 24"><path d="M19 14.5A7.5 7.5 0 0 1 9.5 5a7.5 7.5 0 1 0 9.5 9.5z" fill="none" stroke="currentColor" stroke-width="1.8"/></svg>'} Night</span><span>{ic("lockscreen", 18)} Device</span></div>
<div class="hd">GENERAL</div>{rr}
{gesture()}'''

def s_later(th):
    line = '<svg style="position:absolute;left:20px;top:150px" width="4" height="560" viewBox="0 0 4 560"><path d="M2 0V560" stroke="var(--ink)" stroke-width="2" stroke-dasharray="4 5"/></svg>'
    def item(dn, stroke, who, when, text):
        av = mark(None, dn, 36, photo=stroke.split(":")[1]) if stroke.startswith("photo") else mark(stroke, dn, 36)
        return f'''<div class="it"><div style="display:flex;align-items:center;gap:10px">{av}<div style="flex:1"><div class="titleS">{who}</div><div class="caption t2" style="font-feature-settings:'tnum'">{when}</div></div></div>
<div class="body" style="margin-top:10px;padding:10px 14px;border-radius:18px 6px 18px 18px;border:1.6px dashed var(--lineStrong)">{text}</div>
<div class="acts"><span class="chip">Send now</span><span class="chip">{ic("clock", 16, 2)} Change time</span><span class="sp"></span><span class="chip" style="width:36px;padding:0;justify-content:center">{ic("more", 18)}</span></div></div>'''
    return f'''{statusbar()}<div class="tb back"><span class="ib">{ic("back")}</span><span class="headline" style="font-stretch:118%;margin-left:4px">Sends later</span></div>
<div class="bodyS t2" style="padding:0 20px 0 22px">2 waiting. They go from this phone; if it is off at the time, they go as soon as it is back on.</div>
{line}<div class="day2">TOMORROW · THURSDAY 24 DEC</div>
{item("spruce", "photo:sea", "Guest", "08:00", "Good morning. Leaving at nine.")}
<div class="day2">SUNDAY 27 DEC</div>
{item("woad", "wave", "Contact", "12:15", "Leaving now. See you at one.")}
<div class="day2" style="color:var(--text3)">NOTHING AFTER THIS</div>{gesture()}'''
