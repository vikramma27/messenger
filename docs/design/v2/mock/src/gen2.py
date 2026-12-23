# python gen2.py -> ../loom-mock.html (both themes); then: node shot2.mjs ../loom-mock.html ../png
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from core import *
from screens_a import *
from screens_b import *
from screens_c import *
SCREENS = [("01-welcome", s_welcome), ("02-profile", s_profile), ("03-permissions", s_perm), ("04-chats", s_chats), ("05-conversation", s_conv),
           ("06-attach", s_attach), ("07-schedule", s_sched), ("08-later", s_later), ("09-incoming-call", s_call), ("10-video-call", s_video),
           ("11-status", s_status), ("12-play", s_play), ("13-game-homeward", s_game), ("14-assistant", s_asst), ("15-vault", s_vault),
           ("16-settings", s_set), ("17-empty", s_empty)]
CLS = {"01-welcome": "s-welcome", "02-profile": "s-profile", "03-permissions": "s-perm", "04-chats": "s-chats", "05-conversation": "s-conv",
       "06-attach": "s-attach", "07-schedule": "s-sched", "08-later": "s-later", "09-incoming-call": "s-call", "10-video-call": "s-video",
       "11-status": "s-status", "12-play": "s-play", "13-game-homeward": "s-game", "14-assistant": "s-asst", "15-vault": "s-vault", "16-settings": "s-set", "17-empty": "s-empty"}
only = sys.argv[1:]  # optional filter of screen ids
css = open(os.path.join(HERE, "loom.css"), encoding="utf-8").read() + CSS_A + CSS_B + CSS_C
html = ['<!doctype html><html><head><meta charset="utf-8"><style>',
        '@font-face{font-family:Anek;src:url(data:font/ttf;base64,' + FONT64 + ') format("truetype");font-weight:100 800;font-stretch:75% 125%}', css,
        ".light{" + vars_css("light") + "}.dark{" + vars_css("dark") + "}", "</style></head><body>"]
for th in ("light", "dark"):
    html.append('<div class="row">')
    for sid, fn in SCREENS:
        if only and sid not in only: continue
        html.append(f'<div class="phone {th} {CLS[sid]}" id="{sid}-{th}">{fn(th)}</div>')
    html.append("</div>")
html.append("</body></html>")
out = os.path.join(HERE, "..", "loom-mock.html")
open(out, "w", encoding="utf-8").write("\n".join(html)); print("wrote", os.path.getsize(out))
