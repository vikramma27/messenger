# Promotion films

Upright films (1080 x 1920) for the short-video apps, and the clip of the front page. Everything is code: every picture is drawn by a page of
`films/` with the toolbox `kit.js`, every sound is computed by `sound.py`, every spoken line comes from an open voice model on GitHub's free
computers (`voice.py`, lines in `lines/`). No recorded material, no bought material, no other tool.

| With speech | What it is |
|---|---|
| trailer, guess, number, doodle, receipt, group, nature, night, final, product | ten films, spoken lines in `lines/NAME.json` |

| With sound effects only | What it is |
|---|---|
| struck | words that are struck out |
| loop | a cloth knits itself and is pulled apart; begins again where it ends |
| arcade | an old arcade game |
| machine | a chain reaction |
| oneline | one single line |
| silent | a silent film |
| emblem | the sign is sewn, 440 stitches |
| zoom | always further in, until one is back at the beginning |

To film: write the names, one per line, into `promo/RENDER` on the branch `promo` (`front` is the front page) and push. The workflow `Promo`
leaves each film as an artifact `promo-NAME`. To look at single moments on one's own computer:
`node record.mjs promo/films/zoom.html OUTFOLDER 1080x1920 --still 0,4.5,9` (from this folder; needs Chrome or Edge).

Only what the app really does may be claimed; no real people, no other brands.
