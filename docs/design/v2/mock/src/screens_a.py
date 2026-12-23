from core import *

def steps(n):
    """Three-step thread at the top of sign-up: knots tie as steps complete."""
    xs = [40, 206, 372]; g = '<svg class="stp" width="412" height="28" viewBox="0 0 412 28">'
    g += f'<path d="M0 14 H{xs[n-1]}" stroke="var(--madder)" stroke-width="2.5" fill="none"/><path d="M{xs[n-1]} 14 H412" stroke="var(--lineStrong)" stroke-width="1.2" stroke-dasharray="4 5" fill="none"/>'
    for i, x in enumerate(xs):
        if i < n - 1: g += f'<path d="M{x-7} 14 c0 -9 14 -9 14 0 c0 9 -14 9 -14 0" fill="var(--madder)" stroke="var(--madder)" stroke-width="2"/>'
        elif i == n - 1: g += f'<circle cx="{x}" cy="14" r="8" fill="var(--bg)" stroke="var(--madder)" stroke-width="2.5"/><circle cx="{x}" cy="14" r="3" fill="var(--madder)"/>'
        else: g += f'<circle cx="{x}" cy="14" r="5" fill="var(--bg)" stroke="var(--lineStrong)" stroke-width="1.4"/>'
    return g + "</svg>"

CSS_A = """
.s-welcome .wt{position:absolute;left:0;top:0}
.s-welcome .wbody{position:absolute;left:24px;right:24px;bottom:40px}
.s-welcome .wbody .display{font-size:52px;line-height:54px;font-stretch:124%;font-weight:640;letter-spacing:-1.2px}
.s-welcome .lead{margin:14px 0 28px;color:var(--text2);font-size:18px;line-height:26px;max-width:330px}
.s-welcome .alt{display:flex;justify-content:space-between;margin-top:18px;padding:0 4px}
.s-welcome .alt span{font-size:15px;font-weight:560;color:var(--text);text-decoration:underline;text-decoration-color:var(--lineStrong);text-underline-offset:5px}
.s-welcome .foot{margin-top:22px;padding-top:14px;border-top:1px solid var(--line);color:var(--text2)}
.stp{display:block}
.s-profile .pbody{padding:6px 24px 0}
.s-profile .pad{margin:18px 0 0;height:236px;border-radius:28px;background:var(--surface);box-shadow:inset 0 0 0 1.2px var(--line);position:relative;overflow:hidden}
.s-profile .pad .gd{position:absolute;inset:0}
.s-profile .pad .pv{position:absolute;right:14px;top:14px;display:flex;flex-direction:column;align-items:center;gap:4px}
.s-profile .pad .pa{position:absolute;left:14px;bottom:12px;right:14px;display:flex;gap:8px}
.s-profile .sw{display:flex;justify-content:space-between;margin:16px 2px 6px}
.s-profile .sw i{width:38px;height:38px;border-radius:19px;background:var(--d);display:block;position:relative}
.s-profile .sw i.on{box-shadow:0 0 0 3px var(--bg),0 0 0 5px var(--d)}
.s-profile .swl{display:flex;justify-content:space-between;align-items:center;margin-bottom:14px}
.s-profile .cta{position:absolute;left:24px;right:24px;bottom:40px}
.s-perm .pbody{padding:6px 24px 0}
.s-perm .grp{margin-top:12px;position:relative}
.s-perm .gl{font-size:13px;font-weight:600;color:var(--text2);letter-spacing:.3px;margin:0 0 4px 30px}
.s-perm .pr{display:flex;align-items:center;gap:12px;min-height:62px;padding:5px 0;position:relative}
.s-perm .pr .kn{width:18px;flex:none;display:flex;justify-content:center;position:relative;z-index:2}
.s-perm .pr .tx{flex:1}
.s-perm .pr .ib{width:40px;height:40px;border-radius:13px;background:var(--surface2);display:flex;align-items:center;justify-content:center;flex:none}
.s-perm .rail{position:absolute;left:8px;top:44px;bottom:36px;width:2px}
.s-perm .ok{display:flex;align-items:center;gap:4px;color:var(--success);font-size:14px;font-weight:620}
.s-perm .allow{height:40px;padding:0 16px;border-radius:14px;background:var(--ink);color:var(--onInk);font-size:15px;font-weight:620;display:flex;align-items:center}
.s-perm .later{font-size:14px;color:var(--text2);font-weight:560;text-align:right;white-space:nowrap}
.s-perm .cta{position:absolute;left:24px;right:24px;bottom:40px}
.s-chats .hang{height:132px;position:relative;margin-top:-2px}
.s-chats .hang .hl{position:absolute;top:0;display:flex;flex-direction:column;align-items:center;width:72px}
.s-chats .hang .hn{font-size:12.5px;line-height:15px;font-weight:540;color:var(--text2);margin-top:4px;white-space:nowrap}
.s-chats .hang .hn.on{color:var(--text);font-weight:640}
.s-chats .chipsr{display:flex;gap:8px;padding:0 20px;height:48px;align-items:center}
.s-chats .cr{height:78px;display:flex;align-items:center;gap:14px;padding:0 18px 0 32px;position:relative}
.s-chats .cr .th{position:absolute;left:12px;top:0;bottom:0;width:20px}
.s-chats .cr .mid{flex:1;min-width:0}
.s-chats .cr .top{display:flex;align-items:baseline;gap:8px}
.s-chats .cr .nm{font-size:17px;font-weight:620;flex:1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.s-chats .cr .tm{font-size:12px;font-weight:540;color:var(--text2);font-feature-settings:"tnum"}
.s-chats .cr .tm.u{color:var(--text);font-weight:680}
.s-chats .cr .pv{display:flex;align-items:center;gap:6px;color:var(--text2);font-size:15px;line-height:21px;margin-top:3px}
.s-chats .cr .pv span.x{white-space:nowrap;overflow:hidden;text-overflow:ellipsis;flex:1}
.s-chats .cr .ub{min-width:24px;height:24px;border-radius:12px;background:var(--ink);color:var(--onInk);font-size:13px;font-weight:680;display:flex;align-items:center;justify-content:center;padding:0 7px;font-feature-settings:"tnum"}
.s-chats .cr .typing{color:var(--d);font-weight:600}
.s-chats .fab{position:absolute;right:18px;bottom:124px;width:60px;height:60px;border-radius:20px;background:var(--ink);color:var(--onInk);display:flex;align-items:center;justify-content:center;z-index:6;box-shadow:0 6px 18px rgba(0,0,0,.18)}
.s-chats .arch{height:44px;display:flex;align-items:center;gap:10px;padding:0 20px 0 32px;color:var(--text2);font-size:15px;font-weight:540}
.s-empty .eb{position:absolute;left:28px;right:28px;top:430px}
.s-empty .eb .btn{margin-top:12px}
"""

def s_welcome(th):
    # One madder thread falls across the screen and ties itself into the mark, then runs off.
    pts = [(-20, 120), (90, 150), (190, 250), (250, 330), (238, 410), (180, 430), (150, 380), (190, 320), (280, 300), (360, 360), (440, 340)]
    d = catmull(pts)
    shadow = catmull([(x + 3, y + 5) for x, y in pts])
    return f'''{statusbar()}
<svg class="wt" width="412" height="892" viewBox="0 0 412 892">
<path d="M0 64 H412" stroke="var(--line)" stroke-width="1"/>
<path d="{shadow}" fill="none" stroke="var(--text)" stroke-opacity=".08" stroke-width="7" stroke-linecap="round"/>
<path d="{d}" fill="none" stroke="var(--madder)" stroke-width="6" stroke-linecap="round" stroke-linejoin="round"/>
<circle cx="90" cy="150" r="0" />
</svg>
<div style="position:absolute;left:0;right:0;top:36px">{steps(1)}</div>
<div class="wbody">
<div class="display">Messenger</div>
<div class="lead">Conversations tied only to the people in them. Nothing to sign up for, no phone number, no email.</div>
<div class="btn ink full">Begin</div>
<div class="btn line full" style="margin-top:12px">I have an invitation</div>
<div class="alt"><span>Restore from a backup</span><span>Link to my other phone</span></div>
<div class="foot caption">Your account is made on this phone and stays on it. Three short steps.</div>
</div>{gesture()}'''

def s_profile(th):
    strokes = catmull([(70, 150), (96, 80), (140, 60), (170, 96), (140, 128), (124, 100), (168, 70), (220, 86), (210, 140)])
    grid = "".join(f'<circle cx="{x}" cy="{y}" r="1.1" fill="var(--lineStrong)" opacity=".5"/>' for x in range(24, 364, 22) for y in range(22, 236, 22))
    sw = "".join(f'<i class="{"on" if n == "madder" else ""}" style="{dye(n)}"></i>' for n in DYES)
    return f'''{statusbar()}<div style="margin-top:0">{steps(2)}</div>
<div class="pbody">
<div class="headline" style="margin-top:14px">Make your mark</div>
<div class="body t2" style="margin-top:6px">Draw anything. It is your picture until you choose a photo.</div>
<div class="pad"><svg class="gd" width="364" height="236" viewBox="0 0 364 236">{grid}
<path d="{strokes}" fill="none" stroke="var(--madder)" stroke-width="9" stroke-linecap="round" stroke-linejoin="round"/></svg>
<div class="pv">{mark("loop", "madder", 52)}<span class="micro t2">Preview</span></div>
<div class="pa"><span class="chip">{ic("gallery", 18)} Use a photo</span><span class="chip">{ic("camera", 18)} Take one</span><span class="sp"></span><span class="chip">Clear</span></div></div>
<div class="sw">{sw}</div>
<div class="swl"><span class="label">Thread colour: Madder</span><span class="caption t2">8 colours, each named</span></div>
<div class="flabel">Your name</div><div class="field focus"><span class="body">Local User</span><span style="width:2px;height:24px;background:var(--ink);margin-left:-8px"></span></div>
<div class="flabel" style="margin-top:12px">Handle</div><div class="field"><span class="body t2">@</span><span class="body">localuser</span><span class="sp"></span><span class="caption t2">optional</span></div>
</div>
<div class="cta"><div class="btn ink full">Continue</div></div>{gesture()}'''

def s_perm(th):
    def row(icon, title, why, act, knot):
        k = {"tied": '<svg width="18" height="18" viewBox="0 0 18 18"><path d="M2 9c0-6 14-6 14 0s-14 6-14 0" fill="var(--madder)" stroke="var(--madder)" stroke-width="2"/></svg>',
             "open": '<svg width="18" height="18" viewBox="0 0 18 18"><circle cx="9" cy="9" r="6" fill="var(--bg)" stroke="var(--madder)" stroke-width="2"/></svg>',
             "later": '<svg width="18" height="18" viewBox="0 0 18 18"><circle cx="9" cy="9" r="4" fill="var(--bg)" stroke="var(--lineStrong)" stroke-width="1.4"/></svg>'}[knot]
        return f'<div class="pr"><span class="kn">{k}</span><span class="ib">{ic(icon, 22)}</span><span class="tx"><div class="titleS">{title}</div><div class="t2" style="font-size:16px;line-height:21px">{why}</div></span>{act}</div>'
    ok = f'<span class="ok">{ic("check", 18, 2.4)}Allowed</span>'
    allow = '<span class="allow">Allow</span>'
    later = '<span class="later">Later</span>'
    rail1 = '<svg class="rail" width="2" height="100%" preserveAspectRatio="none" viewBox="0 0 2 10"><path d="M1 0V10" stroke="var(--madder)" stroke-width="2"/></svg>'
    rail2 = '<svg class="rail" width="2" height="100%" preserveAspectRatio="none" viewBox="0 0 2 10"><path d="M1 0V10" stroke="var(--lineStrong)" stroke-width="1.2" stroke-dasharray="1.2 1.6"/></svg>'
    return f'''{statusbar()}{steps(3)}
<div class="pbody">
<div class="headline" style="margin-top:14px">Let it reach you</div>
<div class="body t2" style="margin-top:6px">Asked once each, with the reason. The app works whatever you choose.</div>
<div class="grp">{rail1}<div class="gl">NOW</div>
{row("bell", "Notifications", "New messages and calls.", ok, "tied")}
{row("lockscreen", "Calls on the lock screen", "Ring when the phone is locked.", allow, "open")}
{row("bolt", "Reliable delivery", "Wait for messages in the background.", allow, "open")}</div>
<div class="grp">{rail2}<div class="gl">WHEN YOU FIRST NEED THEM</div>
{row("mic", "Microphone", "Voice messages and calls.", later, "later")}
{row("camera", "Camera", "Photos, video calls, invitations.", later, "later")}
{row("pin", "Location", "Only when you share where you are.", later, "later")}
{row("contact", "Contacts and photos", "Not asked. You pick each file.", '<span class="later">Not needed</span>', "later")}</div>
</div>
<div class="cta"><div class="btn ink full">Start</div></div>{gesture()}'''

CHATS = [  # stroke, dye, name, time, preview, unread, extra
 ("group", "marigold", "Weekend circle", "22:41", "<b>Host:</b> I'll bring the big pot", 3, "pluck"),
 ("wave", "woad", "Contact", "22:38", '<span class="typing">typing</span>', 0, "typing"),
 ("hook", "moss", "Host", "21:05", "voice", 1, ""),
 ("photo:sea", "spruce", "Guest", "19:42", "photo", 0, "sched"),
 ("group2", "plum", "Family group", "Sat", "event", 0, "mute"),
 ("zig", "rose", "Neighbour", "Fri", "Thanks, got the parcel", 0, ""),
]

def chat_row(stroke, dn, name, tm, pv, unread, extra):
    av = mark(None, dn, 52, photo=stroke.split(":")[1]) if stroke.startswith("photo") else mark("group" if stroke.startswith("group") else stroke, dn, 52)
    if extra == "pluck":
        th = f'<svg class="th" width="20" height="78" viewBox="0 0 20 78">{cord(pluck_path(10, -2, 10, 80, 4.5, 1.0), "var(--d)", 3.5, shadow=False)}</svg>'
    elif unread:
        th = f'<svg class="th" width="20" height="78" viewBox="0 0 20 78">{cord("M10 -2V80", "var(--d)", 3.5, shadow=False)}</svg>'
    else: th = ""
    if unread:
        th = th.replace("</svg>", "".join(f'<circle cx="10" cy="{26 + i*13}" r="4.5" fill="var(--d)" stroke="var(--bg)" stroke-width="2"/>' for i in range(min(unread, 3))) + "</svg>")
    if pv == "voice": pv = f'{ic("mic", 16, 2)}<span class="x">Voice message · 0:42</span>'
    elif pv == "photo": pv = f'{ic("gallery", 16, 2)}<span class="x">Photo</span>'
    elif pv == "event": pv = f'{ic("event", 16, 2)}<span class="x">Sunday lunch · 27 Dec, 13:00</span>'
    else: pv = f'<span class="x">{pv}</span>'
    right = f'<span class="ub">{unread}</span>' if unread else ""
    if extra == "mute": right = f'<span style="color:var(--text2)">{ic("bell", 18)}</span>'
    if extra == "sched": right = f'<span style="color:var(--text2);display:flex;align-items:center;gap:3px" class="micro">{ic("clock", 16, 2)}1</span>'
    return f'<div class="cr" style="{dye(dn)}">{th}{av}<div class="mid"><div class="top"><span class="nm">{name}</span><span class="tm{" u" if unread else ""}">{tm}</span></div><div class="pv">{pv}{right}</div></div></div>'

def hangings():
    people = [("You", None, "madder", 34, "add"), ("Host", "hook", "moss", 58, "new"), ("Guest", "photo:sea", "spruce", 44, "new"),
              ("Contact", "wave", "woad", 26, "seen"), ("Neighbour", "zig", "rose", 50, "seen"), ("Contact 2", "spiral", "indigo", 38, "seen")]
    h = '<div class="hang"><svg style="position:absolute;left:0;top:0" width="412" height="10"><path d="M0 2 H412" stroke="var(--lineStrong)" stroke-width="1.2"/></svg>'
    for i, (nm, st, dn, ln, kind) in enumerate(people):
        x = 14 + i * 70
        col = f"var(--{dn})" if kind in ("new", "add") else "var(--lineStrong)"
        if kind == "add":
            av = f'<svg class="av" width="52" height="52" viewBox="0 0 52 52"><circle cx="26" cy="26" r="24" fill="var(--surface)" stroke="var(--lineStrong)" stroke-width="1.4" stroke-dasharray="3 4"/><path d="M26 18v16M18 26h16" stroke="var(--text)" stroke-width="2.2" stroke-linecap="round"/></svg>'
        elif st.startswith("photo"): av = mark(None, dn, 52, photo=st.split(":")[1])
        else: av = mark(st, dn, 52)
        ring = f'<svg style="position:absolute;left:-5px;top:{ln-5}px" width="62" height="62" viewBox="0 0 62 62"><circle cx="31" cy="31" r="29.5" fill="none" stroke="{col}" stroke-width="{2.6 if kind=="new" else 1.2}"/></svg>' if kind in ("new", "seen") else ""
        h += f'<div class="hl" style="left:{x}px"><svg width="72" height="{ln}" viewBox="0 0 72 {ln}"><path d="M36 0V{ln}" stroke="{col}" stroke-width="{2.4 if kind in ("new","add") else 1.2}"/></svg><div style="position:relative">{ring}{av}</div><span class="hn{" on" if kind=="new" else ""}">{nm}</span></div>'
    return h + "</div>"

def s_chats(th):
    rows = "".join(chat_row(*c) for c in CHATS)
    return f'''{statusbar()}<div class="tb"><span class="headline" style="font-stretch:118%;font-size:30px">Messenger</span><span class="sp"></span><span class="ib">{ic("search")}</span><span class="ib">{mark("loop", "madder", 34)}</span></div>
{hangings()}
<div class="chipsr"><span class="chip on">All</span><span class="chip">Unread <em>4</em></span><span class="chip">Groups</span><span class="chip">{ic("clock", 16, 2)} Later <em>2</em></span></div>
{rows}
<div class="fab">{ic("pen", 26, 2)}</div>
{bottombar("chats")}{gesture()}'''

def s_empty(th):
    pts = [(-10, 190), (80, 196), (170, 212), (232, 250), (246, 300), (220, 342), (186, 352), (178, 330), (200, 318)]
    return f'''{statusbar()}<div class="tb"><span class="headline" style="font-stretch:118%;font-size:30px">Messenger</span><span class="sp"></span><span class="ib">{ic("search")}</span><span class="ib">{mark("loop", "madder", 34)}</span></div>
<svg style="position:absolute;left:0;top:0" width="412" height="420" viewBox="0 0 412 420"><path d="M0 104 H412" stroke="var(--line)" stroke-width="1"/>
<path d="{catmull(pts)}" fill="none" stroke="var(--madder)" stroke-width="4" stroke-linecap="round"/>
<path d="M198 318 c8 -6 16 2 10 10" fill="none" stroke="var(--madder)" stroke-width="4" stroke-linecap="round"/></svg>
<div class="eb"><div class="headline">No threads yet</div>
<div class="body t2" style="margin:8px 0 22px">A chat starts when one of you shares an invitation. It works as a link, a code to scan, or a code to read aloud.</div>
<div class="btn ink full">{ic("plus", 22, 2.2)} Invite someone</div>
<div class="btn line full">{ic("camera", 22)} Scan an invitation</div></div>
{bottombar("chats", badge=False)}{gesture()}'''

# ---------------- round 2: moments are cloth ----------------
CSS_A += """
.s-welcome .cloth{position:absolute;left:0;top:0;width:412px;height:520px}
.s-welcome .paper{position:absolute;left:0;right:0;top:446px;bottom:0;background:var(--bg);border-radius:32px 32px 0 0;padding:30px 24px 0}
.s-welcome .paper .display{font-size:50px;line-height:52px;font-stretch:125%;font-weight:640;letter-spacing:-1.2px}
.s-welcome .lead{margin:10px 0 22px}
.oncloth{color:var(--dco)}
"""
def steps_on(n, fg, faint):
    xs = [40, 206, 372]; g = '<svg class="stp" width="412" height="28" viewBox="0 0 412 28">'
    g += f'<path d="M0 14 H{xs[n-1]}" stroke="{fg}" stroke-width="2.5" fill="none"/><path d="M{xs[n-1]} 14 H412" stroke="{faint}" stroke-width="1.2" stroke-dasharray="4 5" fill="none"/>'
    for i, x in enumerate(xs):
        if i == n-1: g += f'<circle cx="{x}" cy="14" r="8" fill="none" stroke="{fg}" stroke-width="2.5"/><circle cx="{x}" cy="14" r="3" fill="{fg}"/>'
        elif i > n-1: g += f'<circle cx="{x}" cy="14" r="4.5" fill="none" stroke="{faint}" stroke-width="1.4"/>'
    return g + "</svg>"

def big_mark(sx, ox, oy, col, w, gapcol):
    a, b, c = mark_paths(sx, sx, ox, oy)
    return cord(a, col, w) + cord(b, col, w) + f'<path d="{c}" fill="none" stroke="{gapcol}" stroke-width="{w+8}" stroke-linecap="butt"/>' + cord(c, col, w, shadow=False)

def s_welcome(th):
    return f'''<div style="{dye("madder")}position:absolute;inset:0">
<svg class="cloth" width="412" height="520" viewBox="0 0 412 520">{SOFT}<rect width="412" height="520" fill="var(--dc)"/>{weave(412, 520)}
{knot_svg_cord(knot_pts(36, 206, 236, tail=7), "#F8F6F1", 12, "var(--dc)")}</svg>
<div style="position:relative;color:var(--dco)">{statusbar()}{steps_on(1, "var(--dco)", "rgba(255,255,255,.45)")}</div>
<div class="paper"><div class="display">Messenger</div>
<div class="lead body t2">Conversations tied only to the people in them. No phone number, no email, nothing to sign up for.</div>
<div class="btn ink full">Begin</div>
<div class="btn line full" style="margin-top:12px">I have an invitation</div>
<div class="alt"><span>Restore from a backup</span><span>Link to my other phone</span></div>
<div class="foot caption">Your account is made on this phone and stays on it.</div></div>{gesture()}</div>'''

def s_empty(th):
    pts = [(-10, 150), (90, 160), (190, 196), (250, 250), (258, 306), (226, 344), (190, 350), (176, 326), (196, 310), (226, 318)]
    return f'''{statusbar()}<div class="tb"><span class="headline" style="font-stretch:118%;font-size:30px">Messenger</span><span class="sp"></span><span class="ib">{ic("search")}</span><span class="ib">{mark("loop", "madder", 34)}</span></div>
<svg style="position:absolute;left:0;top:0" width="412" height="420" viewBox="0 0 412 420">{SOFT}<path d="M0 104 H412" stroke="var(--line)" stroke-width="1"/>
{cord(catmull(pts), "var(--madder)", 7)}</svg>
<div class="eb"><div class="headline">No threads yet</div>
<div class="body t2" style="margin:8px 0 22px">A chat starts when one of you shares an invitation: a link, a code to scan, or a code to read aloud.</div>
<div class="btn ink full">{ic("plus", 22, 2.2)} Invite someone</div>
<div class="btn line full">{ic("camera", 22)} Scan an invitation</div></div>
{bottombar("chats", badge=False)}{gesture()}'''

def hangings():
    people = [("You", None, "madder", 18, "add"), ("Host", "hook", "moss", 34, "new"), ("Guest", "photo:sea", "spruce", 24, "new"),
              ("Contact", "wave", "woad", 14, "seen"), ("Neighbour", "zig", "rose", 30, "seen"), ("Contact 2", "spiral", "indigo", 20, "seen")]
    h = '<div class="hang"><svg style="position:absolute;left:0;top:0" width="412" height="6"><path d="M0 1.5 H412" stroke="var(--lineStrong)" stroke-width="1.2"/></svg>'
    for i, (nm, st, dn, ln, kind) in enumerate(people):
        x = 6 + i * 66
        col = f"var(--{dn})" if kind == "new" else ("var(--text)" if kind == "add" else "var(--lineStrong)")
        if kind == "add":
            av = f'<svg class="av" width="50" height="50" viewBox="0 0 50 50"><circle cx="25" cy="25" r="23" fill="var(--surface)" stroke="var(--lineStrong)" stroke-width="1.4" stroke-dasharray="3 4"/><path d="M25 17v16M17 25h16" stroke="var(--text)" stroke-width="2.2" stroke-linecap="round"/></svg>'
        elif st.startswith("photo"): av = mark(None, dn, 50, photo=st.split(":")[1])
        else: av = mark(st, dn, 50)
        ring = f'<svg style="position:absolute;left:-5px;top:-5px" width="60" height="60" viewBox="0 0 60 60"><circle cx="30" cy="30" r="28.5" fill="none" stroke="{col}" stroke-width="{2.6 if kind=="new" else 1.2}"/></svg>' if kind in ("new", "seen") else ""
        h += f'<div class="hl" style="left:{x}px"><svg width="72" height="{ln}" viewBox="0 0 72 {ln}"><path d="M36 0V{ln}" stroke="{col}" stroke-width="{2.6 if kind == "new" else 1.2}"/></svg><div style="position:relative;margin-top:{0 if kind=="add" else 5}px">{ring}{av}</div><span class="hn{" on" if kind=="new" else ""}">{nm}</span></div>'
    return h + "</div>"
CSS_A += ".s-chats .hang{height:118px}\n.s-chats .hang .hl{width:72px}\n"
