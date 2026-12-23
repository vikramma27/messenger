import json, base64, math, sys, hashlib
D = "Q:/_Claude_Work/App - Communication/docs/design/"
T = json.load(open("tok.json", encoding="utf-8"))["tokens"]
AV = {"light": [("#DFE3F8","#1B2470"),("#F1E2C6","#5A3600"),("#D5EADB","#14502C"),("#F3DAE6","#6B1E44"),("#E3E0D8","#2F3036")],
      "dark":  [("#242C66","#DDE1FF"),("#3D2E14","#F5D9A8"),("#173826","#BDEBCD"),("#46203A","#F8CFE2"),("#2A2E38","#D9DBE2")]}
font64 = base64.b64encode(open(D+"fonts/AnekTamil[wdth,wght].ttf","rb").read()).decode()

def ic(name, s=24, sw=1.8, cls=""):
    P = {
    "chats":'<path d="M5 4.5h14A1.5 1.5 0 0 1 20.5 6v9.5A1.5 1.5 0 0 1 19 17h-7.5L7 20.5V17H5a1.5 1.5 0 0 1-1.5-1.5V6A1.5 1.5 0 0 1 5 4.5z"/>',
    "calls":'<path d="M7.2 3.5h-2a1.6 1.6 0 0 0-1.6 1.7A16 16 0 0 0 18.8 20.4a1.6 1.6 0 0 0 1.7-1.6v-2.1a1 1 0 0 0-.8-1l-3.3-.8a1 1 0 0 0-1 .3l-1.5 1.6a12.5 12.5 0 0 1-5.7-5.7l1.6-1.5a1 1 0 0 0 .3-1l-.8-3.3a1 1 0 0 0-1-.8z"/>',
    "play":'<rect x="4" y="4" width="16" height="16" rx="4"/><circle cx="9" cy="9" r="1.3" fill="currentColor" stroke="none"/><circle cx="15" cy="15" r="1.3" fill="currentColor" stroke="none"/><circle cx="15" cy="9" r="1.3" fill="currentColor" stroke="none"/><circle cx="9" cy="15" r="1.3" fill="currentColor" stroke="none"/>',
    "assist":'<path d="M12 3.5v3M12 17.5v3M3.5 12h3M17.5 12h3"/><circle cx="12" cy="12" r="4.2"/>',
    "search":'<circle cx="10.5" cy="10.5" r="6"/><path d="M15 15l5 5"/>',
    "back":'<path d="M19 12H5M11 6l-6 6 6 6"/>',
    "more":'<circle cx="12" cy="5.5" r="1.3" fill="currentColor" stroke="none"/><circle cx="12" cy="12" r="1.3" fill="currentColor" stroke="none"/><circle cx="12" cy="18.5" r="1.3" fill="currentColor" stroke="none"/>',
    "plus":'<path d="M12 5v14M5 12h14"/>',
    "mic":'<rect x="9" y="3.5" width="6" height="11" rx="3"/><path d="M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v2.5"/>',
    "send":'<path d="M12 19V5M6 11l6-6 6 6"/>',
    "camera":'<path d="M4 8.5A1.5 1.5 0 0 1 5.5 7h2l1.5-2h6l1.5 2h2A1.5 1.5 0 0 1 20 8.5v9A1.5 1.5 0 0 1 18.5 19h-13A1.5 1.5 0 0 1 4 17.5z"/><circle cx="12" cy="12.5" r="3.3"/>',
    "video":'<rect x="3.5" y="6.5" width="12" height="11" rx="2"/><path d="M15.5 10.5l5-3v9l-5-3"/>',
    "face":'<circle cx="12" cy="12" r="8"/><path d="M8.8 14.2a4 4 0 0 0 6.4 0"/><circle cx="9.3" cy="10" r="1" fill="currentColor" stroke="none"/><circle cx="14.7" cy="10" r="1" fill="currentColor" stroke="none"/>',
    "check":'<path d="M5 12.5l4.5 4.5L19 7.5"/>',
    "close":'<path d="M6 6l12 12M18 6L6 18"/>',
    "pen":'<path d="M5 19l1-4L15.5 5.5a2 2 0 0 1 3 3L9 18z"/><path d="M13.5 7.5l3 3"/>',
    "bell":'<path d="M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15z"/><path d="M10 20.5h4"/>',
    "bolt":'<path d="M13 3L5.5 13.5H11L10 21l7.5-10.5H12z"/>',
    "phonefull":'<rect x="6.5" y="3" width="11" height="18" rx="2.5"/><path d="M10.5 18h3"/>',
    "pin":'<path d="M12 21s-6.5-5.8-6.5-11a6.5 6.5 0 0 1 13 0c0 5.2-6.5 11-6.5 11z"/><circle cx="12" cy="10" r="2.3"/>',
    "people":'<circle cx="9" cy="9" r="3.2"/><path d="M3.5 19a5.5 5.5 0 0 1 11 0"/><path d="M15.5 6.2a3 3 0 0 1 0 5.6M17.5 14.2a5 5 0 0 1 3 4.8"/>',
    "mute":'<path d="M6 16.5V11a6 6 0 0 1 9.7-4.7M18 10.5v6l1.5 1.5H8"/><path d="M4 4l16 16"/>',
    "timer":'<circle cx="12" cy="13" r="7.5"/><path d="M12 9v4l2.5 2M9.5 2.5h5"/>',
    "endcall":'<path d="M3.3 14.2c4.9-4.6 12.5-4.6 17.4 0l-1.6 2.6a1 1 0 0 1-1.2.4l-2.8-1.1a1 1 0 0 1-.6-.9v-2a11 11 0 0 0-5 0v2a1 1 0 0 1-.6.9l-2.8 1.1a1 1 0 0 1-1.2-.4z" fill="currentColor"/>',
    "msg":'<path d="M5 5h14v10H11l-4 3.5V15H5z"/>',
    "finger":'<path d="M8 19.5c1.5-2.5 2-5 2-7.5a2 2 0 0 1 4 0c0 3.5-1 6.5-2.5 8.5M5.5 15c.6-1 .9-2 1-3a5.5 5.5 0 0 1 11 0c0 2.3-.4 4.6-1.2 6.6M6.8 6.6A7.5 7.5 0 0 1 19.5 12"/>',
    "backspace":'<path d="M9 5.5h10A1.5 1.5 0 0 1 20.5 7v10a1.5 1.5 0 0 1-1.5 1.5H9L3.5 12z"/><path d="M11.5 9.5l5 5M16.5 9.5l-5 5"/>',
    "reply":'<path d="M10 7L5 12l5 5"/><path d="M5 12h9a5 5 0 0 1 5 5v1"/>',
    "folder":'<path d="M3.5 7A1.5 1.5 0 0 1 5 5.5h4l2 2h8A1.5 1.5 0 0 1 20.5 9v8.5A1.5 1.5 0 0 1 19 19H5a1.5 1.5 0 0 1-1.5-1.5z"/>',
    "die":'<rect x="4" y="4" width="16" height="16" rx="4"/>',
    }[name]
    return f'<svg class="ic {cls}" width="{s}" height="{s}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round">{P}</svg>'

def sigil(seed, size, th, ring=None, label=None):
    # default avatar: tonal circle + monogram (one initial), colour picked from the identity key hash
    h = hashlib.md5(seed.encode()).digest()
    bg, fg = AV[th][h[0] % 5]
    c = size/2; ch = (label or seed)[0].upper()
    rg = ""
    if ring == "new": rg = f'<circle cx="{c}" cy="{c}" r="{c+3.5}" fill="none" stroke="var(--primary)" stroke-width="2.5"/>'
    if ring == "seen": rg = f'<circle cx="{c}" cy="{c}" r="{c+3.5}" fill="none" stroke="var(--lineStrong)" stroke-width="1.2"/>'
    pad = 6 if ring else 0
    fs = size*0.42
    return f'<svg class="av" width="{size+2*pad}" height="{size+2*pad}" viewBox="{-pad} {-pad} {size+2*pad} {size+2*pad}"><circle cx="{c}" cy="{c}" r="{c}" fill="{bg}"/><text x="{c}" y="{c+fs*0.36:.1f}" text-anchor="middle" font-family="Anek Tamil" font-weight="600" font-size="{fs:.1f}" style="font-stretch:112%" fill="{fg}">{ch}</text>{rg}</svg>'

def mark(s, col="var(--primary)", sw=None):
    return f'<svg width="{s}" height="{s}" viewBox="0 0 24 24"><path d="M5.24 13.81A7 7 0 1 1 10.19 18.76" fill="none" stroke="{col}" stroke-width="{sw or 2.4}" stroke-linecap="round"/><path d="M15.6 4.6A10.3 10.3 0 0 1 21.6 10.4" fill="none" stroke="{col}" stroke-opacity=".55" stroke-width="1.4" stroke-linecap="round"/><circle cx="12" cy="12" r="2.6" fill="{col}"/></svg>'

def state(kind):  # delivery state glyphs 14px
    if kind=="sent": g='<circle cx="7" cy="7" r="4.2" fill="none" stroke="currentColor" stroke-width="1.4"/>'
    elif kind=="delivered": g='<circle cx="7" cy="7" r="4.2" fill="none" stroke="currentColor" stroke-width="1.4"/><circle cx="7" cy="7" r="1.7" fill="currentColor"/>'
    else: g='<circle cx="7" cy="7" r="4.9" fill="currentColor"/>'
    return f'<svg width="14" height="14" viewBox="0 0 14 14">{g}</svg>'

def statusbar(dark_on=False):
    return '<div class="sb"><span>9:41</span><span class="sbi"><i></i><i></i><b></b></span></div>'
def gesture(): return '<div class="gest"><i></i></div>'

def navbar(active):
    items=[("chats","Chats"),("calls","Calls"),("play","Play"),("assist","Assistant")]
    h='<nav class="nb">'
    for k,l in items:
        on = ' on' if k==active else ''
        badge = '<em class="nbadge">3</em>' if k=="chats" else ('<em class="ndot"></em>' if k=="play" else '')
        h+=f'<div class="ni{on}"><span class="pill">{ic(k)}{badge}</span><span class="nl">{l}</span></div>'
    return h+'</nav>'

# ---------- screens ----------
def s_opening(th):
    rings=""
    for (cx,cy,n,base) in [(96,196,7,18),(262,236,6,14)]:
        for i in range(n):
            r = base + i*26; op = max(0.06, 0.55 - i*0.075)
            rings += f'<circle cx="{cx}" cy="{cy}" r="{r}" fill="none" stroke="var(--ring)" stroke-opacity="{op:.2f}" stroke-width="{1.6 if i else 2.2}"/>'
    return f'''{statusbar()}
<div class="open">
 <svg class="ofield" width="360" height="430" viewBox="0 0 360 430">{rings}<circle cx="96" cy="196" r="6" fill="var(--primary)"/><circle cx="262" cy="236" r="4" fill="var(--primary)" fill-opacity=".7"/></svg>
 <div class="openText">
  <div class="mk">{mark(40)}</div>
  <h1 class="display">App name</h1>
  <p class="body t2">Messages that arrive only where they are meant to. A private circle on a server you trust.</p>
 </div>
 <div class="ways">
  <div class="label t3 cap">Three ways in</div>
  <button class="btn primary full">Join with an invitation</button>
  <div class="way"><div><div class="titleS">Restore from a backup</div><div class="small t2">Your encrypted backup file and its recovery key</div></div>{ic("back",20,cls="fwd")}</div>
  <div class="way"><div><div class="titleS">Link as a second device</div><div class="small t2">Scan a code shown on your phone or tablet</div></div>{ic("back",20,cls="fwd")}</div>
  <p class="cap t3 center">No phone number, email or Google account.</p>
 </div>
</div>{gesture()}'''

def s_invite(th):
    return f'''{statusbar()}
<div class="tb">{ic("back")}<span class="title">Join with an invitation</span></div>
<div class="cam">
 <div class="vf"><i class="c1"></i><i class="c2"></i><i class="c3"></i><i class="c4"></i>
  <svg class="qr" width="132" height="132" viewBox="0 0 11 11">{''.join(f'<rect x="{x}" y="{y}" width="1" height="1"/>' for x in range(11) for y in range(11) if (x*7+y*3+x*y)%5<2 or (x<3 and y<3) or (x>7 and y<3) or (x<3 and y>7))}</svg>
 </div>
 <p class="small camt">Point at the invitation code, or <u>paste the link</u></p>
</div>
<div class="sheet">
 <div class="grab"></div>
 <div class="row gap12">{mark(28)}<div><div class="title">Invitation found</div><div class="small t2">Single use · expires in 6 days</div></div></div>
 <dl class="facts">
  <dt>From</dt><dd>Host</dd>
  <dt>Server</dt><dd>home-server.example</dd>
  <dt>Identity</dt><dd class="ok">{ic("check",18,2.2)} The server proved it is the one named in this invitation.</dd>
 </dl>
 <button class="btn primary full">Continue</button>
 <button class="btn text full">Scan a different code</button>
</div>{gesture()}'''

def s_perms(th):
    def item(icn,title,why,act,done=False):
        a = f'<span class="chipok">{ic("check",16,2.2)} Allowed</span>' if done else (f'<button class="btn tonal sm">{act}</button>' if act in("Allow",) else f'<span class="later small t3">{act}</span>')
        return f'<div class="perm"><span class="pic">{ic(icn,22)}</span><div class="pt"><div class="titleS">{title}</div><div class="small t2">{why}</div></div>{a}</div>'
    return f'''{statusbar()}
<div class="tb">{ic("back")}<span class="step small t3">Step 4 of 4</span></div>
<div class="pad">
 <h2 class="headline">Ready to receive</h2>
 <p class="body t2 mt8">Each permission is asked once, with its reason. Change any of them later in Settings.</p>
</div>
<div class="perms">
 {item("bell","Notifications","So messages and calls reach you. No message text on the lock screen unless you choose.","Allow",True)}
 {item("bolt","Reliable delivery","Lets the app keep its own link to your server, without Google, so Android does not pause it.","Allow")}
 {item("phonefull","Calls on the lock screen","Shows an incoming call full screen, like a phone call.","Allow")}
 <div class="sep small t3">Asked later, when you need them</div>
 {item("mic","Microphone and camera","The first time you record a voice note or start a call.","Later")}
 {item("pin","Location","Only when you choose to share where you are.","Later")}
 {item("people","Contacts","Never asked. People join your circle by invitation.","Never")}
</div>
<div class="foot"><button class="btn primary full">Continue</button></div>{gesture()}'''

def s_list(th):
    rows=[("Family group","grp", "<b>Guest:</b> Sunday lunch at one?","9:38",3,"new",""),
          ("Contact","c1", f'{ic("mic",15,2)} Voice note · 0:42',"9:12",1,"",""),
          ("Host","h1", f'<span class="st">{state("delivered")}</span>You: Thanks, it works now',"Yesterday",0,"","pin"),
          ("Weekend group","w1", f'{ic("play",15,2)} Your turn in Homeward',"Yesterday",0,"","mute"),
          ("Guest","g1", "நாளைக்கு காலையில பார்க்கலாம்","Mon",0,"",""),
          ("Neighbour","n1", "Seri, naan 6 mani ku varen","Sun",0,"",""),
          ("Temporary chat","t1", f'{ic("timer",15,2)} Messages go after 24 hours',"Sat",0,"","")]
    R=""
    for name,seed,prev,time,unread,ring,flag in rows:
        arr = '<span class="arr"></span>' if ring=="new" else ''
        fl = ic("mute",16,1.8,"flag") if flag=="mute" else (f'<svg class="flag" width="14" height="14" viewBox="0 0 24 24" fill="currentColor"><path d="M14 3l7 7-3 1-4 4 .5 4.5L13 21 8.5 16.5 3 22l-1-1 5.5-5.5L3 11l1.5-1.5L9 10l4-4z"/></svg>' if flag=="pin" else "")
        ub = f'<span class="ub">{unread}</span>' if unread else ''
        R+=f'''<div class="cr{' un' if unread else ''}"><span class="avw">{arr}{sigil(name,52,th)}</span><div class="cm"><div class="r1"><span class="titleS ell">{name}</span><span class="meta {'pc' if unread else 't3'}">{time}</span></div><div class="r2"><span class="prev ell">{prev}</span>{fl}{ub}</div></div></div>'''
    st = "".join(f'<div class="sti">{sigil(n,52,th,r)}<span class="cap t2 ell">{n}</span></div>' for n,s,r in [("Contact","c1","new"),("Host","h1","new"),("Guest","g1","seen"),("Neighbour","n1","seen")])
    return f'''{statusbar()}
<div class="tb big"><span class="wm">App name</span><span class="sp"></span>{ic("search")}<span class="me">{sigil("You",32,th)}</span></div>
<div class="status"><div class="sti"><span class="addst">{ic("plus",22,2)}</span><span class="cap t2">My status</span></div>{st}</div>
<div class="chips"><span class="chip on">All</span><span class="chip">Unread <b>3</b></span><span class="chip">Groups</span><span class="chip">{ic("folder",16)} Family</span></div>
<div class="list">{R}</div>
<div class="fab">{ic("pen",24,2)}</div>
{navbar("chats")}{gesture()}'''

def s_conv(th):
    wave = "".join(f'<i style="height:{4+abs(math.sin(i*0.9)*14+math.sin(i*2.3)*6):.0f}px" class="{"pl" if i<11 else ""}"></i>' for i in range(30))
    return f'''{statusbar()}
<div class="tb conv">{ic("back")}<span class="avs">{sigil("Contact",36,th)}</span><div class="ct"><div class="titleS">Contact</div><div class="cap t2">Encrypted · online</div></div><span class="sp"></span>{ic("video")}{ic("calls")}{ic("more")}</div>
<div class="thread">
 <div class="day cap t3">Today</div>
 <div class="b in first">Are you coming to the Sunday lunch?</div>
 <div class="b in last">The big pot of sambar is on.<span class="tm meta">9:02</span></div>
 <div class="b out first">Yes! Leaving at twelve.</div>
 <div class="b out last react">Curd, maybe?<span class="tm meta">9:04 {state("read")}</span><span class="rx">👍 2</span></div>
 <div class="b in first last voice"><span class="pb">{'<svg width="16" height="16" viewBox="0 0 16 16"><path d="M4 2.5v11l9-5.5z" fill="currentColor"/></svg>'}</span><span class="wv">{wave}</span><div class="vm"><span class="meta">0:14 / 0:42</span><span class="spd">1.5×</span><span class="meta tx">Show text</span></div></div>
 <div class="b in first last">நாளைக்கு கொஞ்சம் சீக்கிரம் வா, சரியா?<span class="tm meta">9:12</span></div>
 <div class="b out first last quote"><div class="q"><span class="cap pc">Contact</span><span class="small ell">நாளைக்கு கொஞ்சம் சீக்கிரம் வா…</span></div>Seri, 6 mani ku varen<span class="tm meta">9:13 {state("delivered")}</span></div>
</div>
<div class="sugg"><span class="cap t3">Suggested on this phone</span><div class="srow"><span class="chip">Seri, varen</span><span class="chip">Sounds good</span><span class="chip">Can we make it 7?</span></div></div>
<div class="comp"><div class="field">{ic("plus",24,1.8)}<span class="ph">Message</span><span class="sp"></span>{ic("face",22)}{ic("camera",22)}</div><span class="micb">{ic("mic",24,2)}</span></div>{gesture()}'''

def s_call(th):
    rings="".join(f'<circle cx="180" cy="180" r="{70+i*30}" fill="none" stroke="var(--ring)" stroke-opacity="{0.5-i*0.1:.2f}" stroke-width="{2 if i==0 else 1.4}"/>' for i in range(5))
    return f'''{statusbar()}
<div class="call">
 <div class="cap t2 center callhead">Incoming voice call · Encrypted</div>
 <div class="callart"><svg width="360" height="360" viewBox="0 0 360 360">{rings}</svg><span class="cav">{sigil("Family group",120,th)}</span></div>
 <div class="center"><div class="display sm">Family group</div><div class="body t2">Guest is calling</div><div class="cap t3 mt8">via home-server.example</div></div>
 <div class="cbtns">
  <div class="cb"><span class="rb dec">{ic("endcall",30,0)}</span><span class="label">Decline</span></div>
  <div class="cb"><span class="rb msg">{ic("msg",24)}</span><span class="label">Message</span></div>
  <div class="cb"><span class="rb acc">{ic("calls",30,2)}</span><span class="label">Answer</span></div>
 </div>
</div>{gesture()}'''

def s_game(th):
    cx=cy=164; R1,R2=150,122; N=40
    svg=[]
    for i in range(N):
        a0=math.radians(i*360/N-90+1.2); a1=math.radians((i+1)*360/N-90-1.2)
        def pt(r,a): return f"{cx+r*math.cos(a):.2f} {cy+r*math.sin(a):.2f}"
        start = i%10==0
        safe = i%10==5
        fill = ["var(--p1)","var(--p2)","var(--p3)","var(--p4)"][i//10] if start else ("var(--surface3)" if safe else "var(--surface)")
        op = ' fill-opacity=".9"' if start else ''
        svg.append(f'<path d="M{pt(R1,a0)}A{R1} {R1} 0 0 1 {pt(R1,a1)}L{pt(R2,a1)}A{R2} {R2} 0 0 0 {pt(R2,a0)}Z" fill="{fill}"{op} stroke="var(--line)" stroke-width="1"/>')
        if safe:
            am=(a0+a1)/2; r=(R1+R2)/2
            svg.append(f'<path d="M{cx+r*math.cos(am):.1f} {cy+r*math.sin(am)-5:.1f}l5 5-5 5-5-5z" fill="none" stroke="var(--text3)" stroke-width="1.4"/>')
    # home lanes: spokes inward from each start
    for p in range(4):
        a=math.radians(p*90-90+4.5)
        for k in range(5):
            r=108-k*17
            svg.append(f'<circle cx="{cx+r*math.cos(a):.1f}" cy="{cy+r*math.sin(a):.1f}" r="7.2" fill="var(--surface)" stroke="var(--p{p+1})" stroke-width="2"/>')
    svg.append(f'<circle cx="{cx}" cy="{cy}" r="22" fill="var(--surface)" stroke="var(--lineStrong)" stroke-width="1.4"/>')
    svg.append(f'<circle cx="{cx}" cy="{cy}" r="5" fill="var(--text3)"/>')
    def tok(p,x,y,s=11):
        col=f"var(--p{p})"; o='stroke="var(--surface)" stroke-width="2.2"'
        if p==1: return f'<circle cx="{x}" cy="{y}" r="{s}" fill="{col}" {o}/>'
        if p==2: return f'<rect x="{x-s*.9}" y="{y-s*.9}" width="{s*1.8}" height="{s*1.8}" rx="2.5" fill="{col}" {o}/>'
        if p==3: return f'<path d="M{x} {y-s*1.05}L{x+s*1.05} {y+s*.85}H{x-s*1.05}z" fill="{col}" {o} stroke-linejoin="round"/>'
        return f'<path d="M{x} {y-s*1.15}L{x+s*1.15} {y}L{x} {y+s*1.15}L{x-s*1.15} {y}z" fill="{col}" {o} stroke-linejoin="round"/>'
    def onring(i,r=136):
        a=math.radians((i+.5)*360/N-90); return cx+r*math.cos(a), cy+r*math.sin(a)
    for p,i in [(1,3),(1,17),(2,13),(3,24),(4,36),(2,29)]:
        x,y=onring(i); svg.append(tok(p,round(x,1),round(y,1)))
    a=math.radians(-90+4.5); svg.append(tok(1,round(cx+91*math.cos(a),1),round(cy+91*math.sin(a),1),8))
    # move hint ring around a token
    x,y=onring(17); svg.append(f'<circle cx="{x:.1f}" cy="{y:.1f}" r="17" fill="none" stroke="var(--primary)" stroke-width="2" stroke-dasharray="3 4"/>')
    x2,y2=onring(22); svg.append(f'<circle cx="{x2:.1f}" cy="{y2:.1f}" r="6" fill="none" stroke="var(--primary)" stroke-width="2"/>')
    shapes={1:'<circle cx="8" cy="8" r="6" fill="var(--p1)"/>',2:'<rect x="2.5" y="2.5" width="11" height="11" rx="2" fill="var(--p2)"/>',3:'<path d="M8 1.8L14.4 13.6H1.6z" fill="var(--p3)"/>',4:'<path d="M8 1L15 8 8 15 1 8z" fill="var(--p4)"/>'}
    pl="".join(f'<div class="plr{" turn" if p==1 else ""}"><svg width="16" height="16" viewBox="0 0 16 16">{shapes[p]}</svg><span class="small">{n}</span><span class="meta t3">{s}</span></div>' for p,n,s in [(1,"You","2 home"),(2,"Contact","1 home"),(3,"Guest","0"),(4,"Host","away")])
    die='<svg width="52" height="52" viewBox="0 0 52 52"><rect x="2" y="2" width="48" height="48" rx="12" fill="var(--surface)" stroke="var(--lineStrong)" stroke-width="1.5"/>'+"".join(f'<circle cx="{x}" cy="{y}" r="4.2" fill="var(--text)"/>' for x,y in [(15,15),(37,15),(15,37),(37,37),(26,26)])+'</svg>'
    return f'''{statusbar()}
<div class="tb">{ic("back")}<div class="ct"><div class="titleS">Homeward</div><div class="cap t2">Weekend group · no timer</div></div><span class="sp"></span>{ic("chats")}{ic("more")}</div>
<div class="players">{pl}</div>
<div class="board"><svg width="328" height="328" viewBox="0 0 328 328">{"".join(svg)}</svg></div>
<div class="turn"><div class="row gap12">{die}<div><div class="titleS">You rolled 5</div><div class="small t2">Move a piece 5 spaces. The dashed ring shows the best move.</div></div></div>
<div class="row gap8 mt12"><button class="btn tonal grow">Other piece</button><button class="btn primary grow">Move here</button></div></div>
<div class="gfoot"><span class="chip">Rules</span><span class="chip">{ic("chats",16)} Chat</span><span class="sp"></span><span class="cap t3">Resign in the menu</span></div>{gesture()}'''

def s_vault(th):
    dots="".join(f'<i class="{"f" if k<3 else ""}"></i>' for k in range(6))
    keys="".join(f'<span class="key">{k}</span>' if k not in ("fp","bk") else (f'<span class="key ghost">{ic("finger",28,1.6)}</span>' if k=="fp" else f'<span class="key ghost">{ic("backspace",26,1.6)}</span>') for k in ["1","2","3","4","5","6","7","8","9","fp","0","bk"])
    return f'''{statusbar()}
<div class="tb">{ic("close")}<span class="sp"></span><span class="cap t3">Hidden from recents</span></div>
<div class="vault">
 <svg class="vrings" width="200" height="120" viewBox="0 0 200 120">{''.join(f'<path d="M{100-r} 120A{r} {r} 0 0 1 {100+r} 120" fill="none" stroke="var(--ring)" stroke-opacity="{.5-i*.12:.2f}" stroke-width="1.4"/>' for i,r in enumerate([40,62,84,104]))}<circle cx="100" cy="120" r="9" fill="var(--primary)"/></svg>
 <h2 class="headline center">Vault</h2>
 <p class="body t2 center">Enter your vault PIN</p>
 <div class="pin">{dots}</div>
 <div class="pad3">{keys}</div>
 <p class="cap t3 center">Locks again the moment you leave.<br>Forgot the PIN? The vault cannot be opened without it.</p>
</div>{gesture()}'''

SCREENS=[("01","Opening and sign-in",s_opening),("02","Join with an invitation",s_invite),("03","Permissions",s_perms),("04","Chat list",s_list),
         ("05","Conversation",s_conv),("06","Incoming call",s_call),("07","Games table",s_game),("08","Vault",s_vault)]

def vars_css(th):
    t=T[th]; return ";".join(f"--{k}:{v}" for k,v in t.items())

CSS = open("mock.css",encoding="utf-8").read()
html=['<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><title>App name - design mock-ups (not the app)</title><style>',
      "@font-face{font-family:'Anek Tamil';src:url(data:font/ttf;base64,"+font64+") format('truetype');font-weight:100 800;font-stretch:75% 125%}",
      ".t-light{"+vars_css("light")+";color-scheme:light}.t-dark{"+vars_css("dark")+";color-scheme:dark}", CSS, "</style></head><body>",
      '<header class="doc"><h1>App name: key screens</h1><p>MOCK-UPS for the Compose build. Tokens, sizes (1 px = 1 dp) and type are those of DESIGN.md. Not a working app.</p></header>']
for th in ("light","dark"):
    html.append(f'<section class="sheetrow" id="{th}">')
    for num,title,fn in SCREENS:
        html.append(f'<figure class="frame-wrap"><figcaption>Mock-up {num} · {title} · {th.title()}</figcaption><div class="phone t-{th}" id="s{num}-{th}">{fn(th)}</div></figure>')
    html.append('</section>')
html.append('<script>document.querySelectorAll(".b,.prev,.small,.body").forEach(e=>{if(/[\\u0B80-\\u0BFF]/.test(e.textContent))e.classList.add("ta")})</script></body></html>')
open(D+"mock/mockups.html","w",encoding="utf-8").write("\n".join(html))
print("ok")
