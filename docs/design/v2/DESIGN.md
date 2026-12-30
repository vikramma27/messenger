# Design system v2: "Loom"

Version 2, 23 December 2026. Replaces `../DESIGN.md` ("Still water") for everything visual; behaviour rules in v1 that this file does not mention (notifications text, privacy wording, backup and recovery flows, game rules) still apply. Why this direction: `DIRECTION.md`. Evidence: `../RESEARCH.md` (ids A-M).

Files: `tokens.json` (single source of colours, type, radii, strokes, motion, haptics, sounds, layout), `mock/png/*.png` (17 screens x Day/Night at 412 x 892 dp, 2x), `mock/png/sheet-light.png`, `sheet-dark.png`, `mock/loom-mock.html` and `mock/src/` (generator: `python tokens2.py; python gen2.py; node shot2.mjs ../loom-mock.html ../png; python sheet.py`), `icon/` (adaptive icon layers, notification mark, preview).

Placeholders in all samples: app name "Messenger"; people Local User (you), Contact, Contact 2, Host, Guest, Neighbour; groups Weekend circle, Family group. No personal names anywhere, no emoji as icons.

---

## 1. Principles

1. **A conversation is a thread.** Each chat owns a dye. Its thread runs down the left edge of the conversation, their messages are tied to it, knots mark what is new, and the part below NOW is dashed and holds what is scheduled.
2. **Pages are paper; moments are cloth.** Reading and writing happen on calm paper with ink type. The welcome, an incoming call, the vault and a won game are dyed cloth with a woven texture, with a paper panel rising over them for the actions.
3. **One dye at a time.** Chrome is ink and paper. The only colour on a screen is the dye of the chat (or person) in front of you, or the app's own madder on the welcome. Status colours (danger, success, warn) always come with a word or glyph.
4. **Familiar where it matters.** Their messages left, yours right; a list of chats; labelled bottom bar; text at 17 sp. The thread is added to the familiar layout, never instead of it (A6, A7, G2, L1, L2).
5. **Every effect has one cause and an off switch.** Plucks, ticks and cords answer a real event. Nothing animates in an idle chat. Each sound and haptic can be turned off separately (I1, I2).
6. **Honest words.** Say what happens: "It goes from this phone", "it cannot stop a photo of the screen" (C1, K3).
7. **Same family everywhere.** Anek Tamil for every word in both scripts; expression comes from its width axis.

## 2. Colour

### 2.1 Chrome tokens

| token | Day | Night | use |
|---|---|---|---|
| `bg` | `#F8F6F1` | `#121110` | page ground (paper) |
| `surface` | `#FFFFFF` | `#1B1A18` | cards, fields, sheets |
| `surface2` | `#EFECE5` | `#242220` | quiet buttons, wells, segmented track |
| `surface3` | `#E4E0D7` | `#2E2C29` | off toggle track |
| `line` | `#E2DED5` | `#2F2C29` | hairlines, card edges (decorative) |
| `lineStrong` | `#7C776D` | `#8A847A` | outlines that carry meaning (3:1), dashed future thread in lists |
| `text` | `#17150F` | `#F1EEE7` | primary text and icons |
| `text2` | `#55514A` | `#BAB4A9` | secondary text, times |
| `text3` | `#6B665D` | `#A29C91` | tertiary text (still AA) |
| `ink` / `onInk` | `#17150F` / `#F8F6F1` | `#F1EEE7` / `#121110` | primary buttons, selected chips, badges, FAB |
| `bubbleOut` / `onBubbleOut` | `#1E1C17` / `#F8F6F1` | `#EAE6DD` / `#17150F` | your messages |
| `bubbleOutMeta` | `#C9C4B9` | `#5A564E` | time and state inside your messages |
| `danger` / `onDanger` | `#B3261E` / `#FFFFFF` | `#FF8A7A` / `#3A0A05` | decline, delete, errors (with words) |
| `success` | `#1F6B3A` | `#7BD69C` | accept, "Allowed" |
| `warn` | `#8A5600` | `#E8B858` | temporary chats, delivery problems |
| `scrim` | `#17150F` at 42% | `#000000` at 42% | behind sheets |
| `vault` | `#0E0D0C` | `#0B0A09` | reserved for the vault's recents thumbnail |

Your messages are ink: dark on Day, light on Night. That inversion is deliberate: your words read as written in ink, theirs arrive in the chat's dye.

### 2.2 Dyes

Eight dyes, solved in OKLCH (hue, chroma fixed; lightness solved by `mock/src/tokens2.py` so each role meets its floor). Roles:

- `solid`: the thread, knots, dye text (names in groups, links in their messages), solid fills that carry text. Day: white text on it. Night: dark text on it.
- `tint`: their bubbles and dye-coloured cards (solid mixed into `bg`, 10% Day, 16% Night).
- `ground`: the conversation page (3.5% Day, 5% Night). Barely there; it makes each chat a slightly different room.
- `cloth` / `onCloth`: full-bleed moment fields (Day: the solid; Night: a deep dye under light text).

| dye | Day solid | tint | ground | Night solid | tint | ground | cloth | note C4 |
|---|---|---|---|---|---|---|---|---|
| madder (app) | `#BF3D24` | `#F2E4DC` | `#F6F0EA` | `#E1715A` | `#33201C` | `#1C1614` | `#96250E` | C4 |
| marigold | `#975D02` | `#EEE7D9` | `#F5F1E9` | `#C6832D` | `#2F2315` | `#1B1711` | `#724500` | D4 |
| moss | `#4A7619` | `#E7E9DB` | `#F2F2E9` | `#759D53` | `#22271B` | `#171813` | `#345902` | E4 |
| spruce | `#027867` | `#DFE9E3` | `#EFF2EC` | `#4DA08E` | `#1B2824` | `#151816` | `#045A4D` | G4 |
| woad | `#066FB0` | `#E0E9EA` | `#F0F1EF` | `#5197D0` | `#1C262F` | `#15181A` | `#015385` | A4 |
| indigo | `#5F5EC8` | `#E9E7ED` | `#F3F1F0` | `#8589E5` | `#242432` | `#18171B` | `#46439F` | C5 |
| plum | `#94509F` | `#EEE5E9` | `#F4F0EE` | `#B87CC1` | `#2D222C` | `#1A1619` | `#73377C` | D5 |
| rose | `#B73E69` | `#F2E4E3` | `#F6F0EC` | `#DA7090` | `#322024` | `#1C1616` | `#90264E` | E5 |

Day cloth = Day solid; Day `onSolid` = `onCloth` = `#FFFFFF`; Night `onSolid` = `#121110`, Night `onCloth` = `#F1EEE7`.

**Who gets which dye.**
- A person picks a dye at sign-up (with their mark). In a 1:1 chat the chat's dye is the other person's dye. Either person may override it on their own phone (Chat info > Colour); the override is local and never sent (H1).
- A group's dye is chosen at creation (default: the creator's). Inside a group each sender's name and their knot on the thread use the sender's own dye; the thread itself uses the group dye.
- Players in games: p1 indigo + circle, p2 marigold + square, p3 moss + triangle, p4 rose + diamond (shape always with colour, D1).
- If two people in a group share a dye, the second one's knot gets a 2 dp `bg` inner ring so the knots differ by shape as well.

### 2.3 Measured contrast

All 178 pairs pass (script: `mock/src/tokens2.py`; full table in Appendix A). Lowest values per role across the eight dyes:

| pair | Day min | Night min | floor |
|---|---|---|---|
| dye solid on `bg` (text, thread) | 4.96 | 6.00 | 4.5 |
| dye solid on its `ground` | 4.74 | 5.68 | 4.5 |
| `onSolid` on solid | 5.35 | 6.00 | 4.5 |
| `text` on tint (their bubble) | 14.69 | 13.16 | 4.5 |
| `text2` on tint | 6.35 | 7.40 | 4.5 |
| `text2` on ground | 6.96 | 8.65 | 4.5 |
| `bubbleOut` against ground | 15.02 | 14.32 | 3.0 |
| `onCloth` on cloth | 5.35 | 7.03 | 4.5 |

Chrome: `text`/`bg` 16.9 (Day) and 16.3 (Night); `text3` on `surface2` passes in both; `bubbleOutMeta` on `bubbleOut` passes; `lineStrong` on `bg` and `surface` is 3:1 or more. Exact figures in Appendix A.

The cloth texture (Section 9) only darkens (shade clamped to 0.82-1.00), so text on cloth never falls below the measured value.

### 2.4 Compose

`LoomColors` (data class, `staticCompositionLocalOf`) holds the chrome tokens; `Dye` (data class: solid, onSolid, tint, ground, cloth, onCloth, pitch) and `Dyes` (eight, keyed by enum `DyeName`) come from the same JSON at build time (`scripts/tokens.py` writes `ui/Tokens.kt` from `tokens.json`). `LocalDye` is provided per conversation, row and call so every component reads "the dye in front of me". Material 3 `ColorScheme` is filled from chrome tokens only (primary = ink) so stock components never introduce another colour.

## 3. Typography

One family: **Anek Tamil** variable (`AnekTamil[wdth,wght].ttf`, OFL, 900 KB, wght 100-800, wdth 75-125, Tamil + Latin + tabular figures, E1-E3, E7). Total font budget used: 0.9 MB of 1.2 MB.

| style | sp / line | wght | wdth | tracking | use |
|---|---|---|---|---|---|
| `display` | 40 / 44 (welcome 50/52, call 52/56) | 620-640 | 122-125 | -0.5 to -1.2 | app name on welcome, caller name |
| `headline` | 28 / 34 (tab titles 30/34) | 600 | 112-118 | -0.25 | page titles, "Make your mark" |
| `title` | 21 / 27 | 600 | 104-112 | 0 | conversation name, cards |
| `titleS` | 17 / 23 | 600 | 100 | 0 | row names, list titles |
| `body` | 17 / 25 (Tamil 17 / 28) | 420 | 100 | 0 | messages, paragraphs |
| `bodyS` | 15 / 21 (Tamil 15 / 24) | 420 | 100 | 0 | previews, secondary lines |
| `label` | 15 / 20 | 560 | 100 | 0.1 | buttons, chips |
| `caption` | 14 / 19 | 460 | 100 | 0.1 | helper text (floor for anything to read) |
| `micro` | 12 / 16 | 520 | 96 | 0.2, `tnum` | times inside bubbles, bar labels are 13 |
| `numeral` | 56 / 56 (reel 84/84) | 300 | 125 | -1, `tnum` | schedule time, call duration, event day |

Rules:
- **Width clamp for large text:** if `fontScale >= 1.3`, every `wdth` above 100 becomes 100 and `numeral` becomes 110; `display` loses 6 sp before scaling (L3). Android 14's non-linear scaling does the rest.
- Tamil runs get the Tamil line heights automatically: `TextStyle.lineHeight` is chosen per paragraph by script detection (first strong character U+0B80-U+0BFF).
- `elegantTextHeight` stays true on Android 15 (E6).
- Times, counts, durations: `fontFeatureSettings = "tnum"`.
- Compose: `Font(R.font.anek_tamil, variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.width(d)))` per style; variable font axes need API 26+, so all supported versions get them.

## 4. Space, shape, stroke

**Spacing** (dp): 2, 4, 8, 12, 16, 20, 24, 32, 40, 56. Page side margin 20 (lists), 24 (onboarding), 16 (cards).

**Radii** (dp): tie corner 6, bubble 20, card 24, sheet top 32, field 16, chip 12, button 18, FAB 20, keys and avatars full.

**Touch targets:** 48 dp minimum everywhere; 56 dp with Settings > Accessibility > Larger touch targets.

### 4.1 Thread and ties (conversation)

- Thread x = 10 dp from the start edge, width 4 dp, colour dye `solid`, drawn as a cord (4.3). It starts under the top bar and ends at the NOW line; below NOW it continues dashed (2.4 dp, dash 3 gap 6, round caps) to the composer.
- Their first message in a group gets a **tie**: a 16 x 2.5 dp line from the thread to the bubble's top-start corner at y = bubble top + 14 dp, and a **knot** (12 dp circle, dye solid, with a 2.5 dp ring in `ground`) on the thread at the same y. Bubble start margin 32 dp.
- The tied corner of their first bubble has radius 6; all others 20. Your bubbles: end margin 14 dp, top-end radius 6 on the first of a group, no tie (your words are ink, they need no thread).
- Groups: each sender's first message ties with that sender's dye knot; their name is set above the bubble in `label` in their dye solid.
- NOW line: 34 dp tall; hairline `lineStrong` 1 dp from the thread to 14 dp from the end; a NOW knot on the thread (16 dp circle, ground fill, 2.5 dp dye ring, 6 dp dye centre); centred label "NOW · 22:41" (`micro` 12.5, 650, tracking 0.4) on a `ground` pad. It is shown only when at least one scheduled message exists in this chat.
- Scheduled bubble: transparent, 1.6 dp dashed `lineStrong` border (dash 6 gap 4), text `text`, top-end radius 6; above it, aligned end, "Sends Sun 27 Dec, 12:15" with a clock glyph (`micro` 12.5/650, `text2`). On the dashed thread at its row: a 16 dp clock knot (ground fill, dye ring, hands in dye).

### 4.2 Shapes in Compose

- Bubbles: `RoundedCornerShape(topStart = if (tiedIn) 6.dp else 20.dp, topEnd = if (firstOut) 6.dp else 20.dp, bottomEnd = 20.dp, bottomStart = 20.dp)`.
- Photos in a bubble: the same corners; two photos side by side get inner corners of 4 dp and a 4 dp gap.
- Avatar: circle. Status ring: 2.6 dp dye (new) or 1.2 dp `lineStrong` (seen), 5 dp outside the avatar.

### 4.3 Cord (the twisted thread used at moment scale)

Drawn with Canvas `drawPath` in three passes, `w` = cord width:
1. Shadow: same path translated (0.35w, 0.6w), black at 16% alpha, width 1.1w, round caps (no blur below Android 12; on 12+ a `RenderEffect` blur of 2.2 dp on the shadow layer only for welcome and call).
2. Body: dye (or cream `#F8F6F1`, or near-black `#17150F` on cloth), width w, round caps and joins.
3. Ply: same path, width 0.8w, `PathEffect.dashPathEffect(floatArrayOf(0.16w, 0.46w))`, butt caps, colour black 12% on light cords / white 22% on dark cords. This reads as the twist of two plies.
Rows and conversations use w = 3.5-4 dp; moments use 6-12 dp.

### 4.4 The knot (mark, welcome, icon)

An overhand knot in a running thread: the trefoil
`P(t) = (sin t + 2 sin 2t, -(cos t - 2 cos 2t))`, t from pi to 3 pi (it starts and ends at its lowest lobe tip (0, 3)), scaled by `s` and centred at (cx, cy), with a straight tail of length `tail * s` leaving each end horizontally at y = cy + 3s (one to each side). Sample 360 points on the trefoil and 20 on each tail.
Crossings (there are three): find segment intersections; walking the path, alternate over/under; for each under pass remove the points within 1.25w of the crossing point so a real gap shows the ground (no redrawn segments, so no seams). Draw each remaining run as a cord.
Sizes: welcome s = 36 dp, cord 12 dp, centre (206, 236); icon s = 7.2 dp in the 108 dp canvas, centre (54, 51), cord 6 dp, no ply; avatar badge s = 4 dp, cord 2.4 dp.

### 4.5 Vault knot (closed)

The same trefoil, closed (t from 0 to 2 pi), s = size / 7.2, centre (c, c + 0.3s), split into six equal arcs of 60 degrees. The full curve is drawn first as a 2 dp dotted guide (`lineStrong`, dash 2 gap 6). Each PIN digit draws one arc as a 7 dp madder cord over a 15 dp `bg` halo (the halo makes the crossing gaps), and a 7 dp madder bead marks the end.

### 4.6 Bottom bar sag

Bar width W, destinations at x_i = W (2i + 1) / 8. Top edge path (y in dp from the bar top):
`M0 1 H(x-58) C(x-30) 1 (x-26) 9 x 9 C(x+26) 9 (x+30) 1 (x+58) 1 HW`, stroke 1.5 dp `ink`, plus a 3.5 dp radius `ink` bead at (x, 9.5). x is the active destination's centre and animates (Section 7).

### 4.7 Pluck displacement

For a thread from A to B (length L, unit normal n), a point at fraction u in 0..1 is offset by
`d(u, t) = A0 * e^(-k t) * sin(pi u) * sin(2 pi f t) * sin(2 pi m u + phi)`
with A0 = 6 dp (rows 4.5 dp), k = 7.0 /s, f = 7.5 Hz, m = 1.5 waves (rows 1.0), phi = 0, t in seconds, stop at t = 0.62 s (amplitude below 0.1 dp). 48 segments per thread. Tokens: `motion.pluck`.

### 4.8 Voice note string

A 140 dp line whose amplitude follows the recorded loudness: y(x) = h/2 + (h/2 - 2) * e(x) * sin(2 pi 22 x / w), with e(x) the RMS envelope in 60 buckets (0.25-1.0). Played part: 1.8 dp at full `onBubbleOut` (or `text` in their bubble); rest 1.5 dp at 38%; a 5 dp bead at the play head. While playing, the part around the head plucks (4.7 with A0 = 2 dp) once per second of audio, not continuously.

## 5. Components

### 5.1 Bottom bar (never moves, never changes size)

Height 80 dp above the system gesture area, full width, `bg`. Five destinations: **Chats, Status, Calls, Play, Assistant** (Status goes when it is switched off). Icon 24 dp at y = 22 dp, label 13 sp (500; active 680) 5 dp under it. Active: icon stroke 2.1 dp and `text`; others 1.7 dp and `text2`. Unread badge: 19 dp ink pill with count (`onInk`, 11.5 sp 650 `tnum`), 2 dp `bg` border, offset (+15, -7) from the icon's top-start. Play has a 9 dp madder dot when it is your turn. The bar is drawn behind lists (they pad their bottom by 80 dp + gesture inset). Labels scale with font size but are capped at 17 dp so the bar height never changes; TalkBack reads the full label and badge ("Chats, 3 unread").
Rail form on tablets: Section 10.

### 5.2 Top bars

64 dp. Tab pages: title in `headline` 30 sp wdth 118 at 20 dp start, actions as 48 dp icon buttons. Pushed pages: back button 48 dp at 4 dp start, title `headline` or (conversation) avatar 40 dp + name `title` wdth 112 + one status line `caption` `text2` ("Here now · encrypted", "typing", "last here 21:05"). Conversation actions: video, voice, overflow. On scroll the conversation name narrows from wdth 112 to 100 over the first 48 dp of scroll (no size change).

### 5.3 Status strip ("hangings")

At the top of Chats, 118 dp tall, horizontally scrollable. A 1.2 dp `lineStrong` rail runs across the top. Each person hangs from it on a vertical thread of length 14-34 dp (their own value, from a hash of their key, so the strip has a hand-hung rhythm), then a 50 dp avatar inside a ring (new: 2.6 dp dye thread and ring; seen: 1.2 dp `lineStrong`), then the name (12.5 sp, 540; new 640 `text`). Pitch 66 dp. The first item is "You": dashed 50 dp circle with a plus. When someone posts, their thread plucks once if the strip is visible. Tapping opens the status viewer.

### 5.4 Filter chips

36 dp, radius 12, `surface` with 1.2 dp `line` border, `label` 15/540; count in `tnum` at 75% opacity. Selected: ink fill, `onInk` text. Chips: All, Unread n, Groups, Later n (scheduled; only when n > 0), then the user's folders. Gap 8 dp, start 20 dp.

### 5.5 Chat row

78 dp (grows with font scale), avatar 52 dp at 32 dp start, 14 dp gap, name `titleS` 17/620, time 12 sp `text2` (unread: `text` 680), preview `bodyS` 15 `text2` with a leading 16 dp glyph for voice, photo, event, location, game. End slot: unread pill (24 dp, ink), mute bell, or a clock + count for scheduled.
**Thread column:** only rows with unread messages (or a live location or your turn) show their thread: a 3.5 dp cord in the chat's dye at x = 22 dp, full row height, with up to three 9 dp knots (dye, 2 dp `bg` ring) spaced 13 dp from y = 26 dp. Read rows show no thread: the list is calm and the unread ones stand out by colour and position (A8).
On a new message the row moves to the top (spring `springSettle`) and its thread plucks (4.7, rows). States: pressed (surface2 fill), selected (multi-select: 2 dp ink outline on the avatar plus a check), archived row "Archived (n)" 44 dp.

### 5.6 FAB

60 dp, radius 20, ink, pen icon 26 dp, 18 dp from the end, 16 dp above the bar; shadow 0/6/18 at 18%. Opens a sheet: New chat, New group, Temporary chat, Show my invitation, Scan an invitation.

### 5.7 Bubbles and message content

- Their bubble: `tint` of the chat dye, `text`, padding 10/14/8; meta (time) floats end, `micro`, colour `text2`.
- Your bubble: `bubbleOut`, `onBubbleOut`, meta `bubbleOutMeta` plus a state glyph (14 dp): sent = open ring, delivered = ring with centre dot, read = filled knot (a closed lobe). Failed: `danger` "Not sent · Retry" under the bubble.
- Max width 300 dp (phone); 480 dp in a detail pane.
- Grouping: messages from the same sender within 3 minutes stack with 3 dp gaps; a new group adds 12 dp and (theirs) a tie.
- Reply: a quote block inside the bubble: radius 12, padding 7/10/7/12, 3 dp start bar in the quoted sender's dye, sender `label` 13/650 in that dye, text 14/19 at 85%. Swipe right on a bubble to reply (with a 48 dp threshold and a haptic tick; can be turned off, A5).
- Photo: 1 photo up to 300 x 360 dp; 2 side by side (each 138 x 150); 3-4 as a 2 x 2 grid; 5+ shows 4 with "+n". HD photos show "HD" in a 22 dp chip bottom-start. View-once: a 64 dp card with a dashed circle glyph and "Photo · opens once", then "Opened" after viewing; never a thumbnail (K3).
- Voice: 40 dp play button (`onBubbleOut` circle with `bubbleOut` triangle in your bubble; dye solid circle in theirs), the string (4.8), duration `micro`, then meta. Speed 1x/1.5x/2x chip appears while playing.
- Location: card 286 dp wide, radius 24 (tied corner 6), a 112 dp map then a 10/14/12 footer: "Live location" `titleS` and "Contact is sharing · 15 min left" `caption`. The route of a live share is drawn as the sharer's dye thread ending in a 7 dp knot with a 15 dp 18% halo. The map style uses chrome tokens (land `surface2`, roads `surface`, water woad tint, parks moss tint).
- Event: card with a 58 x 66 dp date block (dye solid, `onSolid`; weekday 11/700 tracking 0.8, day 30/600 wdth 118 `tnum`), title `titleS`, time and place `bodyS`, who is going `caption`, chips Going / Maybe / (overflow) Not going.
- Poll: title, options as 48 dp rows with a fill bar in dye tint and a count; your choice gets a 2.5 dp ink start bar.
- List: checklist rows 48 dp with 22 dp rounded checkboxes; shared and editable by both.
- Contact card: avatar 40, name, "Add" chip. Document: 40 dp file glyph, name (2 lines), size and type.
- Sticker: up to 160 dp, no bubble. Drawing: shown in a bubble-sized card on `surface`.
- Game invitation: card with the game emblem (Play tab art), "Homeward · 4 seats · 2 taken", buttons Join / Watch.
- Typing: three 6 dp dots in `text3` in a 44 x 30 dp tint bubble, phased fade only while the other person types.
- Day divider: centred `micro` 12.5/600 tracking 0.4 `text2` ("TODAY", "SAT 26 DEC").

### 5.8 Composer

72 dp above the gesture area, `ground`. Attach button 44 dp (plus, 26 dp), field 52 dp radius 26 (`surface`, 1 dp `line`), placeholder "Message" `body` `text2`, sticker and camera icons 22 dp inside the end; a round ink cloth of 44 dp at the end (48 x 52 dp to touch, its middle on the line of the attach button and the emoji): microphone when empty, needle and thread when there is text. The row has one rhythm: the plus is drawn 16 dp from the edge, 9 dp lie between it and the field, and 9 dp between the field and the cloth of the key. In the field the emoji and the camera (or the clock, in the same place) are drawn 10 dp apart, the last one 10 dp from the edge. **Needle and thread** (`ui/SendSign.kt`) is the one sign for sending everywhere. The needle lies level, its tip toward the way out, the thread of the chat goes through its eye (on the cloth in the dye of the other time of day, because the cloth is dark by day). Twelve stitches run around the rim, faint at rest; one is sewn for each word. The thread breathes for three seconds after the last letter and then lies still, without a frame. Pressed, the needle draws back, the thread tightens and the cloth gives way by 7%. Sent, the needle shoots out to the right within 230 ms, the thread straight behind it; the words rise on that thread, their lower edge is sewn on the way (`Flight` in `ui/ChatFilm.kt`), and the needle comes in again from the left, threaded anew, 900 ms after the touch; if nothing is left to send, the microphone then takes its place. Nothing waits for it. Held, it is the hand of a clock that goes round once past twelve hours, then Send later opens. With reduced motion there are still pictures of the same things. The earlier sign, a leaning weaver's shuttle of 52 dp, was too large and was not understood. **Long-press send (or drag the send button down by 24 dp)** opens Send later (5.11). Hold the microphone to record; slide up to lock; slide left to cancel.

### 5.9 Sheets

Top radius 32, `surface` (one step above `bg` so it separates from the scrim in Night), handle = an 80 x 28 dp thread with a sag and a bead (`lineStrong`), scrim 42%. Drag to dismiss; back closes.

### 5.10 Attach sheet

Top at 226 dp on a 892 dp screen (peek), expandable to full height. Header "Recent" `title` + "All photos" link. A strip of recent photos 112 x 140 dp, radius 18, 8 dp gap, selection circle 26 dp (white 2 dp ring; selected = ink fill with the order number). Options row: chip **HD** (toggle, remembered per chat, default from Settings, K2), chip **View once**, then "Send n" ink button 44 dp. A caption explains both honestly. Below, **three strings of beads**: each row is a 2 dp `lineStrong` cord at y = 28 dp with four 64 dp circular beads threaded on it (`bg` fill, 1.5 dp `lineStrong` outline, 26 dp icon), label 14 sp under each:
Row 1: Gallery, Camera, Document, Location. Row 2: Contact, Audio, Poll, Event. Row 3: Sticker, Drawing, List, Game.
Tapping a bead plucks its string (4.7, A0 = 2 dp) as it opens the next step.

### 5.11 Send later sheet

Opens over the conversation with the typed text kept in the composer. Header "Send later" `headline` + close. Quick chips: In 1 hour, Tomorrow 08:00, Sat 09:00 (next weekend morning), Other. A day strip of 6 pills (58 dp tall, `surface`; selected ink) from today. The chosen time in `numeral` 84 sp, the day above it (`caption` 600 tracking 0.4, "THURSDAY 24 DECEMBER"), and "Drag the thread, or type a time." **The reel:** a vertical 200 dp ruler at the end: a 2 dp ink thread, tick marks every 15 min (hour ticks 18 dp `text` with 13 sp hour labels, quarter ticks 10 dp `lineStrong`), and a 24 dp knot handle; dragging moves 15 minutes per 15 dp with a detent haptic, flinging scrolls days. Tapping the numeral opens the keyboard time entry. A note card: "It goes from this phone. If the phone is off at 08:00, it goes as soon as it is back on." Primary: "Send tomorrow at 08:00" (clock glyph). Limits: 10 minutes to 30 days ahead (J1 has 14 days; 30 is ours).

### 5.12 Sends later page

Settings > Scheduled messages, the "Later" chip, and the clock in a chat row all open it. Title "Scheduled messages", as every way to it says, line "2 waiting. They go from this phone; if it is off at the time, they go as soon as it is back on." A dashed ink thread at x = 22 dp runs down the page; day headings (`caption` 650 tracking 0.5) at 44 dp; each item is a card (radius 22) tied to the thread with a dashed tie and an 8 dp hollow knot: avatar 36, name, time, the message in a dashed bubble, and actions Send now, Change time, overflow (Edit, Delete). Empty: "Nothing waiting. Long-press send in any chat to choose a time." The last line reads "NOTHING AFTER THIS".

### 5.13 Buttons, fields, toggles

- Primary: 56 dp, radius 18, ink, `label` 17/620 wdth 104. Outline: 1.5 dp `lineStrong`. Quiet: `surface2`. Pressed: 8% `text` overlay and scale 0.98 (spring `springSettle`). Disabled: see 5.17.
- Field: 60 dp, radius 16, `surface`, 1.2 dp `line`; focused 2 dp ink; label above (13/560 `text2`); error: 2 dp `danger` border and the message under it with an icon.
- Toggle: 52 x 32 dp; off track `surface3`, thumb `lineStrong`; on track ink, thumb `onInk`.

### 5.14 Call controls

- Incoming: Decline 76 dp `danger` circle, Accept 76 dp `success` circle, Message 56 dp `surface` in between, labels under. Also a knot on the cords can be slid left (decline) or right (accept); buttons always work, TalkBack offers both as actions.
- In call (video): a floating bar 88 dp, radius 34, `surface`, 16 dp from the sides and 44 dp from the bottom; 56 dp buttons (mic, camera, flip, speaker) on `surface2` (active = ink) and End as a 76 x 56 dp `danger` pill. Self view 112 x 156 dp, radius 22, 2 dp white edge, draggable to any corner (spring `springTie`). The braid (Section 7, moment 6) sits under the name.

### 5.15 Keypad (vault)

3 x 4 grid of 76 dp circles (`surface`, 1 dp `line`), digits 30 sp wdth 112 `tnum`; bottom row: fingerprint (if enrolled) and backspace as borderless keys. Row gap 14 dp. Six PIN dots (12 dp) under the title.

### 5.16 Settings row

62 dp min, 24 dp icon at 20 dp start, title `titleS` 560, value `caption`-sized 14 sp `text2`, chevron. The profile card (radius 26) shows the mark 64 dp, name, "@handle · Madder thread", edit. Theme is a segmented control (Day, Night, Device).

### 5.17 States

- Offline: a 32 dp bar under the top bar, `surface2`, "Waiting for the network. Messages will go when it is back." Unsent bubbles show "Waiting" with an open-ring glyph.
- Loading older messages: a 2 dp dye thread drawn upward from the top message (indeterminate grow, max 1.5 s), never a spinner in a conversation.
- Error toasts: snackbar 56 dp, radius 16, ink, with one action.
- Empty states: the loose cord runs in from the edge and becomes what belongs on this page (`Bare`: photo frames, a telephone cord, a star, a bell, a clock, knots of a list, a lock, a braid), then a headline, one line, and the action. It never leaves its own page. The chat list keeps the plain loop (Section 6.17).
- Not possible yet: a filled button becomes `surface2` with `text3` words, a row keeps its place with `text3` words. Nothing is made pale with transparency.
- A title, a name in the bar, a button on a board: the letters get smaller before a word is cut (`Whole`).

## 6. Screens (phone, 412 x 892 dp reference; checked down to 360 dp width in layout rules)

Vertical stack on every tab: status bar (system), top bar 64, content, bottom bar 80, gesture area. Pushed pages have no bottom bar.

1. **Welcome (O1, mock 01).** Cloth (madder) from the top to 520 dp with the cloth shader (Section 9) and the knot (4.4) drawn as a cream cord whose tails run off both edges. The step thread (three knots, 40/206/372 dp) sits on the cloth under the status bar, in `onCloth`. A paper panel (radius 32) rises from 446 dp: "Messenger" `display` 50/52 wdth 125; one line `body` `text2` "Conversations tied only to the people in them. No phone number, no email, nothing to sign up for."; **Begin** (ink); **I have an invitation** (outline); two underlined links "Restore from a backup" and "Link to my other phone"; a hairline and the caption "Your account is made on this phone and stays on it." Begin is the sign-in: the identity is created locally. An invitation link opened from outside the app lands here with the invitation already read and goes to step 2 with "Contact invited you" above the headline.
2. **Make your mark (O2, mock 02).** Step thread with knot 2 active. "Make your mark" `headline`, "Draw anything. It is your picture until you choose a photo." A 236 dp drawing pad (radius 28, `surface`, dot grid every 22 dp at 50% `lineStrong`) where the finger draws a 9 dp stroke in the chosen dye; a 52 dp live preview of the avatar top-end; chips Use a photo, Take one, Clear. Eight dye swatches (38 dp, selected with a 3 dp `bg` gap and 2 dp dye ring), the dye's name ("Thread colour: Madder"). Fields: Your name (required, 1-40 characters), Handle (optional, "@", letters, digits and dots; shown on invitations; uniqueness is not checked because there is no server; the identity key is what is unique). Continue (always enabled once a name exists; with no drawing, a stroke is generated from the identity key).
3. **Let it reach you (O3, mock 03).** Every permission the app can use, each with its reason (B10-B12): NOW: Notifications (Android 13+ dialog; below 13 shows "Allowed"), Calls on the lock screen (full-screen intent; Android 14+ opens the system page when not granted, B13), Reliable delivery (battery optimisation exemption, B14). WHEN YOU FIRST NEED THEM, marked "Later": Microphone, Camera, Location; Photos and contacts are not on this page: each is asked for in its own place, when the gallery or the address book is opened for the first time, and Android's own window stays for whoever says no. The rows hang on a thread: tied knot = allowed, open knot = waiting, small knot = later. **Start** always works. Nearby devices (linking a second phone) is asked in context at Settings > Devices.
4. **Chats (mock 04).** Top bar "Messenger" + search + your mark (opens Settings and the You sheet). Hangings, chips, rows, FAB, bottom bar. Pinned chats first, then by last activity.
5. **Conversation (mock 05).** Section 4.1 and 5.7. The page is the chat's `ground`. Content from the bottom. Pinned strip (44 dp) under the top bar if any. Search in chat from the overflow. Long-press a message: a reaction rail (six reactions drawn as small glyphs plus "more") above, and an action sheet: Reply, Copy, Forward, Pin, Edit (yours, 24 hours), Delete, Info.
6. **Attach (mock 06).** Section 5.10.
7. **Send later (mock 07).** Section 5.11.
8. **Sends later (mock 08).** Section 5.12.
9. **Incoming call (mock 09).** Cloth in the caller's dye to 660 dp. "VOICE CALL" (`label`, tracking 0.8), the name `display` 52/56 wdth 125, "Encrypted · Messenger" `body` at 92%, all in `onCloth`, centred from 70 dp. Two cords rise from the bottom corners (yours near-black, theirs cream, 6 dp) and meet at the caller's 140 dp avatar (centre 206, 320) inside a 4 dp cream ring with two faint rings (92 and 114 dp radius). Paper panel from 620 dp with the controls (5.14) and "Or slide the knot left or right". Over the lock screen the same layout; Message asks to unlock.
10. **Video call (mock 10).** Remote video full bleed, top scrim (black 55% to 0 over 200 dp), back, name `title` wdth 112, "12:04 · Encrypted", participants button; the braid under the name; self view; control bar. Tap hides the bar and scrim (fade 200 ms); they return on tap or after an event.
11. **Status viewer (mock 11).** Full-bleed media, top 22% and bottom 38% scrims. Progress: one 2.4 dp white thread per item (88 dp each, 8 dp gaps); the current one fills with a 4 dp bead at its head. Poster mark 40 dp, name, "2 hours ago", overflow, close. Caption `title` in white 24 dp from the sides, 120 dp from the bottom. Reply field (56 dp, `surface`, "Reply to Host") and a send button; no reaction bar next to it (A10). Swipe sideways between people, down to close; hold to pause.
12. **Play (mock 12).** "Play" title. YOUR TURN: one card per game (radius 26, the chat's dye tint): game name `title`, "Weekend circle · 4 players", your shape + "Your turn since 21:12", Play button; the game's emblem at the end (Homeward: the loop of thread with 20 knots and four lanes). WAITING FOR OTHERS: rows. START A GAME IN A CHAT: a tile for each game with emblems and "2 to 4" lines. Starting asks which chat and posts an invitation card there.
13. **Homeward table.** Top bar: back, "Homeward", overflow. The faces of the players, or their films in a call, with "2 home" under each name; whoever has the turn is framed. The board is square and takes the whole width: in each corner a yard of cloth in the player's dye with a stitched border and four places, between them the path of three lanes in the shape of a cross, the gate cells filled with the dye and an arrow, the home lanes tinted, four stars where nobody can be caught, and in the middle four triangles that point home. Pieces: a disc, a square, a triangle and a diamond, one shape for each player, never colour alone. Below: the die and whose turn it is, the stitches for rolls that moved nothing, and one button, "Roll" or "Move here". The round board of the first drawings was given up; it is not to come back in any picture.
14. **Assistant (mock 14).** Title "Assistant", line "Runs on this phone. It reads your chats here and sends nothing anywhere." Your question in an ink bubble at the end; the answer as plain `body` text (no bubble) hung from a dotted thread with a needle glyph (the Assistant icon), key facts in 600 weight, a source chip "From 14 messages in Weekend circle" (dye dot) that jumps to them; a draft card "DRAFT REPLY TO WEEKEND CIRCLE" with Edit, Send later and Send. Suggestions as chips above the field "Ask about your chats" (voice button at the end). Bottom bar visible.
15. **Vault (mock 15).** Close at the top start, "Hidden from recent apps" at the top end, the vault knot (4.5) 210 dp, "Vault" `headline`, "Tie the knot with your PIN", six dots, keypad, and "Locks again the moment you leave. Without the PIN it cannot be opened." Inside the vault is unchanged from v1 (`../DESIGN.md` 8.9) except colours and type.
16. **Settings (mock 16).** Profile card, theme segment, rows: Text size, Chats and colours, Notifications and sounds, Privacy, Scheduled messages, Vault, Backup and recovery key, Accessibility, Devices, Storage, Assistant, About.
17. **Empty Chats (mock 17).** A madder cord drops from the left edge under the top bar and curls into a loose loop (no knot yet); "No threads yet"; "A chat starts when one of you shares an invitation: a link, a code to scan, or a code to read aloud."; Invite someone (ink) and Scan an invitation (outline). Calls empty: "No calls yet" with two short cords. Play empty: the three tiles only.

Other screens follow the same parts: Search (full page over Chats, results grouped Chats / Messages / Media, matched text in 650 weight), Chat info (avatar 96, name, handle, the chat's colour swatch row, Media/Links/Files, Collections, disappearing messages, mute, safety code, block, delete), Calls tab (rows 72 dp with direction glyph and "Missed" in `danger` word), group conversation (sender names in their dyes), status composer (text status on the poster's cloth with the cloth shader).

## 7. Motion

Tokens (`tokens.json` `motion`): `springTie` (damping 0.62, stiffness 520) for things that hang and swing; `springSettle` (0.85, 380) for rows, bars, presses; `springSag` (0.48, 300) for the bottom bar bead; `springPage` (1.0, 420) for page and sheet travel; fades 120 / 200 ms; enter 280 ms, exit 180 ms (emphasised decelerate / accelerate easing).

General: page push = shared-axis X (40 dp slide + fade, `springPage`); sheets rise with `springPage`; nothing moves in an idle chat; typing dots run only while someone types; status rings never pulse.

### Signature moments (specified exactly)

**1. The knot is tied (welcome, first launch only).** 0 ms: cloth visible, paper panel below the screen. 0-900 ms: the knot path is trimmed in from the left tail to the right tail (`PathMeasure.getSegment`, easing emphasised decelerate), the cord's ply dash advancing with it, so it looks pulled through. 600-1080 ms: the paper panel rises 120 dp with `springPage` and fades in. At 900 ms one pluck (4.7, A0 6 dp) runs along the right tail with the madder C4 pluck and a LOW_TICK. Afterwards, touching the cloth near a tail plucks it (rate-limited to once per 400 ms) for 10 s, then the screen is still. Reduced motion: the finished knot and panel are shown at once; no pluck.

**2. Make your mark.** While drawing: the stroke follows the finger with no smoothing lag (raw points, Catmull-Rom rendered), the pad gives a LOW_TICK every 24 dp of length (max 12 per stroke). On finger up: the stroke "dries" in 360 ms: width animates from the pen's 9 dp to a cord, and the ply dash fades in; the preview avatar updates with a 1.0 -> 1.06 -> 1.0 scale (`springTie`). Changing dye recolours the stroke with a 200 ms crossfade. Reduced motion: no width animation, instant recolour. The stroke is stored as up to 64 points (normalised 0-100) and rendered by the same code wherever the avatar appears; with no stroke drawn, one is generated from the identity key so no one is a letter in a circle.

**3. The pluck (a message arrives).** In the open conversation: the new bubble swings in from its tie (rotation -6 degrees -> 0 about the tie point with `springTie`, plus a 120 ms fade), the knot appears (scale 0 -> 1, `springTie`), and the thread plucks around the knot (4.7) with the chat's pitch at -24 dB and a LOW_TICK (0.4). In the chat list: the row slides to the top (`springSettle`), its thread appears and plucks (rows), and the badge counts up. Several arrivals within 600 ms make one pluck. Never for chats you are not looking at except the row pluck when the list is on screen; no sound or haptic in the list. Reduced motion: the bubble and knot fade in 120 ms; the row moves without overshoot; no pluck.

**4. The thread carries over (opening a chat).** The tapped row's thread (or, for a read row, a thread grown from the avatar's edge) is a shared element: over 320 ms (`springPage`) it moves from x = 22 dp in the row to x = 10 dp in the conversation and stretches from the row's height to the full page; the conversation ground fades in from `bg` (200 ms); bubbles fade up 8 dp in 3 staggered groups (40 ms apart). Back reverses it into the row. On send, the NOW knot (if shown) slides down by the new bubble's height with `springSettle`, so the thread visibly grows. Reduced motion: crossfade 200 ms.

**5. The future of the thread (send later).** Long-press or pull the send button down: the button's knot drops 24 dp along a short dashed thread (springTie) and the Send later sheet rises; the reel's knot follows the finger with LOW_TICK detents every 15 minutes. On confirm: the sheet drops, the message appears as a dashed bubble below NOW and its clock knot ties onto the dashed thread (scale with `springTie`), with the two-note "scheduled" pluck and the TICK + QUICK_RISE haptic. When the time comes (app open): the dashed border draws solid clockwise (400 ms), the bubble fills with ink (200 ms), the NOW line slides below it, and the normal send tick plays. Reduced motion: instant states, sound and haptic kept.

**6. Two cords (a call).** Ringing: the cords tremble with a standing wave (4.7 with A0 3 dp, f 3 Hz, no decay) synchronised to the ringtone's notes, and the cloth shader ripples from the avatar (`uRipple` 0.6, phase advancing 2.4 rad/s) only while ringing; ringing stops after 45 s. Accept: in 500 ms the two cords twist around each other into a braid (each cord's x interpolates to a helix x = c + a sin(y/9 + phase), a = 6 dp) and the paper panel drops away; in the call the braid sits under the name and its amplitude follows the voice level (RMS, 0-6 dp, low-passed at 8 Hz; 30 fps cap; still when both are silent). Decline: the cords part and fall off the bottom (`springPage`), cloth fades. Reduced motion: no tremble, ripple or braid twist; the braid is a static 2-strand line whose opacity follows voice level.

Also designed, smaller: **Vault knot** (each digit draws one arc in 140 ms; correct PIN: the knot scales 0.92 -> 1.0 and its cord thickens 7 -> 9 dp in 260 ms, then the page slides open; wrong PIN: the arcs untie backwards in 300 ms with the double THUD, "Wrong PIN · 4 tries left before a 1-minute wait"; reduced motion: dots only). **Bottom bar sag** (the bead slides to the new destination with `springSag`; when it lands, the thread twangs once: 4.7 on the bar's top edge with A0 2.5 dp, m 1; reduced motion: the bead jumps, no twang). **Game turn** (your-turn card rises with `springTie`; dice tumble 4 frames over 260 ms with the dice haptic; moves slide along the track arc at 90 ms per cell).

### Reduced motion

Read `Settings.Global.ANIMATOR_DURATION_SCALE == 0` or the app's own Settings > Accessibility > Reduce motion. Rule: every spatial animation becomes a 120-200 ms crossfade or an instant change; plucks, trembles, ripples and twangs are removed; sounds and haptics stay (they have their own switches). Shaders run with `uRipple = 0` and no sheen motion.

## 8. Haptics and sound

All values in `tokens.json` (`haptics`, `sound`). Haptics use `VibrationEffect.Composition` primitives on API 30+ (checked with `Vibrator.arePrimitivesSupported`), else the `HapticFeedbackConstants` fallback named per event; nothing for events not listed. Settings > Notifications and sounds: Sounds in the app (on), Haptics (on), Pluck in open chats (on), Message sound and ringtone (eight voices, the phone's own, any sound on the phone, or silence).

**Sound character: plucked string.** Every sound is to be generated offline by a deterministic script (`scripts/sounds.py`, Karplus-Strong with a 0.996 decay, 24 kHz, peak -18 dBFS, Ogg Vorbis q3; about 6-20 KB each, about 160 KB in total for all pitches), so it costs nothing and is reproducible. Each dye has a pitch from C major pentatonic (madder C4, marigold D4, moss E4, spruce G4, woad A4, indigo C5, plum D5, rose E5), so a busy group sounds like a chord, never a clash. Events: message in the open chat (one note, 180 ms, -24 dB), notification (note + fifth), send (a 110 ms filtered-noise swish, -28 dB), scheduled (note + fourth), ringtone (caller, you, caller + 7, you + 5; loop with 1.2 s gap; max 45 s), your turn (a three-note rising pluck), vault open (C4 + G4). Notification channels carry the tone file; the user's system choice wins if set.

## 9. Shaders

One AGSL shader, `ClothShader`, for every cloth surface (welcome, incoming call, vault inner door, text status, win screen). API 33+ through `RuntimeShader` in a `ShaderBrush`; below 33 the fallback. It is drawn only on those screens, invalidated only when a uniform changes, and its uniforms are static except during ringing (and the 10 s after welcome).

```agsl
// ClothShader.agsl  -  plain weave with slubs, darkening-only sheen, optional ripple from a point.
uniform float2 uSize;      // px
uniform half4  uDye;       // cloth colour, sRGB
uniform float  uDensity;   // threads per px (1 / (3 dp in px))
uniform float2 uLight;     // sheen centre, 0..1 of uSize
uniform float  uRipple;    // 0..1; 0 when idle or reduced motion
uniform float  uPhase;     // radians, advanced only while ringing
uniform float2 uOrigin;    // ripple origin, px (the caller's avatar)

float hash(float n) { return fract(sin(n) * 43758.5453); }

half4 main(float2 p) {
    float2 d = p - uOrigin;
    float r = length(d);
    float w = uRipple * sin(r * 0.045 - uPhase) * exp(-r * 0.004);
    float2 dir = r > 0.001 ? d / r : float2(0.0);
    float2 q = p + dir * w * 6.0;

    float2 g = q * uDensity;
    float2 cell = floor(g);
    float2 f = fract(g);
    float over = mod(cell.x + cell.y, 2.0);                         // plain weave: warp over, weft over
    float warp = smoothstep(0.0, 0.25, f.x) * (1.0 - smoothstep(0.75, 1.0, f.x));
    float weft = smoothstep(0.0, 0.25, f.y) * (1.0 - smoothstep(0.75, 1.0, f.y));
    float thread = mix(weft, warp, over);
    float slub = (hash(cell.x * 17.0 + cell.y * 3.0) - 0.5) * 0.06;

    float shade = 0.90 + 0.10 * thread + slub;                       // gaps between threads read darker
    float s = 1.0 - distance(q / uSize, uLight);
    shade *= 0.90 + 0.10 * smoothstep(0.0, 1.0, s);                  // soft light from one corner
    shade = clamp(shade, 0.82, 1.0);                                 // darkening only: text contrast holds
    return half4(uDye.rgb * half(shade), 1.0);
}
```

Uniform values: `uDensity = 1 / (3.dp.toPx())`, `uLight = (0.3, 0.2)`, ripple origin = the avatar centre. Compose: `val shader = remember { RuntimeShader(CLOTH) }`, set uniforms in `drawWithCache`, `drawRect(ShaderBrush(shader))`.

**Fallback (API 26-32):** a 6 x 6 px bitmap tile generated at runtime (not bundled) with the plain-weave pattern (two shades: dye x 1.0 and x 0.92, alternating 3 px blocks per row offset by one), used as `ImageShader(tile, TileMode.REPEATED, TileMode.REPEATED)`, plus a `Brush.radialGradient` overlay from (0.3, 0.2) of black 0% -> 14% for the corner light. No ripple; the cords still tremble. Blur for cord shadows uses `RenderEffect.createBlurEffect` on API 31+ and a plain offset stroke below.

## 10. Tablets, foldables, two panes

Window size classes (Material 3 adaptive):
- **Compact (< 600 dp):** the phone layouts above.
- **Medium (600-839 dp):** a **rail** of 88 dp on the start edge replaces the bar (the bar never appears or moves inside a size class). The rail's edge is a vertical thread that sags toward the content at the active destination (the 4.6 path rotated 90 degrees, sag 8 dp, bead). FAB at the top of the rail, your mark at the bottom. List and conversation one at a time in portrait; side by side in landscape (list 380 dp).
- **Expanded (840 dp and wider):** rail + list pane 380 dp + conversation pane (content max 720 dp, centred; bubbles max 480 dp). **The selected row's thread runs across the pane divider:** the conversation's thread is drawn at the divider (x = 0 of the detail pane + 10 dp) and the selected row's cord bends into it with a 24 dp radius, so the link between list and chat is drawn. Empty detail: a loose madder cord and "Choose a chat".
- **A game on a phone that lies down (lower than 480 dp):** the table has the whole window, without rail and list, clear of the camera. Beside the list a board had half of its size, too small for a finger. The list comes back with the end of the game page.
- **Foldables:** book posture splits list and conversation exactly at the hinge (`FoldingFeature`); table-top in a video call puts video on the top half and the control bar on the bottom; in games, board on top and the turn card plus chat below.
- **Games on tablets:** board up to 640 dp on the start side, chat or rules on the end side.
- **Calls on tablets:** cloth fills the left two thirds; the paper panel becomes a 360 dp column on the end side.

## 11. Accessibility

- WCAG AA for all text and meaningful graphics (Section 2.3, Appendix A). Colour never carries meaning alone: unread = colour + knots + count; players = colour + shape + name; danger = colour + word.
- Font scale up to 200%: rows, cards and bubbles grow; width axis clamps (Section 3); the bottom bar height stays and labels cap at 17 dp; the conversation thread stays at 10 dp from the edge; the Send later numeral drops to 56 sp at 1.5x and wraps the day line.
- TalkBack: threads, cords, ties, knots, cloth and the welcome knot are decorative (`clearAndSetSemantics {}` on the drawing layers); content is read in order with times ("Contact, 21:58: Are we still on for Sunday?"); scheduled: "Scheduled for Sunday 27 December at 12:15: Leaving now. See you at one. Actions: send now, change time, delete". Custom actions for every gesture (reply, slide-to-answer, reel drag = "Increase / decrease 15 minutes", knot PIN = keypad).
- Touch targets 48 dp (56 with the setting). Focus order left to right, top to bottom; visible focus = 2 dp ink outline with 2 dp offset.
- Reduced motion has its own designed form (Section 7).

## 12. Performance and battery

- 120 Hz target on an S26 Ultra; all per-frame work is Canvas paths of at most 48 segments per thread and one shader on moment screens only.
- Nothing animates while a chat is idle: no pulsing, no ambient shader, typing dots only while typing, the braid stops when both are silent, the cloth ripple only while ringing.
- Avatars: strokes rendered once per size into a `Picture`/`ImageBitmap` cache; photos decoded to the displayed size.
- Bundled bitmaps: none. Audio: about 160 KB. Font: 0.9 MB.

## 13. Copy

Plain, warm, short; say what happens and what to do; no "Oops", no exclamation marks in errors. Words fixed by this design: "Begin", "I have an invitation", "Make your mark", "Let it reach you", "Start", "Send later", "Sends later", "NOW", "It goes from this phone", "Tie the knot with your PIN", "No threads yet". Samples use only the placeholders listed at the top.

## 14. Icon

`icon/ic_background.svg` (madder cloth: radial gradient `#CC4A30` -> `#A8341E`), `icon/ic_foreground.svg` (cream `#F8F6F1` overhand knot in a running thread, 4.4 at s = 7.2 dp, cord 6 dp, inside the 66 dp safe circle; tails run off both edges and are cut by the mask), `icon/ic_monochrome.svg` (alpha-only, crossings as 6 dp gaps by mask, for Android 13 themed icons), `icon/mark_24.svg` (notification small icon from the monochrome layer), `icon/icon-preview.png` (circle and squircle masks at 192/96/48 px plus two themed tints). Convert the SVGs with Android Studio's Vector Asset tool; the background gradient needs `aapt:attr` gradient syntax. The knot never reads as a letter, so the icon survives any name.

## 15. Verification

Checked: contrast of every token pair in both themes by script (178 pairs, 0 fail; Appendix A); all 17 screens rendered headless at 412 x 892 dp, 2x, Day and Night (`mock/png/`), four rounds of self-critique plus one independent juror pass (scores after round 3: uniqueness 7.5, immersion 5.5, craft 6, legibility 6.5, coherence 7; its 12 fixes were applied in round 4 except real photography, which the mocks cannot carry); icon rendered at 192/96/48 px with masks and themed tints.

Not checked: anything on a device or emulator (as of 23 December 2026, before the app was built with this design); AGSL compile and frame time; Tamil rendering at the specified sizes on device; TalkBack order; 200% font scale (described, not rendered); motion (specified, not animated); sounds (specified, not generated); the juror did not re-check round 4.

---

## Appendix A. Measured contrast (all pairs)

| theme | foreground | background | fg | bg | ratio | floor | result |
|---|---|---|---|---|---|---|---|
| light | text | bg | `#17150F` | `#F8F6F1` | 16.9 | 4.5 | ok |
| light | text | surface | `#17150F` | `#FFFFFF` | 18.25 | 4.5 | ok |
| light | text | surface2 | `#17150F` | `#EFECE5` | 15.47 | 4.5 | ok |
| light | text2 | bg | `#55514A` | `#F8F6F1` | 7.3 | 4.5 | ok |
| light | text2 | surface | `#55514A` | `#FFFFFF` | 7.89 | 4.5 | ok |
| light | text3 | bg | `#6B665D` | `#F8F6F1` | 5.28 | 4.5 | ok |
| light | text3 | surface | `#6B665D` | `#FFFFFF` | 5.7 | 4.5 | ok |
| light | text3 | surface2 | `#6B665D` | `#EFECE5` | 4.83 | 4.5 | ok |
| light | onInk | ink | `#F8F6F1` | `#17150F` | 16.9 | 4.5 | ok |
| light | onBubbleOut | bubbleOut | `#F8F6F1` | `#1E1C17` | 15.76 | 4.5 | ok |
| light | bubbleOutMeta | bubbleOut | `#C9C4B9` | `#1E1C17` | 9.79 | 4.5 | ok |
| light | lineStrong | bg | `#7C776D` | `#F8F6F1` | 4.12 | 3 | ok |
| light | lineStrong | surface | `#7C776D` | `#FFFFFF` | 4.45 | 3 | ok |
| light | danger | bg | `#B3261E` | `#F8F6F1` | 6.05 | 4.5 | ok |
| light | onDanger | danger | `#FFFFFF` | `#B3261E` | 6.54 | 4.5 | ok |
| light | success | bg | `#1F6B3A` | `#F8F6F1` | 6.03 | 4.5 | ok |
| light | warn | bg | `#8A5600` | `#F8F6F1` | 5.7 | 4.5 | ok |
| light | madder.solid | bg | `#BF3D24` | `#F8F6F1` | 4.98 | 4.5 | ok |
| light | madder.solid | ground | `#BF3D24` | `#F6F0EA` | 4.75 | 4.5 | ok |
| light | madder.onSolid | madder.solid | `#FFFFFF` | `#BF3D24` | 5.37 | 4.5 | ok |
| light | text | madder.tint | `#17150F` | `#F2E4DC` | 14.69 | 4.5 | ok |
| light | text2 | madder.tint | `#55514A` | `#F2E4DC` | 6.35 | 4.5 | ok |
| light | text | madder.ground | `#17150F` | `#F6F0EA` | 16.14 | 4.5 | ok |
| light | text2 | madder.ground | `#55514A` | `#F6F0EA` | 6.98 | 4.5 | ok |
| light | bubbleOut | madder.ground | `#1E1C17` | `#F6F0EA` | 15.05 | 3 | ok |
| light | madder.onCloth | madder.cloth | `#FFFFFF` | `#BF3D24` | 5.37 | 4.5 | ok |
| light | marigold.solid | bg | `#975D02` | `#F8F6F1` | 5.01 | 4.5 | ok |
| light | marigold.solid | ground | `#975D02` | `#F5F1E9` | 4.8 | 4.5 | ok |
| light | marigold.onSolid | marigold.solid | `#FFFFFF` | `#975D02` | 5.41 | 4.5 | ok |
| light | text | marigold.tint | `#17150F` | `#EEE7D9` | 14.83 | 4.5 | ok |
| light | text2 | marigold.tint | `#55514A` | `#EEE7D9` | 6.41 | 4.5 | ok |
| light | text | marigold.ground | `#17150F` | `#F5F1E9` | 16.2 | 4.5 | ok |
| light | text2 | marigold.ground | `#55514A` | `#F5F1E9` | 7.0 | 4.5 | ok |
| light | bubbleOut | marigold.ground | `#1E1C17` | `#F5F1E9` | 15.11 | 3 | ok |
| light | marigold.onCloth | marigold.cloth | `#FFFFFF` | `#975D02` | 5.41 | 4.5 | ok |
| light | moss.solid | bg | `#4A7619` | `#F8F6F1` | 4.99 | 4.5 | ok |
| light | moss.solid | ground | `#4A7619` | `#F2F2E9` | 4.79 | 4.5 | ok |
| light | moss.onSolid | moss.solid | `#FFFFFF` | `#4A7619` | 5.39 | 4.5 | ok |
| light | text | moss.tint | `#17150F` | `#E7E9DB` | 14.84 | 4.5 | ok |
| light | text2 | moss.tint | `#55514A` | `#E7E9DB` | 6.41 | 4.5 | ok |
| light | text | moss.ground | `#17150F` | `#F2F2E9` | 16.21 | 4.5 | ok |
| light | text2 | moss.ground | `#55514A` | `#F2F2E9` | 7.01 | 4.5 | ok |
| light | bubbleOut | moss.ground | `#1E1C17` | `#F2F2E9` | 15.12 | 3 | ok |
| light | moss.onCloth | moss.cloth | `#FFFFFF` | `#4A7619` | 5.39 | 4.5 | ok |
| light | spruce.solid | bg | `#027867` | `#F8F6F1` | 5.0 | 4.5 | ok |
| light | spruce.solid | ground | `#027867` | `#EFF2EC` | 4.78 | 4.5 | ok |
| light | spruce.onSolid | spruce.solid | `#FFFFFF` | `#027867` | 5.41 | 4.5 | ok |
| light | text | spruce.tint | `#17150F` | `#DFE9E3` | 14.69 | 4.5 | ok |
| light | text2 | spruce.tint | `#55514A` | `#DFE9E3` | 6.35 | 4.5 | ok |
| light | text | spruce.ground | `#17150F` | `#EFF2EC` | 16.15 | 4.5 | ok |
| light | text2 | spruce.ground | `#55514A` | `#EFF2EC` | 6.98 | 4.5 | ok |
| light | bubbleOut | spruce.ground | `#1E1C17` | `#EFF2EC` | 15.06 | 3 | ok |
| light | spruce.onCloth | spruce.cloth | `#FFFFFF` | `#027867` | 5.41 | 4.5 | ok |
| light | woad.solid | bg | `#066FB0` | `#F8F6F1` | 4.97 | 4.5 | ok |
| light | woad.solid | ground | `#066FB0` | `#F0F1EF` | 4.74 | 4.5 | ok |
| light | woad.onSolid | woad.solid | `#FFFFFF` | `#066FB0` | 5.37 | 4.5 | ok |
| light | text | woad.tint | `#17150F` | `#E0E9EA` | 14.79 | 4.5 | ok |
| light | text2 | woad.tint | `#55514A` | `#E0E9EA` | 6.39 | 4.5 | ok |
| light | text | woad.ground | `#17150F` | `#F0F1EF` | 16.11 | 4.5 | ok |
| light | text2 | woad.ground | `#55514A` | `#F0F1EF` | 6.96 | 4.5 | ok |
| light | bubbleOut | woad.ground | `#1E1C17` | `#F0F1EF` | 15.02 | 3 | ok |
| light | woad.onCloth | woad.cloth | `#FFFFFF` | `#066FB0` | 5.37 | 4.5 | ok |
| light | indigo.solid | bg | `#5F5EC8` | `#F8F6F1` | 4.96 | 4.5 | ok |
| light | indigo.solid | ground | `#5F5EC8` | `#F3F1F0` | 4.76 | 4.5 | ok |
| light | indigo.onSolid | indigo.solid | `#FFFFFF` | `#5F5EC8` | 5.35 | 4.5 | ok |
| light | text | indigo.tint | `#17150F` | `#E9E7ED` | 14.88 | 4.5 | ok |
| light | text2 | indigo.tint | `#55514A` | `#E9E7ED` | 6.43 | 4.5 | ok |
| light | text | indigo.ground | `#17150F` | `#F3F1F0` | 16.21 | 4.5 | ok |
| light | text2 | indigo.ground | `#55514A` | `#F3F1F0` | 7.01 | 4.5 | ok |
| light | bubbleOut | indigo.ground | `#1E1C17` | `#F3F1F0` | 15.12 | 3 | ok |
| light | indigo.onCloth | indigo.cloth | `#FFFFFF` | `#5F5EC8` | 5.35 | 4.5 | ok |
| light | plum.solid | bg | `#94509F` | `#F8F6F1` | 4.98 | 4.5 | ok |
| light | plum.solid | ground | `#94509F` | `#F4F0EE` | 4.75 | 4.5 | ok |
| light | plum.onSolid | plum.solid | `#FFFFFF` | `#94509F` | 5.37 | 4.5 | ok |
| light | text | plum.tint | `#17150F` | `#EEE5E9` | 14.79 | 4.5 | ok |
| light | text2 | plum.tint | `#55514A` | `#EEE5E9` | 6.39 | 4.5 | ok |
| light | text | plum.ground | `#17150F` | `#F4F0EE` | 16.12 | 4.5 | ok |
| light | text2 | plum.ground | `#55514A` | `#F4F0EE` | 6.97 | 4.5 | ok |
| light | bubbleOut | plum.ground | `#1E1C17` | `#F4F0EE` | 15.03 | 3 | ok |
| light | plum.onCloth | plum.cloth | `#FFFFFF` | `#94509F` | 5.37 | 4.5 | ok |
| light | rose.solid | bg | `#B73E69` | `#F8F6F1` | 4.98 | 4.5 | ok |
| light | rose.solid | ground | `#B73E69` | `#F6F0EC` | 4.76 | 4.5 | ok |
| light | rose.onSolid | rose.solid | `#FFFFFF` | `#B73E69` | 5.38 | 4.5 | ok |
| light | text | rose.tint | `#17150F` | `#F2E4E3` | 14.76 | 4.5 | ok |
| light | text2 | rose.tint | `#55514A` | `#F2E4E3` | 6.38 | 4.5 | ok |
| light | text | rose.ground | `#17150F` | `#F6F0EC` | 16.16 | 4.5 | ok |
| light | text2 | rose.ground | `#55514A` | `#F6F0EC` | 6.98 | 4.5 | ok |
| light | bubbleOut | rose.ground | `#1E1C17` | `#F6F0EC` | 15.07 | 3 | ok |
| light | rose.onCloth | rose.cloth | `#FFFFFF` | `#B73E69` | 5.38 | 4.5 | ok |
| dark | text | bg | `#F1EEE7` | `#121110` | 16.28 | 4.5 | ok |
| dark | text | surface | `#F1EEE7` | `#1B1A18` | 15.01 | 4.5 | ok |
| dark | text | surface2 | `#F1EEE7` | `#242220` | 13.68 | 4.5 | ok |
| dark | text2 | bg | `#BAB4A9` | `#121110` | 9.15 | 4.5 | ok |
| dark | text2 | surface | `#BAB4A9` | `#1B1A18` | 8.44 | 4.5 | ok |
| dark | text3 | bg | `#A29C91` | `#121110` | 6.92 | 4.5 | ok |
| dark | text3 | surface | `#A29C91` | `#1B1A18` | 6.38 | 4.5 | ok |
| dark | text3 | surface2 | `#A29C91` | `#242220` | 5.81 | 4.5 | ok |
| dark | onInk | ink | `#121110` | `#F1EEE7` | 16.28 | 4.5 | ok |
| dark | onBubbleOut | bubbleOut | `#17150F` | `#EAE6DD` | 14.65 | 4.5 | ok |
| dark | bubbleOutMeta | bubbleOut | `#5A564E` | `#EAE6DD` | 5.86 | 4.5 | ok |
| dark | lineStrong | bg | `#8A847A` | `#121110` | 5.09 | 3 | ok |
| dark | lineStrong | surface | `#8A847A` | `#1B1A18` | 4.69 | 3 | ok |
| dark | danger | bg | `#FF8A7A` | `#121110` | 8.23 | 4.5 | ok |
| dark | onDanger | danger | `#3A0A05` | `#FF8A7A` | 7.48 | 4.5 | ok |
| dark | success | bg | `#7BD69C` | `#121110` | 10.72 | 4.5 | ok |
| dark | warn | bg | `#E8B858` | `#121110` | 10.26 | 4.5 | ok |
| dark | madder.solid | bg | `#E1715A` | `#121110` | 6.03 | 4.5 | ok |
| dark | madder.solid | ground | `#E1715A` | `#1C1614` | 5.72 | 4.5 | ok |
| dark | madder.onSolid | madder.solid | `#121110` | `#E1715A` | 6.03 | 4.5 | ok |
| dark | text | madder.tint | `#F1EEE7` | `#33201C` | 13.29 | 4.5 | ok |
| dark | text2 | madder.tint | `#BAB4A9` | `#33201C` | 7.47 | 4.5 | ok |
| dark | text | madder.ground | `#F1EEE7` | `#1C1614` | 15.43 | 4.5 | ok |
| dark | text2 | madder.ground | `#BAB4A9` | `#1C1614` | 8.68 | 4.5 | ok |
| dark | bubbleOut | madder.ground | `#EAE6DD` | `#1C1614` | 14.36 | 3 | ok |
| dark | madder.onCloth | madder.cloth | `#F1EEE7` | `#96250E` | 7.06 | 4.5 | ok |
| dark | marigold.solid | bg | `#C6832D` | `#121110` | 6.0 | 4.5 | ok |
| dark | marigold.solid | ground | `#C6832D` | `#1B1711` | 5.68 | 4.5 | ok |
| dark | marigold.onSolid | marigold.solid | `#121110` | `#C6832D` | 6.0 | 4.5 | ok |
| dark | text | marigold.tint | `#F1EEE7` | `#2F2315` | 13.21 | 4.5 | ok |
| dark | text2 | marigold.tint | `#BAB4A9` | `#2F2315` | 7.43 | 4.5 | ok |
| dark | text | marigold.ground | `#F1EEE7` | `#1B1711` | 15.4 | 4.5 | ok |
| dark | text2 | marigold.ground | `#BAB4A9` | `#1B1711` | 8.66 | 4.5 | ok |
| dark | bubbleOut | marigold.ground | `#EAE6DD` | `#1B1711` | 14.32 | 3 | ok |
| dark | marigold.onCloth | marigold.cloth | `#F1EEE7` | `#724500` | 7.06 | 4.5 | ok |
| dark | moss.solid | bg | `#759D53` | `#121110` | 6.02 | 4.5 | ok |
| dark | moss.solid | ground | `#759D53` | `#171813` | 5.7 | 4.5 | ok |
| dark | moss.onSolid | moss.solid | `#121110` | `#759D53` | 6.02 | 4.5 | ok |
| dark | text | moss.tint | `#F1EEE7` | `#22271B` | 13.19 | 4.5 | ok |
| dark | text2 | moss.tint | `#BAB4A9` | `#22271B` | 7.42 | 4.5 | ok |
| dark | text | moss.ground | `#F1EEE7` | `#171813` | 15.41 | 4.5 | ok |
| dark | text2 | moss.ground | `#BAB4A9` | `#171813` | 8.66 | 4.5 | ok |
| dark | bubbleOut | moss.ground | `#EAE6DD` | `#171813` | 14.33 | 3 | ok |
| dark | moss.onCloth | moss.cloth | `#F1EEE7` | `#345902` | 7.04 | 4.5 | ok |
| dark | spruce.solid | bg | `#4DA08E` | `#121110` | 6.05 | 4.5 | ok |
| dark | spruce.solid | ground | `#4DA08E` | `#151816` | 5.74 | 4.5 | ok |
| dark | spruce.onSolid | spruce.solid | `#121110` | `#4DA08E` | 6.05 | 4.5 | ok |
| dark | text | spruce.tint | `#F1EEE7` | `#1B2824` | 13.18 | 4.5 | ok |
| dark | text2 | spruce.tint | `#BAB4A9` | `#1B2824` | 7.41 | 4.5 | ok |
| dark | text | spruce.ground | `#F1EEE7` | `#151816` | 15.44 | 4.5 | ok |
| dark | text2 | spruce.ground | `#BAB4A9` | `#151816` | 8.68 | 4.5 | ok |
| dark | bubbleOut | spruce.ground | `#EAE6DD` | `#151816` | 14.36 | 3 | ok |
| dark | spruce.onCloth | spruce.cloth | `#F1EEE7` | `#045A4D` | 7.04 | 4.5 | ok |
| dark | woad.solid | bg | `#5197D0` | `#121110` | 6.01 | 4.5 | ok |
| dark | woad.solid | ground | `#5197D0` | `#15181A` | 5.68 | 4.5 | ok |
| dark | woad.onSolid | woad.solid | `#121110` | `#5197D0` | 6.01 | 4.5 | ok |
| dark | text | woad.tint | `#F1EEE7` | `#1C262F` | 13.25 | 4.5 | ok |
| dark | text2 | woad.tint | `#BAB4A9` | `#1C262F` | 7.45 | 4.5 | ok |
| dark | text | woad.ground | `#F1EEE7` | `#15181A` | 15.39 | 4.5 | ok |
| dark | text2 | woad.ground | `#BAB4A9` | `#15181A` | 8.65 | 4.5 | ok |
| dark | bubbleOut | woad.ground | `#EAE6DD` | `#15181A` | 14.32 | 3 | ok |
| dark | woad.onCloth | woad.cloth | `#F1EEE7` | `#015385` | 7.03 | 4.5 | ok |
| dark | indigo.solid | bg | `#8589E5` | `#121110` | 6.02 | 4.5 | ok |
| dark | indigo.solid | ground | `#8589E5` | `#18171B` | 5.7 | 4.5 | ok |
| dark | indigo.onSolid | indigo.solid | `#121110` | `#8589E5` | 6.02 | 4.5 | ok |
| dark | text | indigo.tint | `#F1EEE7` | `#242432` | 13.2 | 4.5 | ok |
| dark | text2 | indigo.tint | `#BAB4A9` | `#242432` | 7.42 | 4.5 | ok |
| dark | text | indigo.ground | `#F1EEE7` | `#18171B` | 15.4 | 4.5 | ok |
| dark | text2 | indigo.ground | `#BAB4A9` | `#18171B` | 8.66 | 4.5 | ok |
| dark | bubbleOut | indigo.ground | `#EAE6DD` | `#18171B` | 14.32 | 3 | ok |
| dark | indigo.onCloth | indigo.cloth | `#F1EEE7` | `#46439F` | 7.07 | 4.5 | ok |
| dark | plum.solid | bg | `#B87CC1` | `#121110` | 6.01 | 4.5 | ok |
| dark | plum.solid | ground | `#B87CC1` | `#1A1619` | 5.71 | 4.5 | ok |
| dark | plum.onSolid | plum.solid | `#121110` | `#B87CC1` | 6.01 | 4.5 | ok |
| dark | text | plum.tint | `#F1EEE7` | `#2D222C` | 13.16 | 4.5 | ok |
| dark | text2 | plum.tint | `#BAB4A9` | `#2D222C` | 7.4 | 4.5 | ok |
| dark | text | plum.ground | `#F1EEE7` | `#1A1619` | 15.45 | 4.5 | ok |
| dark | text2 | plum.ground | `#BAB4A9` | `#1A1619` | 8.69 | 4.5 | ok |
| dark | bubbleOut | plum.ground | `#EAE6DD` | `#1A1619` | 14.38 | 3 | ok |
| dark | plum.onCloth | plum.cloth | `#F1EEE7` | `#73377C` | 7.06 | 4.5 | ok |
| dark | rose.solid | bg | `#DA7090` | `#121110` | 6.02 | 4.5 | ok |
| dark | rose.solid | ground | `#DA7090` | `#1C1616` | 5.7 | 4.5 | ok |
| dark | rose.onSolid | rose.solid | `#121110` | `#DA7090` | 6.02 | 4.5 | ok |
| dark | text | rose.tint | `#F1EEE7` | `#322024` | 13.25 | 4.5 | ok |
| dark | text2 | rose.tint | `#BAB4A9` | `#322024` | 7.45 | 4.5 | ok |
| dark | text | rose.ground | `#F1EEE7` | `#1C1616` | 15.42 | 4.5 | ok |
| dark | text2 | rose.ground | `#BAB4A9` | `#1C1616` | 8.67 | 4.5 | ok |
| dark | bubbleOut | rose.ground | `#EAE6DD` | `#1C1616` | 14.34 | 3 | ok |
| dark | rose.onCloth | rose.cloth | `#F1EEE7` | `#90264E` | 7.04 | 4.5 | ok |