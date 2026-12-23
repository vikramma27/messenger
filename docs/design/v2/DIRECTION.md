# v2 direction: Loom

23 December 2026. Replaces "Still water" (v1) as the visual language. Finding ids refer to `../RESEARCH.md` (A-E: v1 research; F-M: v2 research, Section 3).

## The problem with v1

Still water was correct and quiet: rings on limestone, ink-blue accents, a standard list, bubbles and a tab bar. Nothing in it would make someone show the app to a friend. The user asked for the most unique, immersive and impressive design that can be reached, without losing a grandparent's ability to read and answer within seconds.

## Three directions

**1. Folded post.** Every surface is paper that folds. A conversation unfolds like a letter; messages are slips; scheduled messages are sealed envelopes that open at their time; the vault is a letter with a wax seal. Shaders light the folds. *For:* very tactile, a strong story for scheduled messages. *Against:* skeuomorphism ages fast; fold transitions slow down the most frequent action (people praise speed above all, A1); letters, envelopes and seals are the stock metaphors of mail apps; folded light needs a shader on every screen (battery, and a weak fallback below Android 13).

**2. Poster type.** Material 3 Expressive pushed to the edge: giant variable type, names set across the screen with the width axis, colour blocks per chat, shapes that morph. *For:* bold and current; Google reports faster spotting of key elements and equal performance for users over 45 (G1). *Against:* Google's own studies found that dropping labels and loosening layouts lowered usability (G2); readers call the style cartoonish (G3); giant type breaks first at 200 percent font scale (L3); it looks like every other 2025 Android app.

**3. Loom (chosen).** Every conversation is a thread in its own dye. The thread runs down the edge of the chat; messages are tied to it; the part below NOW is dashed and holds the scheduled messages; a new message plucks the thread with a short pitched sound. Everyday pages are paper and ink and stay calm; the big moments (welcome, an incoming call, the vault) are dyed cloth with a woven texture, and in them the thread becomes a real twisted cord. The mark is an overhand knot tied in a running thread.

## Why Loom

- **One idea explains every screen.** Thread = conversation, knot = tie or unread, dashed thread = future, cord = moment, cloth = the chat's colour at full strength. Scheduling (new today), live location (a route is a thread), voice notes (a vibrating string), games (the Homeward track is a closed loop of thread) and calls (two cords that meet) all come from the same object. That coherence is what makes it feel designed rather than assembled.
- **Unique without being exotic.** No messenger draws its conversation as a thread, ties messages to it or draws the future (no evidence of one was found; see "Where no evidence was found"). Bubbles stay left and right, the list stays a list, and labels stay on the bar, because familiar structure is what older users need (L1, L2) and what WhatsApp's users defended when it was changed (A6, A7).
- **The immersion is in the senses, where awards go.** Apple's 2024-2025 winners were praised for sounds, haptics and physical feedback (F1-F3). Loom's pluck is a sound, a haptic and a motion with one cause. The guidance against overuse (I1, I2) is built in: plucks sound only in the open chat, each effect is short, and each has its own switch.
- **Per-chat colour is wanted (H1, H2); Loom makes it structural.** The chat's dye is its thread, its knots and, at an incoming call, the whole screen. Eight dyes were solved in OKLCH so every role meets WCAG AA in both themes (178 pairs measured, none fail).
- **Scheduling becomes visible, not hidden.** WhatsApp shipped scheduled messages in November 2026 (J1); the best existing pattern keeps a dashed pending message inline (J2), the worst hides it behind a menu (J3, J4). Loom puts it on the dashed future of the thread, where it cannot be forgotten.
- **Calm where it counts.** Chrome is ink on paper with one accent in play at a time: the chat's dye. This answers the user's rejection of both calm-analytics plainness and neon, glass and glow: the drama comes from colour fields, cords and type, not from effects.
- **Buildable.** Threads and cords are Canvas paths; cloth is one AGSL shader (Android 13+) with a tiled-pattern fallback; no bitmaps are bundled; nothing animates while a chat is idle.

## What was taken from the other two

From Poster type: the width axis of Anek Tamil for names and moments (display at wdth 122-125), clamped back to 100 at large font scales. From Folded post: the paper panel that rises over a dyed field (the welcome, call and vault screens use cloth above paper).

## Risks accepted

- The drawn mark in onboarding rests on weak evidence (M1, M2); a photo or the generated stroke can replace it in one tap.
- The knot gesture (vault) and "slide the knot" (call) are always paired with buttons and TalkBack actions.
- Photographs in the mock-ups are vector stand-ins; the design does not depend on them.
