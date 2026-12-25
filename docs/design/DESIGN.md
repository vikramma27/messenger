# Design system: "Still water"

**Direction in one line:** a message arrives the way a drop meets still water: as a ring. Every conversation is two sets of rings meeting, ink-blue on limestone paper by day and on deep blue-black by night. The surfaces stay quiet, and the rings move only when something arrives.

Status: v1, 23 December 2026, for the Compose build (Material 3 underneath, minSdk 26, compileSdk 37). The name is not final: every screen says **App name** and the identity never depends on its letters. The evidence is in `RESEARCH.md` (finding ids such as A2 and C1 are cited below). Tokens with measured contrast are in `tokens.json`; mock-ups are in `mock/`; the icon is in `icon/`; the font is in `fonts/`.

What this is not: not a night sky, not a corridor or door, not an engineering sheet, not a company brand kit, no traditional floor patterns. No purple gradients, no glass panels, no glow, no emoji used as icons.

---

## 1. Principles

1. **Calm surfaces, lively arrivals.** Chat screens are flat, opaque and readable (A2, A3). Rings, springs and sound belong to arrivals: the opening, a new message, an incoming call, a game turn, an empty state.
2. **Say it plainly.** Privacy shows as words ("Encrypted", "Never asked"), not padlocks (C1). The interface shows what the app does not do.
3. **Nothing jumps.** The bottom bar, top bars and composer have fixed metrics and never resize, hide or shift with scrolling or the keyboard.
4. **Shape before colour.** Every state that colour shows is also shown by shape or text: delivery glyphs, player tokens, card suits, permission states.
5. **One family, two scripts.** Anek Tamil sets English, Tamil and Tanglish on every screen; Tamil gets its own line height.
6. **Drawn, not painted.** Everything is vectors, Canvas, fonts or an optional shader. There are no bitmaps except user media.

---

## 2. Colour

Two schemes, **Day** (light) and **Night** (dark), follow the system setting, with an in-app override (System / Day / Night). There is no dynamic colour (Material You). The identity colour is fixed: a deep indigo ink, `#2B3A9E` by day.

Contrast is measured with the WCAG 2.x relative-luminance formula (script output in `tokens.json`). Targets: text at least 4.5:1; large text, icons and component boundaries at least 3:1.

### 2.1 Tokens

| Token | Day | Night | Use |
|---|---|---|---|
| `bg` | `#F3F1EB` | `#0D0F14` | Screen background (limestone / blue-black) |
| `surface` | `#FBFAF7` | `#151821` | Bars, sheets, cards, list background on tablets |
| `surface2` | `#E9E6DE` | `#1C202B` | Sunken fills: chips, date pills, icon wells, incoming bubble (Night) |
| `surface3` | `#DEDAD0` | `#252A37` | Pressed state, game safe cells |
| `line` | `#D8D4C9` | `#2A2F3C` | Hairlines and decorative dividers (not a boundary that carries meaning) |
| `lineStrong` | `#86847C` | `#717788` | Outlines that must be seen: chips, inputs, empty PIN dots |
| `text` | `#16171B` | `#ECEDF1` | Primary text and icons |
| `text2` | `#464953` | `#AEB2BE` | Secondary text, inactive icons |
| `text3` | `#5E616B` | `#9095A4` | Tertiary text: meta, timestamps, captions |
| `primary` | `#2B3A9E` | `#AAB4FF` | Accent text, links, active icons, rings |
| `onPrimary` | `#FFFFFF` | `#10164A` | Content on `primary` |
| `primaryFill` (= `bubbleOut`) | `#2B3A9E` | `#3443B8` | Filled buttons, outgoing bubbles, badges, mic button |
| `onPrimaryFill` (= `onBubbleOut`) | `#FFFFFF` | `#FFFFFF` | Content on fills |
| `primaryContainer` | `#DFE3F8` | `#242C66` | Selected chip, nav indicator, tonal buttons, FAB |
| `onPrimaryContainer` | `#1B2470` | `#DDE1FF` | Content on containers |
| `bubbleIn` | `#FFFFFF` + 1 dp `line` | `#1C202B` | Incoming bubble |
| `onBubbleIn` | `#16171B` | `#ECEDF1` | Incoming text |
| `bubbleOutMeta` | `#CDD2F4` | `#D2D7FF` | Time, state glyph and quote rule on outgoing bubbles |
| `bubbleInMeta` | `#5E616B` | `#9095A4` | Time on incoming bubbles |
| `ring` | `#2B3A9E` | `#AAB4FF` | Arrival rings (drawn at alpha 0.06-0.55) |
| `danger` / `onDanger` | `#B3261E` / `#FFFFFF` | `#FF8A7A` / `#3A0A05` | Decline, delete, failed |
| `success` | `#22703F` | `#6FD39A` | Answer, "Allowed", "verified" text |
| `warn` | `#8A5600` | `#E8B858` | Offline banner text, expiring |
| `scrim` | `#16171B` @ 40% | `#000000` @ 60% | Behind sheets and dialogs |
| `p1` circle | `#2B3A9E` | `#AAB4FF` | Player 1 / suit "Ink" |
| `p2` square | `#9A5B00` | `#F0B14A` | Player 2 / suit "Marigold" |
| `p3` triangle | `#22703F` | `#6FD39A` | Player 3 / suit "Leaf" |
| `p4` diamond | `#A8326A` | `#F28DBB` | Player 4 / suit "Rose" |

Default avatars (tonal circle plus one initial; the pair is picked by hashing the person's identity key, so it carries no meaning):

| Pair | Day bg / fg | Night bg / fg |
|---|---|---|
| a1 | `#DFE3F8` / `#1B2470` (10.75) | `#242C66` / `#DDE1FF` (10.01) |
| a2 | `#F1E2C6` / `#5A3600` (8.37) | `#3D2E14` / `#F5D9A8` (9.61) |
| a3 | `#D5EADB` / `#14502C` (7.51) | `#173826` / `#BDEBCD` (9.77) |
| a4 | `#F3DAE6` / `#6B1E44` (8.44) | `#46203A` / `#F8CFE2` (9.83) |
| a5 | `#E3E0D8` / `#2F3036` (9.97) | `#2A2E38` / `#D9DBE2` (9.82) |

In groups, a sender's name above their first bubble uses the `fg` of their avatar pair, which is at least 7.5:1 on `bubbleIn`.

### 2.2 Measured contrast (ratio : 1)

| Pair | Day | Night | Need |
|---|---|---|---|
| text / bg | 15.86 | 16.38 | 4.5 |
| text / surface | 17.16 | 15.15 | 4.5 |
| text / surface2 | 14.36 | 13.91 | 4.5 |
| text2 / bg | 7.95 | 9.05 | 4.5 |
| text2 / surface2 | 7.20 | 7.68 | 4.5 |
| text3 / bg | 5.47 | 6.41 | 4.5 |
| text3 / surface | 5.92 | 5.93 | 4.5 |
| text3 / surface2 | 4.96 | 5.44 | 4.5 |
| primary / bg | 8.44 | 9.75 | 4.5 |
| primary / surface | 9.14 | 9.02 | 4.5 |
| primary / primaryContainer | 7.49 | 6.56 | 4.5 |
| onPrimaryFill / primaryFill | 9.54 | 7.95 | 4.5 |
| onPrimaryContainer / primaryContainer | 10.75 | 10.01 | 4.5 |
| bubbleOutMeta / bubbleOut | 6.41 | 5.64 | 4.5 |
| onBubbleIn / bubbleIn | 17.91 | 13.91 | 4.5 |
| bubbleInMeta / bubbleIn | 6.18 | 5.44 | 4.5 |
| danger / bg | 5.79 | 8.37 | 4.5 |
| onDanger / danger | 6.54 | 7.48 | 4.5 |
| success / bg | 5.38 | 10.46 | 4.5 |
| warn / bg | 5.45 | 10.43 | 4.5 |
| warn / surface2 | 4.94 | 8.85 | 4.5 |
| lineStrong / bg | 3.32 | 4.29 | 3 |
| lineStrong / surface | 3.59 | 3.96 | 3 |
| p1-p4 / surface | 9.14, 5.20, 5.82, 6.04 | 9.02, 9.36, 9.68, 7.85 | 3 |
| p1-p4 / surface3 | 6.83, 3.89, 4.35, 4.52 | 7.29, 7.57, 7.82, 6.35 | 3 |

Not measured: text over user photos or video. The rule is a 40% `scrim` behind any text placed on media. Colour-blind simulation of the player colours was not run either: shapes carry the meaning, so colour is only a second cue.

### 2.3 Compose

Build a `lightColorScheme` / `darkColorScheme` for the Material components (`primary` = `primaryFill` in Day, `primary` in Night for text; map `surfaceContainer*` to `surface`, `surface2` and `surface3`), plus a `StillWaterColors` data class in a `CompositionLocal` for the tokens Material has no slot for (`bubble*`, `ring`, `p1-p4`, avatar pairs, `text2`, `text3`, `lineStrong`). Components read only tokens, never hex.

---

## 3. Typography

**One family on every screen: Anek Tamil** (variable, `wght` 100-800, `wdth` 75-125, OFL 1.1), file `fonts/AnekTamil[wdth,wght].ttf`. Its Latin and Tamil were drawn together (E3); the file has 72 Tamil code points, Latin, the rupee sign, tabular figures (`tnum`) and case forms (E7). No second family is used anywhere, including the games, the call screen and the landing page.

Alternatives checked: Noto Sans Tamil (variable, very safe, but its Latin pairs with Noto Sans and reads generic); Mukta Malar and Hind Madurai (static, good UI Latin, no width axis); Catamaran (weight only). Anek wins on character plus one file for both scripts. The risk (E3): its Tamil changes structure at the condensed and heavy extremes. The scale below stays between `wdth` 100 and 114 and `wght` 400 and 650, and Tamil display text is capped at `wdth` 108.

### 3.1 Scale (sp; line height in sp)

| Style | Size / line (Latin) | Line (Tamil) | wght | wdth | Tracking | Use |
|---|---|---|---|---|---|---|
| `display` | 40 / 46 | 40 / 52 | 620 | 112 (Tamil 108) | -0.5 | Opening wordmark, call name (32/38 on the call screen) |
| `headline` | 28 / 34 | 28 / 40 | 600 | 108 | 0 | Screen titles in onboarding, Vault, Play |
| `title` | 20 / 26 | 20 / 30 | 600 | 104 | 0 | Top-bar titles, sheet titles |
| `titleSmall` | 16 / 22 | 16 / 26 | 600 | 100 | 0 | Chat names, list titles, card titles |
| `body` | 16 / 24 | 16 / 26 | 400 | 100 | 0 | Body text |
| `bubble` | 16 / 22 | 16 / 24 | 400 | 100 | 0 | Message text (tighter, to keep bubbles compact) |
| `bodySmall` | 14 / 20 | 14 / 22 | 400 | 100 | 0 | Previews, explanations |
| `label` | 15 / 20 | 15 / 22 | 600 | 100 | 0.1 | Buttons, tabs |
| `labelSmall` | 12 / 16 | 12 / 18 | 600 | 100 | 0.1 | Nav labels, badges, section labels (upper case + 0.08 em only in Latin) |
| `caption` | 12 / 16 | 12 / 18 | 500 | 100 | 0 | Subtitles, helper text |
| `meta` | 12 / 16 | 12 / 18 | 500 | 100 | 0 | Times and counts, always `tnum` |
| `keypad` | 30 / 36 | n/a | 500 | 104 | 0 | PIN keys, `tnum` |

Rules:
- **Tamil line height.** If a string contains any code point in U+0B80 to U+0BFF, use the Tamil line height. Use one helper, `TextStyle.forText(s)`, everywhere: bubbles, previews, names, the assistant. Mixed Tamil and English text counts as Tamil.
- Never use upper case or letter-spacing on Tamil text. Section labels are written in the user's language without case transforms.
- Set `LineHeightStyle(alignment = Center, trim = None)` and `includeFontPadding = false` (Compose default in recent versions). Test with `elegantTextHeight` true (E6).
- Sizes are `sp` and follow the system font scale. Layouts must work at font scale 2.0 (Section 10).
- Compose: load one `Font(R.font.anek_tamil, variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.width(wd)))` per style. Variable resource fonts work from API 26.

---

## 4. Space, shape, elevation, icons

**Spacing grid: 4 dp.** Steps: 2, 4, 8, 12, 16, 20, 24, 32, 48. Screen side padding is 16 (lists) or 20-24 (forms and onboarding). Minimum touch target is 48 x 48 dp.

**Shape scale.**

| Token | Radius | Use |
|---|---|---|
| `xs` | 6 dp | Joined corners inside a bubble group |
| `s` | 12 dp | Player chips, small cards, quote blocks (8) |
| `m` | 16 dp | Chips (pill = height / 2), list cards |
| `l` | 20 dp | Bubbles, way-in rows, the assistant's note cards |
| `xl` | 28 dp | Sheets (top corners), dialogs |
| `full` | 50% | Buttons (pill), avatars, call buttons, PIN keys, FAB (18 dp: a squircle on purpose) |

**Elevation.** Mostly tonal: layers differ by `bg`, `surface`, `surface2` and `surface3`, not by shadow. Shadows are allowed only on things that float over content: the bottom sheet (0 -6 20 at 18%), the FAB (0 4 10 at 18%), the mini-player and the PiP window. There are no shadows on cards, bars or bubbles.

**Hairlines.** 1 dp `line` under top bars only when content scrolls beneath them. 1 dp `line` above the bottom bar, always.

**Icons.** Material Symbols Rounded (Apache 2.0), weight 400, grade 0, optical size 24, imported as vector drawables, outlined when inactive and filled when active. The mock-ups draw simplified stand-ins; use the real symbols. Mapping: Chats `chat_bubble`; Calls `call`; Play `casino` (a die); Assistant: a custom vector (`ic_assist`, a ring with four short ticks, the "listening" ring; never sparkles, stars or a robot); search `search`; voice `mic`; camera `photo_camera`; video `videocam`; vault `shield` is **not** used: the vault uses the ring mark (Section 8.9). Sizes: 24 dp standard, 20 dp in dense rows, 16 dp inline in previews. Emoji appear only as user content (messages, reactions), never as interface icons.

**The mark** (`icon/mark_24.svg`): an open ring (gap at lower left, like a speech bubble's tail), a dot inside it (the message that arrived), and one outer ripple arc. It is used in the opening, invitation results, notifications (small icon) and the empty states.

---

## 5. Motion

Motion answers one question: what just arrived, and where. Nothing loops on a chat surface.

### 5.1 Tokens

| Token | Value | Compose |
|---|---|---|
| `fast` | 120 ms | `tween(120, easing = FastOutSlowIn)`: press states, chip toggles |
| `medium` | 220 ms | `tween(220, EmphasizedDecelerate (0.05, 0.7, 0.1, 1))`: entering elements |
| `exit` | 160 ms | `tween(160, EmphasizedAccelerate (0.3, 0, 0.8, 0.15))`: leaving elements |
| `page` | 300 ms | Screen transitions (shared axis X, 30 dp travel + fade) |
| `ring` | 900 ms | One arrival ring: radius r to r + 18 dp, alpha 0.5 to 0, `LinearOutSlowIn` |
| `springSoft` | `spring(dampingRatio = 0.85f, stiffness = 380f)` | Bubbles, list reorder, sheets settling |
| `springSnappy` | `spring(dampingRatio = 0.7f, stiffness = 700f)` | Reaction pop, state glyph dot, die settle |

### 5.2 What moves and why

| Moment | Motion | Why |
|---|---|---|
| Opening (onboarding 1) | Two ring sources emit hairline rings every 3.2 s; rings fade out by 60% of the screen height so they never cross the text. On "Join with an invitation" the two sources glide together (600 ms, `springSoft`) and merge into the mark, which travels into the scanner corner. | The idea in one moment: two people, one arrival. |
| Invitation found | The sheet rises (`springSoft`); the mark draws its ring clockwise (400 ms) and the dot drops in (`springSnappy`). | Confirms the moment of trust without a padlock. |
| New message, chat list | The row moves to the top (`springSoft`, `animateItem`); two rings leave the avatar (`ring`, second one 180 ms later); the unread badge scales 0.6 to 1 (`springSnappy`). | Shows where it arrived. |
| New message, open chat | The bubble enters from its corner: scale 0.92 to 1 with transform origin at the bottom start, alpha 0 to 1, 220 ms. If the list is scrolled up, a "1 new" pill appears above the composer and nothing jumps. | Never steal the scroll position. |
| Send | The bubble rises 12 dp from the composer and fades in (220 ms). The state glyph morphs from ring (sent) to ring + dot (delivered): the dot scales in with `springSnappy`. | Delivery is visible as the same "arrived" mark. |
| Voice recording | The mic button grows from 52 to 72 dp; rings pulse from it with radius driven by the input level (sampled at 30 Hz, smoothed). Slide left to cancel (the label follows the finger); slide up to the lock (a 40 dp track). | Shows that it is listening. |
| Incoming call | Four rings emanate from the avatar continuously (period 1.6 s, staggered). | The one screen where rings loop, because the phone is ringing. |
| Reaction | The reaction chip pops (`springSnappy`, scale 0.6 to 1); a light haptic plays. | |
| Swipe a message | The bubble follows the finger up to 72 dp; the icon of what will happen scales 0 to 1 at 0 to 64 dp; a haptic fires at the 64 dp threshold; the bubble springs back on release. | |
| Bottom bar | Only the indicator pill animates (width 32 to 64 dp, 200 ms) and the icon swaps outline to filled. The labels, the height and the positions never change. | "Never jumps or moves." |
| Game turn | The die tumbles (3 face changes over 450 ms, then a `springSnappy` settle); legal destinations get dashed rings; a token moves cell by cell (90 ms per cell). | Readable, countable moves. |

**Optional shader (API 33+ only).** On the opening and the incoming-call screen, an AGSL `RuntimeShader` may add a faint refraction to the ring field (amplitude at most 1.5 px). Below API 33 the plain Canvas rings are the design, not a fallback that looks broken.

### 5.3 Reduced motion

The app follows `Settings.Global.ANIMATOR_DURATION_SCALE == 0` (the system "Remove animations" setting) and its own Settings > Accessibility > Reduce motion switch.
- Rings are drawn static: three rings at fixed radii and alphas (0.5 / 0.3 / 0.15). On the call screen they do not loop.
- Slides and scales become 120 ms crossfades. Springs become `dampingRatio = 1f` (no overshoot).
- The die shows its result immediately; tokens jump to the destination with a 120 ms fade.
- Nothing that carries meaning is lost: arrival is still shown by the badge and the row order.

---

## 6. Haptics and sounds

**Haptics** (`View.performHapticFeedback`, respecting the system setting; constants marked API 30+ / 34+ fall back as shown):

| Event | Constant | Fallback |
|---|---|---|
| Send | `CONFIRM` (30+) | `KEYBOARD_TAP` |
| Long-press menu | `LONG_PRESS` | |
| Swipe-to-reply threshold | `GESTURE_THRESHOLD_ACTIVATE` (34+) | `CONTEXT_CLICK` |
| Reaction chosen | `VIRTUAL_KEY` | |
| Record start / lock | `CONTEXT_CLICK` / `CONFIRM` | |
| Error (failed send, wrong PIN) | `REJECT` (30+) | `LONG_PRESS` |
| Die roll | Three 12 ms ticks, 60 ms apart (`VibrationEffect.createWaveform`), then a `CONFIRM` | Skipped if no amplitude control |

**Sounds.** All are synthesised in-house (own work, released CC0 with the app, so no licence risk). They are generated by a script as short WAV and Opus files from these recipes:

| Sound | Recipe | Use |
|---|---|---|
| Arrival ("drop") | Sine partials at 880 Hz and 1320 Hz (second at -9 dB), 4 ms attack, 140 ms exponential decay, low-pass at 4 kHz | Incoming message in an open chat (off by default; notification sound otherwise) |
| Notification | Arrival plus a second drop a fifth higher, 120 ms later | Default message notification channel |
| Sent | 660 Hz sine, 60 ms, very soft (-18 dBFS) | Off by default |
| Ringtone | Two-note figure, 587 Hz then 784 Hz (180 ms each, 40 ms gap), soft attack, repeating every 2.4 s | Incoming call channel |
| Turn | Three ascending ticks (C5, E5, G5, 50 ms each) | "Your turn" in games |

Every channel is user-editable in Android notification settings. Notifications show no message text on the lock screen by default (`VISIBILITY_PRIVATE` with a public version that says "New message").

---

## 7. Components

### 7.1 Bottom bar (fixed metrics)

- Height **80 dp** plus the system navigation inset (the bar's background extends under the gesture area). Background `surface`, 1 dp `line` on top, no shadow.
- Four destinations, equal width: **Chats, Calls, Play, Assistant**. Labels are always shown (`labelSmall`); they are never hidden when inactive and never truncated (they wrap to two lines at large font scales, and the bar grows only in that case).
- Indicator pill 64 x 32 dp, radius 16, `primaryContainer`; active icon `onPrimaryContainer` (filled), inactive `text2` (outlined); active label `text`, inactive `text2`.
- Badge: a count pill 18 dp high, min width 18, `primaryFill`, with a 2 dp `surface` border, top end of the pill. The Play destination uses a 8 dp dot for "your turn".
- **Never hides on scroll, and never rises with the keyboard.** The bar consumes no IME insets; screens that type (chat list search) let the keyboard cover the bar. The scaffold applies `WindowInsets.ime` to the content only.
- Shown only on the four top-level screens. Conversations, calls, games and settings are full screen above it (no bar), with a predictive-back transition.

### 7.2 Top bars

- 64 dp, `bg` (no fill change on scroll; a hairline appears instead). Title `title`, or the wordmark ("App name", 24 sp, wght 650, wdth 114) on Chats.
- Chats top bar: wordmark, then search, then the profile avatar (32 dp) that opens the **You** sheet (profile, settings, devices, backup, vault).
- Conversation top bar: back, avatar 36, name (`titleSmall`) plus a status line (`caption`, `text2`): "Encrypted" always, then "online", "typing…" or nothing (last seen is hidden unless both people share it). Then video, voice and overflow.

### 7.3 Chat row

72 dp tall: avatar 52, a 14 dp gap, two lines. Line 1: name (`titleSmall`, ellipsis) and time (`meta`, `text3`; `primary` when unread). Line 2: preview (`bodySmall`, `text2`; `text` when unread), with leading glyphs at 15 dp (mic, die, timer) and the delivery glyph for your own last message, then trailing flags (pin, muted) and the unread pill (22 dp, `primaryFill`). Swipe left archives (with an undo snackbar); long-press selects. The arrival rings are drawn around the avatar (Section 5).

### 7.4 Status strip

Under the Chats top bar: 66 dp items (avatar 52 inside a 6 dp ring margin), "My status" first with a dashed `lineStrong` circle and a plus. Unseen status shows a 2.5 dp `primary` ring; seen shows a 1.2 dp `lineStrong` ring. It can be hidden from the overflow menu ("Hide status") because Stories drew objections (A17); it collapses to nothing, not to a placeholder.

### 7.5 Filter chips

A 32 dp chip row: All, Unread (count in `primary`), Groups, then the user's own folders (folder icon + name), then "+ Folder". Selected: `primaryContainer` without a border; others: 1 dp `lineStrong`. The row scrolls horizontally and stays below the status strip.

### 7.6 Bubbles and grouping

- No tails (A9). Padding 12 x 8 dp; radius 20; max width 80% of the thread (at most 480 dp on tablets).
- **Grouping:** consecutive messages from one sender within 3 minutes form a group. Inside a group the gap is 2 dp; between groups it is 12 dp. Joined corners on the sender's side are 6 dp: the first bubble has a 6 dp bottom-start (incoming) or bottom-end (outgoing) corner, middle bubbles have both sender-side corners at 6 dp, and the last has a 6 dp top corner.
- Incoming: `bubbleIn` (Day adds a 1 dp `line` border). Outgoing: `bubbleOut`. In groups, the sender's name (`caption`, wght 700, avatar `fg`) sits above the first incoming bubble, and a 28 dp avatar sits beside the last.
- Time and state sit inline at the end of the last line (`meta`, floated end, 10 dp from the text), inside the bubble. There is no separate status row.
- **Delivery state glyphs (14 dp), drawn shapes:** queued = a clock outline; sent = a hollow ring; delivered = a ring with a dot (the mark); read = a filled dot (only when both people have read receipts on); failed = a `danger` circle with "!" and the words "Not sent · Tap to retry" under the bubble.
- Date divider: a centred pill, `surface2`, `caption` `text3` ("Today", "Monday", "12 Dec").
- System lines (joined, key changed, timer set): centred `caption` `text2`, no pill. "Safety code changed" adds a "Check" text button.
- Edited: "edited" in `meta` before the time. Deleted: an italic `text3` line, "Message deleted", kept in place so replies stay in context (A16).

### 7.7 Reply, reactions, actions

- **Swipe a message**, on by default, with a Settings > Chats toggle (A5): to the right it is answered, to the left it is sent on, the same for every message, whoever wrote it; the threshold is 64 dp. A message that cannot be sent on (to be seen once, a poll, a call) does not move to the left; where nobody can write, nothing moves to the right.
- A **quote block** sits inside the replying bubble: radius 8, a 3 dp start rule (`bubbleOutMeta` on outgoing, the sender's avatar `fg` on incoming), the sender name (`caption`, wght 700) and one line of the quoted text. Tapping it scrolls to the original and highlights it with a `primaryContainer` wash that fades over 1.2 s.
- In the composer, a reply preview bar (56 dp) shows the same quote block with a close button.
- **Reactions:** a long-press opens the reaction bar above the bubble (six recent reactions plus "more", 44 dp targets) and an action sheet below: Reply, Copy, Forward, Pin, Edit (own messages, within 15 minutes), Delete, Info. Reaction chips hang 8 dp below the bubble's bottom edge at the end side: 22 dp tall, `surface`, 1 dp `line`, emoji plus count (`meta`). Tapping a chip shows who reacted. The reaction bar never appears beside the composer or the Send button (A10).

### 7.8 Composer

- The row is 52 dp plus 6 dp top and 10 dp bottom padding, on `bg`.
- Field: a pill, `surface`, 1 dp `line`. It holds Attach (`plus`, opening the attach sheet: Photo and video, Camera, Document, Voice, Location, Contact card, Game invite, Collection), the text area (grows to 6 lines, then scrolls; `body`), Emoji keyboard toggle and Camera.
- Trailing button: 52 dp `primaryFill`. It is the mic when the field is empty and Send (an up arrow) when it has text; the swap is a 120 ms crossfade plus rotate, and the button keeps its size and position.
- **Suggestions row** (on-device AI, optional): above the composer, a caption "Suggested on this phone" plus up to 3 chips. It appears only after an incoming message and only if smart replies are on; it never pushes the thread (it overlays the last 40 dp with a `bg` fade). Chips follow the language of the incoming message (English, Tamil or Tanglish).
- Offline: the composer stays usable and messages queue (clock glyph).

### 7.9 Voice note

- **The voice is spun into yarn** (`ui/Yarn.kt`), the same idea as the sign of somebody typing. Bubble width 250 dp. The play button is a bobbin (44 dp): as much yarn lies round it as is still to be heard, and it turns while it plays. Beside it lies the sound: what is to come as two loose strands, apart where it is loud and close where it is quiet; what was heard as one yarn, thick and thin in the same measure; between them the eye of the needle, which opens with the sound. Then a meta row with elapsed / total, a speed chip (1x, 1.5x, 2x, cycling) and "Show text" (on-device transcription; shows "Transcript may contain mistakes" under the text, A13).
- Tap or drag along the yarn to seek, also before the first play. Playback continues when leaving the chat: a 40 dp mini-player strip sits under the top bar of any screen (name, play/pause, speed, close). Consecutive voice notes play in sequence. The app remembers the resume position (A11).
- Recording: hold the mic to record; slide left to cancel (the yarn comes apart on the way); slide up to lock. While it records, two strands come from the mouth, open with the voice, are twisted into one yarn and wind onto a bobbin that grows. Paused, everything rests. Locked mode shows a timer, the yarn, pause/resume, a delete bin and send. Before sending, a locked recording can be played back (draft preview).
- Any sound file, sent or received, is drawn the same way. It comes without a measure of its loudness, so the phone listens through it once in the background (`ui/Loudness.kt`; of files longer than 8 minutes half a second out of every four) and keeps the result. In the large player the whole sound is a ring of yarn round the turning spool or the cover. Without movement ("Remove animations", or the app's own switch) the same pictures stand still and only the eye moves on.

### 7.10 Sheets, dialogs, buttons

- Bottom sheet: `surface`, top corners 28, a 36 x 4 dp handle in `lineStrong`, 20 dp side padding, max height 90%, `scrim` behind. Used for the invitation result, attach, the You sheet, message actions, game rules and the trade sheet.
- Dialog: only for destructive confirmation. `surface`, radius 28, title `title`, body `body`, actions at the end (text button plus a `danger` text or filled button).
- Buttons, all with pill radius and a 48 dp minimum touch target:

| Kind | Height | Fill / text | Use |
|---|---|---|---|
| Primary | 52 dp (36 dp small) | `primaryFill` / `onPrimaryFill`, `label` | One per screen |
| Tonal | 52 / 36 | `primaryContainer` / `onPrimaryContainer` | Second actions, Allow |
| Outlined row | 64+ dp | `surface`, 1 dp `line`, radius 20 | Choices with explanations (ways in) |
| Text | 44 dp | `primary` | Low emphasis |
| Danger | 52 dp | `danger` / `onDanger` | Delete, leave group |

  Pressed state: a 12% `text` overlay. Disabled: the whole button at 38% alpha.

### 7.11 Call controls

- **Incoming** (full screen, also the full-screen-intent activity on the lock screen): the caption "Incoming voice call · Encrypted" at the top, a 120 dp avatar centred in the ring field, the name (`display` at 32/38) plus "Contact is calling" in groups and "via <server>" (`caption`, `text3`). Bottom row: Decline (72 dp, `danger`), Message (56 dp, `surface2`, quick replies), Answer (72 dp, `success`), each with a `label` under it. Taps, not slides (easier for everyone, and accessible). On the lock screen the system call style notification (`CallStyle`) is used when full-screen intent is not allowed.
- **In call (voice):** the same ring field (rings respond to the remote speaker's level), name, timer (`meta`, `tnum`) and a network-quality line in words ("Good connection" / "Weak connection: audio only"). A bottom panel on `surface` with radius 28 at the top: Mute, Speaker / audio device (opens a device sheet), Video, More (add person, play a game together), and End (64 dp, `danger`), each 56 dp with labels.
- **Video:** the remote video is full bleed, with your own preview at 96 x 128 dp, radius 16, draggable to any corner. Controls auto-hide after 4 s and return on tap; they are never hidden while TalkBack is on.
- **PiP:** a 9:16 window showing the remote video (or the avatar with rings for voice), with actions Mute and End through `RemoteAction`. `setAutoEnterEnabled(true)` (API 31+); `enterPictureInPictureMode` from `onUserLeaveHint` below that.
- **Reconnecting:** the timer is replaced by "Reconnecting…"; the rings freeze and turn `text3`; after 30 s a "Call dropped. Call again" sheet appears.

- **Who speaks** (`calls/Voice.kt`): a voice is a thread here as well. Two strands twisted together open as wide as the voice is loud and run on with it, so the last seconds of speech can be seen going by; a calm line when it is quiet, gone when nobody speaks. In a call between two it lies above the buttons, in a group it runs out of the speaker's name and round their tile, for oneself round the own small picture. Measured on the phone from the sound itself, twenty times a second; nothing of it is sent.
- **Writing during a call** (`calls/CallWords.kt`), for whoever cannot speak: "Write to Contact" above the buttons turns the panel into a writing line with five ready answers. What is written stands over the picture in large words, as long as it takes to read (6 s and 70 ms a letter, at most 25 s), and all of it while the line is open. They are ordinary messages of the chat. Over a locked phone, the app's lock and in a hidden chat only "Something was written to you" is shown.

### 7.12 Media viewer

Black (`#000000`) in both schemes. The top bar overlays at a 40% scrim (back, sender, time, forward, overflow) and the caption overlays at the bottom. Swipe down to close (the image follows the finger and the background fades); pinch to zoom. Video uses a seek bar with a `primary` played portion and the same speed chip as voice notes.

### 7.13 Empty, loading, error, offline

- **Empty chats:** a static three-ring illustration (120 dp, `ring` at 0.15-0.5), "No one here yet" (`title`), "Invite someone to your circle. They join with your code." (`body`, `text2`) and a primary "Show my invitation" button that opens your QR. Same pattern for Calls ("No calls yet"), Play ("No games yet: start one from any chat") and Collections.
- **Loading:** no spinners on lists. Skeleton rows in `surface2` with a 1.2 s alpha pulse (0.6 to 1); static when reduced motion is on. Media placeholders show the blurhash of the image, never a grey box.
- **Offline:** a 36 dp banner under the top bar, `surface2`, `warn` text: "Offline. Messages will send when you are back." It is not dismissible and is removed automatically. It never covers content: content moves down once, without animation.
- **Server unreachable:** the same banner: "Cannot reach home-server.example. Trying again in 20 s" plus a "Retry now" text button.
- **Failed send:** as in Section 7.6. Failed media upload shows a ring progress that stops and turns `danger`, with "Tap to retry".
- **Error pages** (rare; for example an invitation that has expired) use the empty-state layout with a plain sentence of what happened and what to do: "This invitation has expired. Ask Host for a new one."

---

## 8. Screens

The phone base is 360 x 780 dp (the mock-ups); everything is checked at 320 dp width as well. Tablets and foldables are described in Section 8.12.

### 8.1 Onboarding: sign-in and permissions

Five screens at most to start a conversation (B1, B4). No tutorial carousel (B2). Value comes first: by step 3 the person can see who invited them and which server they are joining (B3).

| Step | Screen | Layout | Notes |
|---|---|---|---|
| O1 | **Opening and sign-in** (mock 01) | The ring field fills the top 60% (two sources, masked to fade before the text). The mark (40 dp), "App name" (`display`) and one line ("Messages that arrive only where they are meant to. A private circle on a server you trust.") sit at the bottom, near the thumb, and share one left edge. Below them: a primary button **Join with an invitation**, an outlined row **Restore from a backup** ("Your encrypted backup file and its recovery key") and an outlined row **Link as a second device** ("Scan a code shown on your phone or tablet"). Footer caption: "No phone number, email or Google account." | Each way is called sign-in in the copy. Opening an invitation link from outside the app skips straight to O2b. |
| O2 | **Join with an invitation** (mock 02) | The top 350 dp is the camera viewfinder (212 dp square, 40 dp rounded corner brackets in paper colour) with "Point at the invitation code, or paste the link". The camera permission is asked here, on tap, with its reason in the pre-dialog: "To read the invitation code. The camera is used only while this screen is open." If it is denied, the screen shows a paste field and "Choose an image of the code". | Camera is the first in-context permission (B10, B12). |
| O2b | **Invitation found** (sheet over O2) | The mark draws in; "Invitation found"; "Single use · expires in 6 days"; facts: From (the inviter's display name), Server (host name), Identity: "The server proved it is the one named in this invitation." (`success`, check glyph). Buttons: Continue / Scan a different code. If the certificate pin does not match: `danger` text "This server is not the one named in the invitation. Do not continue." and only "Scan a different code". | Plain words, no padlock (C1). |
| O3 | **Your name** | `headline` "How should your circle see you?"; the avatar preview (tap to add a photo, else a tonal monogram); a Display name field; a Handle field ("@" prefix, live availability check in words: "Available" / "Taken on this server"); caption "Your circle sees this. The server cannot read your messages." Primary: Continue. | Handle rules shown under the field before an error happens. |
| O4 | **Ready to receive** (mock 03) | `headline` plus "Each permission is asked once, with its reason. Change any of them later in Settings." Then rows (36 dp icon well, title, reason, action at the end): **Notifications** [Allow]; **Reliable delivery** [Allow] (battery optimisation exemption); **Calls on the lock screen** [Allow] (full-screen intent; on Android 14+ the system setting page opens if not granted). A section "Asked later, when you need them": **Microphone and camera** "Later", **Location** "Later", **Contacts** "Never: people join your circle by invitation." Each Allow becomes a `success` "Allowed" with a check, or "Not allowed · Open settings" (`text2`). Primary: **Continue**, always enabled. | Continue works whatever is chosen (no dark pattern). On Android 12 and below, Notifications shows "Allowed" without a prompt. |
| O5 | **Home (Chats)** with the inviter's chat open in the list, and their first message if one was attached to the invitation | | The arrival rings play on that row. |

**Restore from a backup:** choose the file (Storage Access Framework), then enter the recovery key (grouped input: 8 groups of 4 characters with auto-advance; paste is accepted), then "Restoring… 1,204 messages" with a ring progress, then O4. A wrong key gives "That key does not open this backup. Check each group." The key is never shown in full in any log or screenshot (`FLAG_SECURE`).

**Link as a second device:** this device shows a QR and a 6-word code; the primary device scans it (Settings > Devices > Link a device) and both show the same 6 words to confirm; then "Copying your chats…" with progress, then O4.

**Later moments:**
- *Recovery key:* after the first conversation (not during joining), a card at the top of Chats: "Make a recovery key, so you can restore your chats on a new phone." The key screen says in bold: "No one from App name or your server will ever ask for this key." (B9). Copy and Save-to-file are offered; the screen uses `FLAG_SECURE`.
- *Microphone:* the first hold on the mic opens a pre-dialog ("To record voice notes. Nothing is recorded until you hold the button."), then the system dialog. Calls ask for microphone (and camera for video) on the first call.
- *Location:* asked only from Attach > Location: "To share where you are, only in this chat, only when you send it." Live location duration choices are 15 min, 1 h and 8 h.
- If a call arrives before lock-screen calls are allowed, a heads-up notification is used, and the next time the app opens a card says "You missed a call on the lock screen. Allow full-screen calls?"
- *Delivery check:* if no push has arrived for 24 h while the app was closed and the battery exemption is off, a card explains this and links to the device-specific steps (dontkillmyapp, B15).

### 8.2 Chats (mock 04)

Top bar (wordmark, search, avatar), then the status strip, filter chips, list and the new-chat FAB (56 dp, radius 18, `primaryContainer`, 16 dp from the end and 16 dp above the bar). The FAB opens: New chat, New group, Temporary chat, Show my invitation, Scan an invitation. The list order is pinned first, then by last activity. Archived chats sit in a row at the top of the list, "Archived (n)", shown only if any exist.

Search: a full-screen overlay over Chats (the bar stays). Results are grouped into Chats, Messages (text matched with `primary` bold, the sender and date) and Media / Links / Files (filter chips). Search runs locally on the encrypted database.

Temporary chats: the row shows a timer glyph and "Messages go after 24 hours". Inside, a thin `warn` hairline runs under the top bar and the status line reads "Temporary · 24 hours".

### 8.3 Conversation (mock 05)

Top bar, thread, suggestions (optional) and composer. The thread starts at the bottom. Pinned messages show as a 44 dp strip under the top bar ("Pinned: Sunday lunch at one?" plus a count); tap to jump. Typing shows a three-dot bubble at the end of the thread (dots in `text3`, phased pulse; static dots with reduced motion) and "typing…" in the top bar status line.

Header tap opens **Chat info**: avatar 96, name, handle, "Encrypted. Check safety code"; Media, Links and Files; Collections shared with this chat; disappearing messages; mute; notifications; Block / Report to the host; Delete chat. **Check safety code** screen: "Check this together so no one can pretend to be Contact, not even the server." (C2). A QR of your code, a "Scan theirs" button, and a fallback of 6 groups of 5 digits for a call or in person (C3). After a successful scan: "Checked on 23 Dec" (`success`), shown in chat info only, with no badge in the chat list.

Groups: the header shows the group avatar and "Encrypted · 6 members". Messages show sender names and avatars (Section 7.6). Mentions are `primary` bold, and the Unread filter has an "@ you" chip when mentions exist.

**Note to self** (`ui/Notes.kt`): a chat has two sides, so its messages hang left and right of a thread; here there is one side, and everything kept is woven into one long cloth. The cloth lies under the top bar (90 dp; 34 dp while typing and on low screens). Every note is one row, in the colour *and* the weave of its kind: words plain in one's own dye, links slanting in Woad, pictures nearly closed in Plum, sound in waves in Rose, files in blocks in Moss, cards in bands in Marigold. The newest row is at the edge, right of it wait the bare threads and the shuttle; a new note is woven in by the shuttle (560 ms). The cloth runs along with the list, a line under it shows which part is on screen, and pulling it runs through the notes with a small tick for every one. Below it choices: Not done, Done, Pinned, the kinds, the tags (`#word`). Each note is a patch on `surface`, sewn on with small stitches in the colour of its kind; a new one is sewn once round. The ring on the thread beside it is a knot: one touch ties it off, a thread runs through the words and the stitches fade. A reminder stands at its foot. Ways in: the chat list, "You", "New chat", the actions of every message, Android's share sheet, a long press on the app's sign.

### 8.4 Calls tab

A list of call rows (72 dp): avatar, name, a line with a direction glyph (incoming, outgoing, missed in `danger` plus the word "Missed"), type and time, and a trailing call-back button (voice or video icon, 48 dp target). The top has a "New call" FAB (same metrics as the chats FAB) that opens a contact picker with group call options. An empty state is described in Section 7.13.

### 8.5 Incoming call (mock 06)

As specified in Section 7.11. On a locked phone the screen shows over the lock screen with the same layout, and the Message action asks to unlock first.

### 8.6 Play

**Play tab:** "Your turn" first (cards for active games where it is your move: game glyph, chat name, "Your turn · since 9:12"), then "Waiting for others", then "Start a game" (three game tiles, each a 2:1 card with the game's own vector emblem and one line). A game always belongs to a chat: starting a game asks which chat, and posts an invitation card in that chat ("Homeward · 4 players · Join"). Games can be played during a call (the call shrinks to a 56 dp floating head showing rings when someone speaks).

**Shared table rules** (D2-D6): no ads, no purchases, no countdown timers unless the room creator sets one ("No timer" is the default), one "Your turn" notification per turn (sound "Turn"), Resign / End game in the overflow, a Rules sheet that peeks 56 dp above the bottom so rules and board can be seen together, and an in-game chat button that opens the chat as a sheet (the board remains visible above it). The server is authoritative; a reconnect shows "Back in the game" and replays the missed moves at 2x speed (an instant jump with reduced motion). Every player is shown by **shape + colour + name**: p1 circle, p2 square, p3 triangle, p4 diamond.

**Homeward (race game; mock 07).** An original circular board, not the Ludo cross. A ring track of 40 cells (outer radius 150 dp, inner radius 122 dp on a 328 dp board) with four gate cells (cells 0, 10, 20 and 30, filled with the player colour), four safe cells (5, 15, 25 and 35, marked with a diamond outline in `text3` on `surface3`), and four home lanes of five circles running from each gate to the centre well (44 dp circle). Tokens are 22 dp shapes with a 2.2 dp `surface` outline; stacked tokens fan out 6 dp. Legal destinations get a 2 dp dashed `primary` ring around the token and a 12 dp ring on the target cell. Above the board are player chips in a 2 x 2 grid (34 dp tall: shape, name, "2 home"; the player whose turn it is gets a 2 dp `primary` border). Below the board is a turn card: a 52 dp die drawn with pips, "You rolled 5", a one-line hint, and buttons "Other piece" (tonal) / "Move here" (primary). Tapping a token or a target also moves. TalkBack reads "Your circle piece 2, cell 17, can move to cell 22".

**The board comes first.** On a phone held upright the board gets the width of the phone. If it would not fit above the full controls, and always during a call, the controls are the slim ones: the die, whose turn it is and the stitches of patience share one card (56 dp), with the row for the thumb under it (52 dp). During a call the live pictures stand above the board and share the height that is left, never lower than 112 dp. A touch makes one face wide, and higher by at most a sixth of the board; a second touch, or one's own turn, gives that back. The line for news takes room only while it says something. Tests: `TableRoomTest.theBoardComesFirst*` measure it on five sizes of phone.

**Shades (colour-matching card game).** Cards are 64 x 96 dp at rest in the hand and 88 x 132 dp for the centre discard; radius 10, `surface` face, 1 dp `line`. The face shows a large centre numeral (`display`, `tnum`) in the suit colour, corner index numerals and a **suit glyph** (Ink = ring, Marigold = square, Leaf = triangle, Rose = diamond; drawn shapes, D1) in two corners and as a watermark behind the numeral. Action cards use original glyphs: Skip (a ring with a slash), Turn-around (two arcs with arrowheads), Draw two (two offset card outlines with "+2"), and Any colour (a circle quartered into the four suit glyphs). The back is `primaryFill` with concentric rings in `onPrimaryFill` at 15%. The hand is a fan along a 600 dp radius arc at the bottom; playable cards rise 12 dp, unplayable ones dim to 60%. The table shows the draw pile, the discard and opponents as avatars around the top with card counts. The call button reads **"Last card!"** (a 52 dp tonal button that appears with one card left). Colour choice after an Any colour card is a 4-option sheet with shape + name.

### 8.7 Assistant

- **Header:** "Assistant" (`headline`) and a status line "Runs on this phone · nothing leaves it" (`caption`, `success`), plus a model chip (for example "Gemini Nano" or "Small model 1.2 GB") that opens the model settings. If no model is installed: an empty state that explains the download size and requires Wi-Fi by default.
- **Language chips:** English · தமிழ் · Tanglish (the reply language; input can be any of them).
- **Quick actions** (2 x 2 cards, 88 dp tall, `surface`, radius 20): Summarise unread, Translate a message, Rewrite my text, Draft a reply.
- **Conversation:** the user's prompts are right-aligned `surface2` blocks. The assistant's answers are **not bubbles**: they are notes on `surface` with a 3 dp `primary` start rule and the mark at 16 dp. This keeps it visibly different from a person. Answers end with actions (Copy, Insert in chat, Shorter, Tamil / English / Tanglish).
- **Privacy rule (visible):** the assistant reads a chat only when invoked from inside it (Chat overflow > "Ask about this chat", or long-press message > "Summarise / Translate / Rewrite"). In that case a chip shows the scope: "Reading: Family group, last 50 messages". Nothing is indexed in the background unless the user turns on "Let the assistant search my chats" (off by default).
- Voice input: a mic button in the prompt field with on-device transcription where supported; otherwise the button is hidden, never shown disabled.

### 8.8 Settings and the You sheet

**You sheet** (from the avatar): profile card (avatar, name, handle, "Edit"), then rows: Settings, Devices, Backup, **Vault**, Show my invitation, Help. **Settings** is a grouped list on `bg` with `surface` group cards (radius 20, 56 dp rows with a 1 dp `line` between):
1. **Privacy** (first): Read receipts; Last seen and online; Typing indicator; Profile photo visible to; Screen security (block screenshots, on for vault and recovery screens always); Link previews (off / from this phone only); Blocked.
2. **Chats:** Theme (System / Day / Night); Text size preview; Swipe messages; Enter to send; Media auto-download (Wi-Fi only by default); Chat backup.
3. **Notifications:** per channel, lock-screen content (Hide text by default), in-app sounds.
4. **Calls:** Relay calls through the server (hides IP address; on by default); Lock-screen calls (shows the permission state and an "Open settings" link).
5. **Delivery:** connection status in words ("Connected to home-server.example"), Reliable delivery (permission state), "Check delivery" test (sends a test push to itself).
6. **Assistant:** model, languages, smart replies, chat search permission.
7. **Accessibility:** Reduce motion; Larger touch targets (raises minimums to 56 dp); Always show voice transcripts.
8. **Devices:** this phone plus linked devices (name, last active, Unlink).
9. **About:** version, open-source licences, server and protocol information.
Every toggle row has a one-line explanation under its label.

### 8.9 Vault (mock 08)

- **Entry:** the You sheet > Vault, and optionally a concealed entry (Settings > Vault > "Open by long-pressing the wordmark"). The concealed entry is described honestly in Settings: "This hides the way in. It does not add encryption."
- **Lock screen:** close (X) at the top start and "Hidden from recents" (`caption`) at the top end; four half-rings rising from a dot (the mark's language, static); "Vault" (`headline`); "Enter your vault PIN"; six PIN dots (14 dp, `lineStrong` outline, filled `primary`); a 3 x 4 keypad of 76 dp circular keys (`surface`, `keypad` style, gaps 12 x 28) with Fingerprint (if enrolled and enabled) and Backspace in the bottom corners. Footer: "Locks again the moment you leave. Forgot the PIN? The vault cannot be opened without it." A wrong PIN shakes the dots horizontally (3 cycles, 8 dp, 300 ms; a colour change only with reduced motion), plays `REJECT` and shows "Wrong PIN · 4 tries left before a 1-minute wait".
- **Inside:** `FLAG_SECURE`, never in recents, locks on `ON_STOP` and after 1 minute idle. Top bar "Vault" with search, add and lock-now. Tabs as chips: All, Photos and videos, Documents, Notes, plus folders. Content is a grid of 3 columns of square thumbnails (decrypted in memory only) or a list for documents and notes. Import (from the system picker, with "Delete the original after import?" as a separate explicit choice) and Export (re-encrypted file or plain copy, the plain copy with a warning).
- **Decoy PIN** (optional, off by default): a second PIN opens a separate, ordinary-looking vault. Settings wording: "A second PIN opens a different vault. Use it if someone makes you open the app. This hides; it is not stronger encryption."
- **Secure delete:** the dialog reads "Delete for good? The file is removed from the vault and its key is destroyed." (`danger`).

### 8.10 Status, collections, contacts

- **Status viewer:** full screen, segmented progress at the top (2 dp segments, `text` on a scrim), the poster's name and time, swipe sideways between people, and a reply field at the bottom. The reply opens the 1:1 chat with a quote; reactions are not placed next to the reply box (A10).
- **Shared collections** (lists, photos and links kept together by a chat): a grid of cards (radius 20) with a title, the item count and the contributing avatars. Inside: a list with checkboxes for list-type collections.
- **Contacts:** an A-Z list (A6) with section letters (`labelSmall` `primary`), labels as chips (Family, Work, custom), and groups of contacts. There is no phone-book import, because there are no phone numbers.

### 8.11 Notifications

Messaging style (`MessagingStyle`) with the person's avatar (generated bitmap from the monogram), inline Reply and Mark as read. The small icon is `icon/mark_24.svg`, the accent colour `primary`, and the call channel uses `CallStyle`. The lock screen shows "New message" with no sender text unless the user chose otherwise.

### 8.12 Tablets and foldables

Window size classes (Material 3 adaptive):
- **Compact (< 600 dp):** the phone layout.
- **Medium (600-839 dp):** a **NavigationRail** (80 dp wide, `surface`, `line` on its end edge) with the same four destinations and labels. The FAB moves to the top of the rail and the profile avatar to the bottom. With the phone layout otherwise, list and detail are shown one at a time, or side by side in landscape (list 360 dp).
- **Expanded (840 dp and wider):** rail + list pane (360 dp) + detail pane (the rest; bubbles at most 480 dp wide). An empty detail pane shows the static ring illustration and "Choose a chat".
- **Foldables:** in book posture the panes split exactly at the hinge (`WindowInfoTracker` / `FoldingFeature`). In table-top posture during a video call, video sits in the top half and controls in the bottom half; in games, the board is on top and the hand or turn card below.
- **Games on tablets:** the board on the left (square, up to 640 dp) and the chat or rules on the right.
- The rail, like the bar, never hides and never moves.

---

## 9. Copy and naming in samples

- No personal names or usernames anywhere, including samples, tests and screenshots: use Contact, Host, Guest, Neighbour, Family group, Weekend group, "You". The server sample is `home-server.example`.
- The voice is plain, warm and short. Say what happened and what to do. No "Oops", no exclamation marks in errors, and no hype.
- Tamil copy is written natively, not machine-translated, before release. Tanglish is not used in interface copy, only in user content and assistant replies.

---

## 10. Accessibility rules

1. Contrast: as measured in Section 2.2. Any new token pair needs a measurement before it ships.
2. Touch targets are at least 48 x 48 dp (56 with "Larger touch targets").
3. Font scale up to 2.0: rows grow in height and never clip; the bottom bar labels wrap rather than shrink; bubbles reflow; the keypad keys stay 76 dp but the numerals scale down to fit.
4. TalkBack: every icon button has a label ("Voice call", not "phone icon"). A bubble is one node, read as: sender, text, time, state ("Delivered") and reactions ("2 reactions: thumbs up"). Swipe to reply has a custom action "Reply"; the long-press menu items are custom actions. Voice notes expose play and seek and read their duration. Game boards expose each token and legal move as an action.
5. Colour is never the only cue: delivery glyphs differ in shape, players and suits have shapes, "Missed" calls say "Missed", and the offline banner says "Offline".
6. Reduced motion is fully specified (Section 5.3), including the call screen.
7. Language: set `Locale` spans for Tamil text so TalkBack uses the Tamil voice; the assistant's Tamil answers are marked the same way.
8. Haptics and sounds respect the system settings and can be turned off in the app.
9. Captions are on by default for voice note transcripts when "Always show voice transcripts" is on, and there is a per-message "Show text" otherwise.

---

## 11. Landing page (GitHub Pages)

**Concept: "Two rings meet."** A single static page with no frameworks: HTML, CSS and one small script. Light and dark follow `prefers-color-scheme`; the Day and Night tokens are the same as the app's.

1. **Hero:** a full-viewport Canvas 2D ring field: two sources emitting hairline rings. As the visitor scrolls the first screen, the sources drift together and merge into the mark. The words: "App name" (`display`, set larger: clamp 48-96 px), "A private messenger for the people you know. On a server you trust." and two buttons: "Get the app" (APK and F-Droid or Play links when they exist) and "Host your circle". With reduced motion, the field is static and already merged.
2. **Three ways in:** three columns with line drawings: invitation QR, backup file plus key, second device.
3. **What the server never sees:** a two-column list in plain words: what the server sees (that you have an account, when you connect) and what it cannot (your messages, calls, photos, contacts, vault). No padlock art (C1).
4. **Arrive, listen, play:** three panels with real app screenshots (captured headless from the app, never hand shots): voice notes with "Show text", a call with rings, Homeward.
5. **Assistant on your phone:** English · தமிழ் · Tanglish, set in Anek Tamil, showing a real Tamil sentence.
6. **Host your circle:** a one-command server set-up, shown as a GUI walkthrough with screenshots; the command appears only as an alternative.
7. **FAQ and licences.** The footer has open-source licences, the font credit (Anek Tamil, OFL) and "No trackers on this page" (true: no analytics, no third-party requests, fonts self-hosted as a WOFF2 subset).

Budget: under 300 KB before screenshots. Every URL is relative (project sub-path). There is a social card image 1200 x 630 (the merged rings on indigo).

---

## 12. Assets and licences

| Asset | Source | Licence | Where |
|---|---|---|---|
| Anek Tamil variable font | github.com/google/fonts `ofl/anektamil` (official Google Fonts repository), downloaded 23 Dec 2026 | SIL OFL 1.1 | `fonts/AnekTamil[wdth,wght].ttf`, `fonts/OFL.txt`, `fonts/METADATA.pb` |
| Material Symbols Rounded | Google, via Android Studio Vector Asset or the `material-symbols` repository | Apache 2.0 | Not downloaded here; imported by the build |
| App icon, mark, rings, game boards, cards, avatars | Own work (this design) | Owned by the project; may be released with the app's licence | `icon/`, specs here |
| Sounds | Synthesised from the recipes in Section 6 | Own work, CC0 | Generated by the build's script |
| Mock-ups | Own work | Reference only | `mock/` |

---

## 13. Icon

`icon/` holds: `app_icon.svg` (the full icon for the store, legacy and landing page), `ic_background.svg` (flat indigo `#2B3A9E` with two faint rings), `ic_foreground.svg` (paper `#F3F1EB` open ring, dot and outer ripple arc, inside the 66 dp safe zone: maximum radius 32.75 dp), `ic_monochrome.svg` (the same geometry, single colour, for themed icons), `mark_24.svg` (the notification and in-app mark: ring + dot, 2.4 dp stroke) and `icon-preview.png` (a render at 192, 48 and 24 px on Day and Night, plus the themed icon). All paths are simple arcs, circles and rectangles with round caps; strokes convert directly to `strokeWidth` / `strokeLineCap` in vector drawables. The opacity on the outer arc becomes `strokeAlpha="0.6"`.

---

## 14. Verification

Checked:
- WCAG contrast for every token pair in Section 2.2, the avatar pairs and the game colours, by script (`tokens.json`).
- The font file's axes, Tamil coverage, `tnum`, the rupee sign and its vertical metrics.
- Mock-ups rendered headless (Chrome headless shell with a temporary profile) at 2x, inspected in both schemes, and revised twice. Fixed: the opening ring field was hidden by a class clash; the rings crossed the wordmark and are now masked; avatar sigils read as letters and were replaced by monograms; the call avatar was off centre; the permissions and conversation screens overflowed.
- The icon rendered at 192, 48, 24 and 16 px on light and dark.

Not checked:
- Anything on a real device or emulator (no emulator was started, by instruction), including the Compose variable-font rendering of Tamil and `elegantTextHeight` behaviour.
- TalkBack, font scale 2.0 and 320 dp layouts, which are specified but not rendered.
- Colour-blind simulation of the game colours (shapes carry the meaning).
- The Shades table, settings, assistant, calls list, in-call, media viewer and tablet layouts, which are specified in words but not mocked.
- Motion, which is specified but not prototyped; sounds are recipes, not files.
- No independent juror has reviewed this yet.
