import json,sys
T={
"light":{"bg":"#F3F1EB","surface":"#FBFAF7","surface2":"#E9E6DE","surface3":"#DEDAD0","line":"#D8D4C9","lineStrong":"#86847C",
 "text":"#16171B","text2":"#464953","text3":"#5E616B","primary":"#2B3A9E","onPrimary":"#FFFFFF","primaryContainer":"#DFE3F8","onPrimaryContainer":"#1B2470",
 "bubbleOut":"#2B3A9E","onBubbleOut":"#FFFFFF","bubbleOutMeta":"#CDD2F4","bubbleIn":"#FFFFFF","onBubbleIn":"#16171B","bubbleInMeta":"#5E616B",
 "ring":"#2B3A9E","danger":"#B3261E","onDanger":"#FFFFFF","success":"#22703F","warn":"#8A5600","scrim":"#16171B",
 "p1":"#2B3A9E","p2":"#9A5B00","p3":"#22703F","p4":"#A8326A","vault":"#0D0F14"},
"dark":{"bg":"#0D0F14","surface":"#151821","surface2":"#1C202B","surface3":"#252A37","line":"#2A2F3C","lineStrong":"#717788",
 "text":"#ECEDF1","text2":"#AEB2BE","text3":"#9095A4","primary":"#AAB4FF","onPrimary":"#10164A","primaryContainer":"#242C66","onPrimaryContainer":"#DDE1FF",
 "bubbleOut":"#3443B8","onBubbleOut":"#FFFFFF","bubbleOutMeta":"#D2D7FF","bubbleIn":"#1C202B","onBubbleIn":"#ECEDF1","bubbleInMeta":"#9095A4",
 "ring":"#AAB4FF","danger":"#FF8A7A","onDanger":"#3A0A05","success":"#6FD39A","warn":"#E8B858","scrim":"#000000",
 "p1":"#AAB4FF","p2":"#F0B14A","p3":"#6FD39A","p4":"#F28DBB","vault":"#0D0F14"}}
def L(h):
  c=[int(h[i:i+2],16)/255 for i in (1,3,5)]
  c=[x/12.92 if x<=0.04045 else ((x+0.055)/1.055)**2.4 for x in c]
  return 0.2126*c[0]+0.7152*c[1]+0.0722*c[2]
def cr(a,b):
  x,y=sorted([L(a),L(b)]);return (y+0.05)/(x+0.05)
pairs=[("text","bg",4.5),("text","surface",4.5),("text2","bg",4.5),("text2","surface",4.5),("text3","bg",4.5),("text3","surface",4.5),("text3","surface2",4.5),("text","surface2",4.5),
("primary","bg",4.5),("primary","surface",4.5),("onPrimary","primary",4.5),("onPrimaryContainer","primaryContainer",4.5),
("onBubbleOut","bubbleOut",4.5),("bubbleOutMeta","bubbleOut",4.5),("onBubbleIn","bubbleIn",4.5),("bubbleInMeta","bubbleIn",4.5),
("lineStrong","bg",3),("lineStrong","surface",3),("danger","bg",4.5),("danger","surface",4.5),("onDanger","danger",4.5),("success","bg",4.5),("warn","bg",4.5),
("ring","bg",3),("p1","surface",3),("p2","surface",3),("p3","surface",3),("p4","surface",3)]
out={}
for th,t in T.items():
  out[th]=[]
  for a,b,m in pairs:
    r=cr(t[a],t[b]);out[th].append((a,b,round(r,2),m,"ok" if r>=m else "FAIL"))
    if r<m: print("FAIL",th,a,b,round(r,2))
# dark: onPrimary on primary (AAB4FF is a text colour; filled buttons use bubbleOut)
for th in T: print(th, cr(T[th]["text"],T[th]["bubbleOut"]) if 0 else "", "white on fill", round(cr("#FFFFFF",T[th]["bubbleOut"]),2))
json.dump({"tokens":T,"contrast":out},open(sys.argv[1],"w",encoding="utf-8"),indent=1)
