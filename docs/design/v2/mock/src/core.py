# Loom v2 mock helpers. Pure plumbing: tokens -> CSS vars, icons, threads, marks.
import json, base64, math, os
HERE = os.path.dirname(os.path.abspath(__file__))
D = os.path.join(HERE, "..", "..", "..")             # docs/design
TOK = json.load(open(os.path.join(HERE, "..", "..", "tokens.json"), encoding="utf-8"))
FONT64 = base64.b64encode(open(os.path.join(D, "fonts", "AnekTamil[wdth,wght].ttf"), "rb").read()).decode()
W, H = 412, 892
DYES = list(TOK["dyes"]["light"].keys())

def vars_css(th):
    c = TOK["chrome"][th]; s = ";".join(f"--{k}:{v}" for k, v in c.items())
    for n, d in TOK["dyes"][th].items():
        s += f";--{n}:{d['solid']};--{n}-on:{d['onSolid']};--{n}-tint:{d['tint']};--{n}-ground:{d['ground']};--{n}-cloth:{d['cloth']};--{n}-oncloth:{d['onCloth']}"
    return s

def dye(n):  # style fragment that binds the local dye
    return f"--d:var(--{n});--don:var(--{n}-on);--dt:var(--{n}-tint);--dg:var(--{n}-ground);--dc:var(--{n}-cloth);--dco:var(--{n}-oncloth);"

P = {
 "chats": '<path d="M5 4.5h14A1.5 1.5 0 0 1 20.5 6v9.5A1.5 1.5 0 0 1 19 17h-7.5L7 20.5V17H5a1.5 1.5 0 0 1-1.5-1.5V6A1.5 1.5 0 0 1 5 4.5z"/>',
 "calls": '<path d="M7.2 3.5h-2a1.6 1.6 0 0 0-1.6 1.7A16 16 0 0 0 18.8 20.4a1.6 1.6 0 0 0 1.7-1.6v-2.1a1 1 0 0 0-.8-1l-3.3-.8a1 1 0 0 0-1 .3l-1.5 1.6a12.5 12.5 0 0 1-5.7-5.7l1.6-1.5a1 1 0 0 0 .3-1l-.8-3.3a1 1 0 0 0-1-.8z"/>',
 "play": '<rect x="4" y="4" width="16" height="16" rx="5"/><circle cx="9" cy="9" r="1.3" fill="currentColor" stroke="none"/><circle cx="15" cy="15" r="1.3" fill="currentColor" stroke="none"/><circle cx="12" cy="12" r="1.3" fill="currentColor" stroke="none"/>',
 "assist": '<path d="M5 19L17.5 6.5"/><ellipse cx="18.6" cy="5.4" rx="1.6" ry="2.6" transform="rotate(45 18.6 5.4)"/><path d="M4 13c2.5-1 4 1 6.5 0"/>',
 "search": '<circle cx="10.5" cy="10.5" r="6"/><path d="M15 15l5 5"/>',
 "back": '<path d="M19 12H5M11 6l-6 6 6 6"/>',
 "more": '<circle cx="12" cy="5.5" r="1.3" fill="currentColor" stroke="none"/><circle cx="12" cy="12" r="1.3" fill="currentColor" stroke="none"/><circle cx="12" cy="18.5" r="1.3" fill="currentColor" stroke="none"/>',
 "plus": '<path d="M12 5v14M5 12h14"/>',
 "mic": '<rect x="9" y="3.5" width="6" height="11" rx="3"/><path d="M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v2.5"/>',
 "micoff": '<rect x="9" y="3.5" width="6" height="11" rx="3"/><path d="M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v2.5M4 4l16 16"/>',
 "send": '<path d="M12 19V5M6 11l6-6 6 6"/>',
 "camera": '<path d="M4 8.5A1.5 1.5 0 0 1 5.5 7h2l1.5-2h6l1.5 2h2A1.5 1.5 0 0 1 20 8.5v9A1.5 1.5 0 0 1 18.5 19h-13A1.5 1.5 0 0 1 4 17.5z"/><circle cx="12" cy="12.5" r="3.3"/>',
 "video": '<rect x="3.5" y="6.5" width="12" height="11" rx="2"/><path d="M15.5 10.5l5-3v9l-5-3"/>',
 "videooff": '<rect x="3.5" y="6.5" width="12" height="11" rx="2"/><path d="M15.5 10.5l5-3v9l-5-3M3 3l18 18"/>',
 "sticker": '<path d="M19.5 12.5V7A2.5 2.5 0 0 0 17 4.5H7A2.5 2.5 0 0 0 4.5 7v10A2.5 2.5 0 0 0 7 19.5h5.5z"/><path d="M12.5 19.5v-4.5a2.5 2.5 0 0 1 2.5-2.5h4.5"/><path d="M8.5 9.5h.01M13.5 9.5h.01"/>',
 "check": '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
 "close": '<path d="M6 6l12 12M18 6L6 18"/>',
 "pen": '<path d="M5 19l1-4L15.5 5.5a2 2 0 0 1 3 3L9 18z"/><path d="M13.5 7.5l3 3"/>',
 "bell": '<path d="M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15z"/><path d="M10 20.5h4"/>',
 "bolt": '<path d="M13 3L5.5 13.5H11L10 21l7.5-10.5H12z"/>',
 "lockscreen": '<rect x="6.5" y="3" width="11" height="18" rx="2.5"/><path d="M10.5 18h3"/>',
 "pin": '<path d="M12 21s-6.5-5.8-6.5-11a6.5 6.5 0 0 1 13 0c0 5.2-6.5 11-6.5 11z"/><circle cx="12" cy="10" r="2.3"/>',
 "people": '<circle cx="9" cy="9" r="3.2"/><path d="M3.5 19a5.5 5.5 0 0 1 11 0"/><path d="M15.5 6.2a3 3 0 0 1 0 5.6M17.5 14.2a5 5 0 0 1 3 4.8"/>',
 "clock": '<circle cx="12" cy="12" r="8"/><path d="M12 7.5V12l3 2"/>',
 "endcall": '<path d="M3.3 14.2c4.9-4.6 12.5-4.6 17.4 0l-1.6 2.6a1 1 0 0 1-1.2.4l-2.8-1.1a1 1 0 0 1-.6-.9v-2a11 11 0 0 0-5 0v2a1 1 0 0 1-.6.9l-2.8 1.1a1 1 0 0 1-1.2-.4z" fill="currentColor"/>',
 "msg": '<path d="M5 5h14v10H11l-4 3.5V15H5z"/>',
 "finger": '<path d="M8 19.5c1.5-2.5 2-5 2-7.5a2 2 0 0 1 4 0c0 3.5-1 6.5-2.5 8.5M5.5 15c.6-1 .9-2 1-3a5.5 5.5 0 0 1 11 0c0 2.3-.4 4.6-1.2 6.6M6.8 6.6A7.5 7.5 0 0 1 19.5 12"/>',
 "backspace": '<path d="M9 5.5h10A1.5 1.5 0 0 1 20.5 7v10a1.5 1.5 0 0 1-1.5 1.5H9L3.5 12z"/><path d="M11.5 9.5l5 5M16.5 9.5l-5 5"/>',
 "reply": '<path d="M10 7L5 12l5 5"/><path d="M5 12h9a5 5 0 0 1 5 5v1"/>',
 "gallery": '<rect x="3.5" y="4.5" width="17" height="15" rx="3"/><path d="M3.5 16l5-5 4 4 2.5-2.5 5 5"/><circle cx="15.5" cy="9" r="1.6"/>',
 "doc": '<path d="M6.5 3.5h7l4 4v13h-11z"/><path d="M13.5 3.5v4h4M9 12.5h6M9 16h6"/>',
 "contact": '<rect x="4" y="3.5" width="16" height="17" rx="3"/><circle cx="12" cy="10" r="2.8"/><path d="M7.5 17a4.5 4.5 0 0 1 9 0"/>',
 "audio": '<path d="M9 17.5V6l10-2v11.5"/><circle cx="6.5" cy="17.5" r="2.5"/><circle cx="16.5" cy="15.5" r="2.5"/>',
 "poll": '<path d="M5 20V10M12 20V4M19 20v-7"/>',
 "event": '<rect x="4" y="5" width="16" height="15" rx="3"/><path d="M4 10h16M8.5 3v4M15.5 3v4"/>',
 "draw": '<path d="M4 18c3-6 5 2 8-3s4-7 8-6"/><circle cx="20" cy="9" r="0.6" fill="currentColor"/>',
 "list": '<path d="M9 7h11M9 12h11M9 17h11"/><path d="M4 7l1 1 2-2M4 12l1 1 2-2M4 17l1 1 2-2"/>',
 "game": '<path d="M7 9h10a4 4 0 0 1 4 4v1.5a2.5 2.5 0 0 1-4.4 1.6L15 14H9l-1.6 2.1A2.5 2.5 0 0 1 3 14.5V13a4 4 0 0 1 4-4z"/><path d="M8 11.5v3M6.5 13h3"/><circle cx="16" cy="12.5" r=".9" fill="currentColor" stroke="none"/>',
 "flip": '<path d="M4 9a8 8 0 0 1 14-3l2 2M20 15a8 8 0 0 1-14 3l-2-2"/><path d="M20 4v4h-4M4 20v-4h4"/>',
 "speaker": '<path d="M4 9.5h3.5L12 5.5v13l-4.5-4H4z"/><path d="M15.5 9a4 4 0 0 1 0 6M18 6.5a7.5 7.5 0 0 1 0 11"/>',
 "chev": '<path d="M9 6l6 6-6 6"/>',
 "shield": '<path d="M12 3.5l7 3v5c0 4.5-3 7.5-7 9-4-1.5-7-4.5-7-9v-5z"/>',
 "sun": '<circle cx="12" cy="12" r="4"/><path d="M12 3v2M12 19v2M3 12h2M19 12h2M5.6 5.6L7 7M17 17l1.4 1.4M5.6 18.4L7 17M17 7l1.4-1.4"/>',
 "text": '<path d="M5 18L10 6l5 12M7 14h6M15.5 18l2.5-6 2.5 6M16.3 16.2h3.4"/>',
 "storage": '<ellipse cx="12" cy="6.5" rx="7.5" ry="3"/><path d="M4.5 6.5v11c0 1.7 3.4 3 7.5 3s7.5-1.3 7.5-3v-11M4.5 12c0 1.7 3.4 3 7.5 3s7.5-1.3 7.5-3"/>',
 "access": '<circle cx="12" cy="4.8" r="1.8"/><path d="M4.5 8.5l7.5 1.5 7.5-1.5M12 10v4.5M8.5 21l3.5-6.5 3.5 6.5"/>',
 "devices": '<rect x="3" y="5" width="12" height="9" rx="1.5"/><path d="M6 18h6M9 14v4"/><rect x="16.5" y="8" width="5" height="11" rx="1.2"/>',
 "key": '<circle cx="8" cy="12" r="4"/><path d="M12 12h9M18 12v3M15 12v2"/>',
 "info": '<circle cx="12" cy="12" r="8.5"/><path d="M12 11v5.5M12 7.8v.2"/>',
 "dye": '<path d="M12 3.5s6 6.4 6 10.5a6 6 0 0 1-12 0c0-4.1 6-10.5 6-10.5z"/>',
 "vault": '<rect x="4" y="5" width="16" height="14" rx="3"/><circle cx="12" cy="12" r="3"/><path d="M12 9v-1M12 16v-1M7 19v1.5M17 19v1.5"/>',
 "rules": '<path d="M5 4.5h10.5a3 3 0 0 1 3 3v12H8a3 3 0 0 1-3-3z"/><path d="M5 16.5a3 3 0 0 1 3-3h10.5"/>',
 "eye1": '<circle cx="12" cy="12" r="8.5"/><path d="M11 9l2-1.2V16"/>',
 "hd": '<rect x="3" y="6" width="18" height="12" rx="3"/><path d="M7 9.5v5M10.5 9.5v5M7 12h3.5M13.5 9.5v5h1.5a2.5 2.5 0 0 0 0-5z"/>',
 "lockdots": '<rect x="5" y="10.5" width="14" height="10" rx="2.5"/><path d="M8 10.5V8a4 4 0 0 1 8 0v2.5"/>',
}
def ic(name, s=24, sw=1.8, cls="", style=""):
    return f'<svg class="ic {cls}" style="{style}" width="{s}" height="{s}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round">{P[name]}</svg>'

# ---------- hand-drawn marks (sample strokes; in the app this is the person's own drawing) ----------
STROKES = {
 "loop":   [(18,70),(30,36),(52,26),(64,46),(48,62),(40,44),(62,30),(84,40),(80,66)],
 "wave":   [(14,58),(28,36),(42,62),(56,34),(70,62),(86,40)],
 "hook":   [(26,74),(30,40),(50,24),(72,34),(70,56),(50,60),(44,48)],
 "zig":    [(18,34),(40,70),(52,36),(66,68),(84,30)],
 "spiral": [(50,50),(58,46),(60,56),(48,62),(38,50),(46,36),(64,34),(74,52),(64,72),(40,74),(24,56)],
 "flick":  [(20,66),(42,58),(58,40),(66,26),(70,44),(64,62),(80,70)],
 "swirl":  [(22,46),(38,30),(56,40),(48,58),(34,52),(46,40),(70,46),(84,62)],
}
def catmull(pts, closed=False):
    if len(pts) < 2: return ""
    d = f"M{pts[0][0]:.1f} {pts[0][1]:.1f}"
    for i in range(len(pts)-1):
        p0 = pts[i-1] if i > 0 else pts[i]; p1 = pts[i]; p2 = pts[i+1]; p3 = pts[i+2] if i+2 < len(pts) else p2
        c1 = (p1[0]+(p2[0]-p0[0])/6, p1[1]+(p2[1]-p0[1])/6); c2 = (p2[0]-(p3[0]-p1[0])/6, p2[1]-(p3[1]-p1[1])/6)
        d += f" C{c1[0]:.1f} {c1[1]:.1f} {c2[0]:.1f} {c2[1]:.1f} {p2[0]:.1f} {p2[1]:.1f}"
    return d
def mark(stroke, dname, size, ring=None, photo=None, sw=7):
    """Avatar: tinted disc + the person's drawn stroke in their dye, or a photo. ring: 'new'|'seen'."""
    pad = 5 if ring else 0; t = size + 2*pad
    rg = ""
    if ring == "new": rg = f'<circle cx="50" cy="50" r="{50+pad*100/size-2:.1f}" fill="none" stroke="var(--{dname})" stroke-width="{300/size:.2f}"/>'
    if ring == "seen": rg = f'<circle cx="50" cy="50" r="{50+pad*100/size-2:.1f}" fill="none" stroke="var(--lineStrong)" stroke-width="{150/size:.2f}"/>'
    if photo: inner = f'<clipPath id="cp{photo}{size}"><circle cx="50" cy="50" r="50"/></clipPath><g clip-path="url(#cp{photo}{size})">{PHOTOS[photo](100,100)}</g>'
    elif stroke == "group":
        inner = f'<circle cx="50" cy="50" r="50" fill="var(--{dname}-tint)"/>' + group_glyph()
    else:
        inner = f'<circle cx="50" cy="50" r="50" fill="var(--{dname}-tint)"/><path d="{catmull(STROKES[stroke])}" fill="none" stroke="var(--{dname})" stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round"/>'
    vb = -pad*100/size
    return f'<svg class="av" width="{t}" height="{t}" viewBox="{vb:.1f} {vb:.1f} {100-2*vb:.1f} {100-2*vb:.1f}">{inner}{rg}</svg>'
def group_glyph():
    g = ""
    for x, dn, y in [(32, "marigold", 62), (50, "moss", 74), (68, "woad", 56)]:
        g += f'<path d="M{x} 18 V{y}" stroke="var(--{dn})" stroke-width="5" stroke-linecap="round"/><circle cx="{x}" cy="{y+2}" r="8" fill="var(--{dn})"/>'
    return f'<path d="M22 18 H78" stroke="var(--text2)" stroke-width="4" stroke-linecap="round"/>' + g

# ---------- photographic placeholders (vector, blurred): stand-ins for real images ----------
def ph_dusk(w, h, uid="a"):
    return f'''<defs><linearGradient id="sk{uid}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#3C5A78"/><stop offset=".55" stop-color="#D99A6A"/><stop offset="1" stop-color="#E9C08A"/></linearGradient>
<filter id="bl{uid}"><feGaussianBlur stdDeviation="{w/90:.2f}"/></filter></defs>
<rect width="{w}" height="{h}" fill="url(#sk{uid})"/><g filter="url(#bl{uid})"><circle cx="{w*.68}" cy="{h*.58}" r="{w*.07}" fill="#FCE3B0"/>
<path d="M0 {h*.66} Q{w*.25} {h*.56} {w*.5} {h*.64} T{w} {h*.6} V{h} H0z" fill="#5B4A3E"/><path d="M0 {h*.78} Q{w*.4} {h*.68} {w} {h*.8} V{h} H0z" fill="#2E2925"/>
<rect x="{w*.12}" y="{h*.48}" width="{w*.018}" height="{h*.24}" fill="#2A2420"/><circle cx="{w*.13}" cy="{h*.46}" r="{w*.07}" fill="#2F2A24"/></g>'''
def ph_table(w, h, uid="b"):
    return f'''<defs><filter id="bt{uid}"><feGaussianBlur stdDeviation="{w/70:.2f}"/></filter><radialGradient id="rg{uid}" cx=".4" cy=".35" r=".9"><stop offset="0" stop-color="#C98E57"/><stop offset="1" stop-color="#6A4024"/></radialGradient></defs>
<rect width="{w}" height="{h}" fill="url(#rg{uid})"/><g filter="url(#bt{uid})"><ellipse cx="{w*.45}" cy="{h*.52}" rx="{w*.32}" ry="{h*.2}" fill="#E8E0D2"/><ellipse cx="{w*.45}" cy="{h*.5}" rx="{w*.2}" ry="{h*.12}" fill="#D2A04A"/>
<ellipse cx="{w*.44}" cy="{h*.48}" rx="{w*.1}" ry="{h*.05}" fill="#8F3E1E"/><circle cx="{w*.86}" cy="{h*.2}" r="{w*.12}" fill="#EFE7D8"/><circle cx="{w*.86}" cy="{h*.2}" r="{w*.07}" fill="#6E8F3A"/><rect x="{w*.05}" y="{h*.78}" width="{w*.5}" height="{h*.05}" rx="{h*.02}" fill="#B9B2A3"/></g>'''
def ph_sea(w, h, uid="c"):
    return f'''<defs><linearGradient id="se{uid}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#9DB9C6"/><stop offset=".5" stop-color="#5E8FA3"/><stop offset=".52" stop-color="#2F5F73"/><stop offset="1" stop-color="#C8B79A"/></linearGradient><filter id="bs{uid}"><feGaussianBlur stdDeviation="{w/100:.2f}"/></filter></defs>
<rect width="{w}" height="{h}" fill="url(#se{uid})"/><g filter="url(#bs{uid})"><path d="M0 {h*.7} Q{w*.5} {h*.62} {w} {h*.72} V{h} H0z" fill="#D9CBAF"/><path d="M{w*.2} {h*.68} q{w*.05} -{h*.02} {w*.1} 0" stroke="#F4EFE6" stroke-width="{w*.01}" fill="none"/>
<ellipse cx="{w*.7}" cy="{h*.2}" rx="{w*.22}" ry="{h*.05}" fill="#C7D7DE"/></g>'''
def ph_person(w, h, uid="d"):
    return f'''<defs><linearGradient id="pg{uid}" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#4C5A52"/><stop offset="1" stop-color="#1F2622"/></linearGradient><filter id="pf{uid}"><feGaussianBlur stdDeviation="{w/60:.2f}"/></filter>
<radialGradient id="pl{uid}" cx=".3" cy=".25" r=".6"><stop offset="0" stop-color="#E8D2A8" stop-opacity=".55"/><stop offset="1" stop-color="#E8D2A8" stop-opacity="0"/></radialGradient></defs>
<rect width="{w}" height="{h}" fill="url(#pg{uid})"/><rect width="{w}" height="{h}" fill="url(#pl{uid})"/><g filter="url(#pf{uid})"><rect x="{w*.06}" y="{h*.1}" width="{w*.22}" height="{h*.34}" rx="{w*.02}" fill="#6F7C68"/>
<ellipse cx="{w*.52}" cy="{h*.4}" rx="{w*.17}" ry="{w*.21}" fill="#B98B68"/><path d="M{w*.32} {h*.34} q{w*.2} -{h*.2} {w*.4} 0 q-{w*.02} -{h*.12} -{w*.2} -{h*.12} q-{w*.18} 0 -{w*.2} {h*.12}z" fill="#2B211B"/>
<path d="M{w*.1} {h} Q{w*.14} {h*.62} {w*.52} {h*.62} Q{w*.9} {h*.62} {w*.94} {h} z" fill="#7A3B2E"/></g>'''
def ph_self(w, h, uid="e"):
    return f'''<defs><linearGradient id="sg{uid}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#D8CFC0"/><stop offset="1" stop-color="#8C8273"/></linearGradient><filter id="sf{uid}"><feGaussianBlur stdDeviation="{w/40:.2f}"/></filter></defs>
<rect width="{w}" height="{h}" fill="url(#sg{uid})"/><g filter="url(#sf{uid})"><ellipse cx="{w*.5}" cy="{h*.42}" rx="{w*.2}" ry="{w*.25}" fill="#8E6448"/><path d="M{w*.28} {h*.35} q{w*.22} -{h*.2} {w*.44} 0 q0 -{h*.1} -{w*.22} -{h*.1} q-{w*.22} 0 -{w*.22} {h*.1}z" fill="#3A2C22"/>
<path d="M{w*.05} {h} Q{w*.1} {h*.66} {w*.5} {h*.66} Q{w*.9} {h*.66} {w*.95} {h}z" fill="#36506A"/></g>'''
PHOTOS = {"dusk": lambda w, h: ph_dusk(w, h, f"d{w}{h}"), "table": lambda w, h: ph_table(w, h, f"t{w}{h}"),
          "sea": lambda w, h: ph_sea(w, h, f"s{w}{h}"), "person": lambda w, h: ph_person(w, h, f"p{w}{h}"), "self": lambda w, h: ph_self(w, h, f"e{w}{h}")}
def photo(kind, w, h, r=0, extra=""):
    return f'<svg class="photo" width="{w}" height="{h}" viewBox="0 0 {w} {h}" style="border-radius:{r}px;{extra}">{PHOTOS[kind](w, h)}</svg>'

def pluck_path(x0, y0, x1, y1, amp=0, waves=1.5, phase=0, steps=48):
    """A thread from (x0,y0) to (x1,y1); amp>0 draws it mid-pluck (sine envelope, fixed ends)."""
    pts = []; L = math.hypot(x1-x0, y1-y0); nx, ny = -(y1-y0)/L, (x1-x0)/L
    for i in range(steps+1):
        t = i/steps; env = math.sin(math.pi*t)
        o = amp*env*math.sin(2*math.pi*waves*t + phase)
        pts.append((x0+(x1-x0)*t+nx*o, y0+(y1-y0)*t+ny*o))
    return "M" + " L".join(f"{x:.1f} {y:.1f}" for x, y in pts)

def statusbar(): return '<div class="sb"><span>22:41</span><span class="sbi"><i></i><i></i><b></b></span></div>'
def gesture(): return '<div class="gest"><i></i></div>'

def bottombar(active, badge=True):
    """Fixed 80 dp bar. Its top edge is a thread that sags under the active destination (bead at the low point)."""
    items = [("chats", "Chats"), ("calls", "Calls"), ("play", "Play"), ("assist", "Assistant")]
    xs = [51.5, 154.5, 257.5, 360.5]; ax = xs[[k for k, _ in items].index(active)]
    sag = f"M0 1 H{ax-58:.1f} C{ax-30:.1f} 1 {ax-26:.1f} 9 {ax:.1f} 9 C{ax+26:.1f} 9 {ax+30:.1f} 1 {ax+58:.1f} 1 H412"
    h = f'<nav class="nb"><svg class="nbt" width="412" height="14" viewBox="0 0 412 14"><path d="{sag}" fill="none" stroke="var(--ink)" stroke-width="1.5"/><circle cx="{ax}" cy="9.5" r="3.5" fill="var(--ink)"/></svg>'
    for (k, l), x in zip(items, xs):
        on = " on" if k == active else ""
        b = '<em class="nbadge">3</em>' if (k == "chats" and badge) else ('<em class="ndot"></em>' if k == "play" else "")
        h += f'<div class="ni{on}"><span class="nic">{ic(k, 24, 2.1 if on else 1.7)}{b}</span><span class="nl">{l}</span></div>'
    return h + "</nav>"

def cord(d, col, w, ply=None, shadow=True):
    """A twisted two-ply cord: base stroke + short diagonal ply highlights + soft contact shadow."""
    if ply is None: ply = "rgba(0,0,0,.12)" if col.startswith("#F") else "rgba(255,255,255,.22)"
    out = ""
    if shadow: out += f'<path d="{d}" fill="none" stroke="#000" stroke-opacity=".16" stroke-width="{w*1.1:.1f}" stroke-linecap="round" stroke-linejoin="round" transform="translate({w*.35:.1f} {w*.6:.1f})" filter="url(#soft)"/>'
    out += f'<path d="{d}" fill="none" stroke="{col}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round"/>'
    out += f'<path d="{d}" fill="none" stroke="{ply}" stroke-width="{w*.8:.1f}" stroke-dasharray="{w*.16:.2f} {w*.46:.2f}" stroke-linecap="butt"/>'
    return out
SOFT = '<defs><filter id="soft" x="-20%" y="-20%" width="140%" height="140%"><feGaussianBlur stdDeviation="2.2"/></filter></defs>'
def weave(w, h, col="#fff", op=.07, step=4):
    """Cloth texture for moments: fine warp and weft hairlines (AGSL shader in the app; this is its still)."""
    return (f'<defs><pattern id="wv{w}{h}" width="{step}" height="{step}" patternUnits="userSpaceOnUse"><path d="M0 .5H{step}" stroke="{col}" stroke-opacity="{op}" stroke-width="1"/>'
            f'<path d="M.5 0V{step}" stroke="#000" stroke-opacity="{op*.9:.3f}" stroke-width="1"/></pattern>'
            f'<radialGradient id="sh{w}{h}" cx=".3" cy=".2" r="1"><stop offset="0" stop-color="#fff" stop-opacity=".10"/><stop offset=".6" stop-color="#fff" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity=".16"/></radialGradient></defs>'
            f'<rect width="{w}" height="{h}" fill="url(#wv{w}{h})"/><rect width="{w}" height="{h}" fill="url(#sh{w}{h})"/>')
# the mark: a thread that loops once and runs on (also the launcher icon and the welcome knot)
MARK_PTS = [(14,66),(34,66),(54,60),(66,46),(60,30),(44,27),(35,40),(42,56),(62,64),(86,64),(100,60)]
def mark_paths(sx=1, sy=1, ox=0, oy=0):
    pts = [(ox+x*sx, oy+y*sy) for x, y in MARK_PTS]
    return catmull(pts[:5]), catmull(pts[3:8]), catmull(pts[6:])

# ---------- the mark v2: an overhand knot in a running thread (open trefoil) ----------
def knot_pts(s=1.0, cx=0.0, cy=0.0, tail=4.0, n=360):
    """Overhand knot: trefoil P(t)=(sin t+2 sin 2t, -(cos t-2 cos 2t)) cut at its lowest lobe (t=pi); tails run out
    horizontally from the cut. Returns the polyline (unit: s per trefoil unit) from the left tail end to the right tail end."""
    P = lambda t: (math.sin(t) + 2*math.sin(2*t), -(math.cos(t) - 2*math.cos(2*t)))
    core = [P(math.pi + 2*math.pi*i/n) for i in range(n+1)]          # starts and ends at (0,3), the bottom lobe tip
    left = [(-tail + tail*i/20, 3.0) for i in range(20)]               # left tail into the start
    right = [(tail*i/20, 3.0) for i in range(1, 21)]                   # right tail out of the end
    # the trefoil leaves (0,3) heading +x at t=pi+; so feed the start from the right tail side reversed for continuity
    seq = [(x, y) for x, y in reversed(right)] + core + [(x, y) for x, y in reversed(left)]
    return [(cx + x*s, cy + y*s) for x, y in seq]

def _seg_x(p1, p2, p3, p4):
    d = (p2[0]-p1[0])*(p4[1]-p3[1]) - (p2[1]-p1[1])*(p4[0]-p3[0])
    if abs(d) < 1e-12: return None
    ua = ((p4[0]-p3[0])*(p1[1]-p3[1]) - (p4[1]-p3[1])*(p1[0]-p3[0])) / d
    ub = ((p2[0]-p1[0])*(p1[1]-p3[1]) - (p2[1]-p1[1])*(p1[0]-p3[0])) / d
    return (ua, ub) if 0 <= ua <= 1 and 0 <= ub <= 1 else None

def knot_svg_cord(pts, col, w, halo, ply=True, upto=None):
    """Draw a polyline knot with alternating over/under crossings: the over strand gets a halo in the ground colour."""
    if upto is not None: pts = pts[:max(2, int(len(pts)*upto))]
    xs = []
    for i in range(len(pts)-1):
        for j in range(i+2, len(pts)-1):
            r = _seg_x(pts[i], pts[i+1], pts[j], pts[j+1])
            if r: xs.append((i, j))
    xs.sort(); events = []
    for k, (i, j) in enumerate(xs): events.append(j if k % 2 == 0 else i)   # alternate which pass is on top
    path = lambda a, b: "M" + " L".join(f"{x:.1f} {y:.1f}" for x, y in pts[a:b+1])
    out = cord(path(0, len(pts)-1), col, w, shadow=True) if ply else f'<path d="{path(0, len(pts)-1)}" fill="none" stroke="{col}" stroke-width="{w}" stroke-linecap="round"/>'
    for e in events:
        a, b = max(0, e-9), min(len(pts)-1, e+10)
        out += f'<path d="{path(a, b)}" fill="none" stroke="{halo}" stroke-width="{w*2.0:.1f}" stroke-linecap="butt"/>'
        out += (cord(path(a, b), col, w, shadow=False) if ply else f'<path d="{path(a, b)}" fill="none" stroke="{col}" stroke-width="{w}" stroke-linecap="butt"/>')
    return out

def knot_svg_cord(pts, col, w, halo=None, ply=True, upto=None):
    """v2 (juror fix): continuous strands with real gaps at each under-crossing; no redrawn segments, so no seams."""
    if upto is not None: pts = pts[:max(2, int(len(pts)*upto))]
    xs = []
    for i in range(len(pts)-1):
        for j in range(i+2, len(pts)-1):
            r = _seg_x(pts[i], pts[i+1], pts[j], pts[j+1])
            if r: xs.append((i, j, (pts[i][0]+(pts[i+1][0]-pts[i][0])*r[0], pts[i][1]+(pts[i+1][1]-pts[i][1])*r[0])))
    xs.sort()
    cut = set()
    for k, (i, j, X) in enumerate(xs):
        u = i if k % 2 == 0 else j                       # alternate: the under pass gets the gap
        for q in range(max(0, u-60), min(len(pts), u+60)):
            if math.hypot(pts[q][0]-X[0], pts[q][1]-X[1]) < w*1.25: cut.add(q)
    runs, cur = [], []
    for q, p in enumerate(pts):
        if q in cut:
            if len(cur) > 1: runs.append(cur)
            cur = []
        else: cur.append(p)
    if len(cur) > 1: runs.append(cur)
    out = ""
    for r in runs:
        d = "M" + " L".join(f"{x:.1f} {y:.1f}" for x, y in r)
        out += cord(d, col, w, shadow=ply) if ply else f'<path d="{d}" fill="none" stroke="{col}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round"/>'
    return out
