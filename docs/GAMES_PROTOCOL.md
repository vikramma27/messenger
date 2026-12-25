# Games protocol (words, beads, ludo, vannam)

Server-authoritative. The client contains no rules: it draws `View`, offers exactly the entries in `legal`, and sends one action JSON per tap. Seats are numbers `0..n-1`; spectators use seat `-1` (their `legal` is always `[]`). All JSON below is what `View(seat)` marshals and what `Apply(seat, action)` accepts.

## Common

View header, identical in all games:

| key | meaning |
|---|---|
| `kind` | `"words"` (Hushword), `"beads"` (Beadfall), `"ludo"` (Homeward) or `"vannam"` (Shades); `"words4"` while two play Hushword with four words (section 3b) |
| `turn` | seat that must act now, `-1` when over (words: everybody plays at once, so it is the viewer's own seat while they can still guess) |
| `phase` | game specific, see below; `"over"` at the end |
| `seat` | the viewer (`-1` spectator) |
| `players` | array indexed by seat, each has `seat` and `out` (true after leaving or giving up) plus public status |
| `legal` | actions this viewer may send right now; send an entry back as the action (add the extra fields named below). `[]` when it is not your move |
| `result` | `null`, or `{"winner":seat,"ranks":[seats best first],"scores":[by seat]}` (`scores` only in vannam). Words and beads add `"places":[by seat, 1 is best, ties share]` and `"winners":[seats]`; `winner` is `-1` and `winners` empty for a draw or a word that nobody found in six |

**Twist or plain rules.** All games have a twist, most of them helpers too, which the host can switch off in the lobby (`op` `set` with `{"twist":false}`; the room shows `twist`). Plain rules are exactly the classic ones; the fields named "twist" below are then missing or empty.

**Hints are personal.** Some fields only help the person who reads them: `fit` and the lamp in `words`, `risk` in `beads`, `danger` and `catches` in `ludo`. The app shows them only if that person has turned hints on (`gameHints`, off when the app is new, kept on the phone, never sent). Nobody else's screen changes. The twist is a rule and therefore the same for the whole table.

**Head to head.** When a game ends, the service counts it for each pair of people at the table (not for computer players): whoever won has beaten everybody who did not; two winners, or a table without one, are a draw. In a room view before the start and after the end, `duels` holds the score with each other person in this game: `{"with":"<account>","kind":"beads","won":7,"lost":4,"drawn":1,"past":"wwlwd…"}`, told from the reader's side; `past` has the last 20 results, the newest at the end. `GET /v1/duels` gives all scores of the account. Both rows are written together, so both phones always show the same numbers.

Errors (codes, no text): `unknown_word` (words: not in the list, costs nothing), `not_your_turn`, `illegal_action` (rules refuse it), `bad_action` (malformed JSON or missing/wrong-typed field), `game_over`. A refused action never changes state. `Event` = `{"type","seat","data"}`; `seat` is the acting seat (`-1` = none). Events carry no hidden information.

Timeouts and bots call `Auto(seat)`. The host picks a turn timer: none, or 10, 15, 30 or 60 seconds. Without one nobody is hurried; after a day of waiting the others may nudge and the host may let the app play that turn. With one, at a table with two or more people, the app moves for a person whose time is up, and after three in a row plays for them at once until they move again; somebody who is offline is waited for two minutes. A person alone against the app is never hurried. In `words` each person has the time for each guess on their own. After a rematch the next seat begins. `Forfeit(seat)` removes a seat that left.

---

## 1. Ludo (`"ludo"`, 2-4 seats)

Rules: a token leaves its base only with a six; a six gives another roll, the third six in a row ends the turn (it is not played); landing on exactly one opposing token sends it back, except on safe squares; two or more tokens together are never sent back and block nobody; the centre needs the exact number; the first with all four home wins, the others play on for the places.

Twist, "patience": a roll that moves nothing earns a stitch (at most three). Three stitches buy one roll of a chosen number, offered as `choose` for every number that moves something (never the third six). Helpers: `catches` and `danger` on each move.

Phases: `roll`, `move`, `over`.

```json
{"kind":"ludo","turn":1,"phase":"move","seat":1,"dice":4,"sixes":0,"twist":true,
 "safe":[0,8,13,21,26,34,39,47],
 "players":[{"seat":0,"corner":0,"start":0,"tokens":[-1,5,-1,20],"ring":[-1,5,-1,20],
             "home":0,"out":false,"finished":false,"rank":0,"stitches":2}, ...],
 "legal":[{"type":"move","token":1,"to":9,"catches":-1,"danger":[2,5]}],"result":null}
```

* Ring = 52 squares `0..51` (clockwise). `players[i].corner` is the board corner (0-3); `start = corner*13` is the ring square where that seat's tokens enter. With 2 seats the corners are 0 and 2.
* `tokens[t]`: `-1` base, `0..50` steps from own start (ring square `(start+p)%52`), `51..55` home column squares, `56` home. `ring[t]` is the ring square of the token, or `-1` when in base or in the home column. Draw home-column squares from `tokens`.
* `safe` = the 8 safe squares (starts and the star 8 after each start). `dice` is the last roll (0 before the first); `sixes` the current run of sixes.
* `rank` 1-based finishing order, 0 while still playing; `home` = number of tokens already home.

Actions: `{"type":"roll"}` (legal in `roll`), `{"type":"move","token":0-3}` (legal in `move`; `legal` lists each movable token with its target `to`, the seat it would send back in `catches` (`-1` none) and in `danger` the numbers with which an opponent could send it back on the next roll), `{"type":"choose","dice":1-6}` (legal in `roll` with three stitches).

Events (`seat` = mover): `choose {dice}` (followed by `roll`); `stitch {count}`; `roll {dice}`; `tripleSix` (turn forfeited); `noMove {dice}` (turn passes automatically); `move {token,from,to,ring}`; `capture {victim,token}` (seat of the captured token and its index; it is now `-1`); `home {token}`; `finish {rank}`; `forfeit`; `gameOver {ranks}`. After `move`, an extra roll shows as `turn` unchanged with `phase:"roll"`.

---

## 2. Vannam (`"vannam"`, 2-6 seats)

Phases: `play` (may play a card or draw), `drawn` (just drew one card: play it if allowed, or pass), `over`.

Cards: stable ids `0..107`, with the twist `0..123`. Card JSON (used everywhere): `{"id":9,"suit":"kaavi","kind":"num","value":5}`; `suit` is one of `kaavi` (brick red), `manjal` (yellow), `pachai` (green), `neelam` (blue), or `""` for wilds. `kind`: `num` (with `value` 0-9), `pause`, `turn`, `take2`, `any`, `any4`; with the twist also `xray` (two of each suit), `gift` and `trade` (one of each suit).

```json
{"kind":"vannam","turn":0,"phase":"play","seat":0,"dir":1,"suit":"manjal",
 "top":{"id":34,"suit":"manjal","kind":"num","value":5},"drawCount":57,"discardCount":3,
 "hand":[{"id":3,...},...],"drawn":-1,"catch":-1,
 "players":[{"seat":0,"count":7,"out":false,"last":false,"catchable":false},...],
 "legal":[{"type":"play","card":3,"leavesOne":false},
          {"type":"play","card":100,"leavesOne":false,"suits":["kaavi","manjal","pachai","neelam"]},
          {"type":"draw"}],"result":null}
```

* `hand` is only the viewer's hand (empty for spectators); other seats show `count`. The draw pile order is never sent. `suit` = colour in force (after a wild it is the chosen colour). `dir` is `1` or `-1`. `drawn` = the card id just drawn (only for the seat on turn, `-1` otherwise).
* **Twist** (`twist` in the view says which deck this match has). `xray`: a random card of another player, one not yet seen if there is one, turns its face to whoever played it. `gift`: a card of one's own choice goes into another hand. `trade`: both hands change places. All three have a suit, lie on their suit or on their own kind, and count 20 points.
* `players[i].open` (twist) = the cards of seat `i` that the viewer has seen, by an xray or because they gave it away. Everything else stays a number. What was seen stays seen until the card is played or comes into the viewer's own hand. `seenBy` = `{"<id of an own card>":[seats that know it]}`.
* After a `trade` nobody can be caught: the service says "last" for a hand of one card itself.
* `catch` = seat holding exactly one card that did not declare "last", or `-1`; `players[i].catchable` marks the same seat.

Actions:

| action JSON | when (see `legal`) |
|---|---|
| `{"type":"play","card":id,"last":bool}` | your turn; card in `legal`. `last` must be `true` when the play leaves you with one card (`leavesOne`), else you can be caught. |
| `{"type":"play","card":id,"suit":"pachai","last":bool}` | for `any` / `any4`; `suit` is one of `suits`. `any4` is offered only if the hand has no card of the colour in force. |
| `{"type":"play","card":id,"target":seat,"last":bool}` | twist: `xray` and `trade`. `target` is one of `targets`; without it the next seat. `targets` is empty for the last card of a hand: it ends the round and does nothing more. |
| `{"type":"play","card":id,"target":seat,"give":id,"last":bool}` | twist: `gift`. `give` is one of `gives`. `gives` is empty with only one other card left: the last card cannot be given away, and the gift is then a plain coloured card. |
| `{"type":"draw"}` | phase `play`; draws exactly one card, phase becomes `drawn`. |
| `{"type":"pass"}` | phase `drawn` only. In `drawn`, only the drawn card may be played. |
| `{"type":"call"}` | the seat in `catch` declares late; legal until the next player acts. |
| `{"type":"catch","seat":n}` | any other seat, any time (also out of turn) while `catch == n`: seat `n` draws 2. |

Events: `play {card:{id,suit,kind,value},suit}` (`suit` = colour now in force); `draw {count}` (the card is NOT revealed); `pass`; `last` (declared); `reverse`; `penalty {count,reason}` (`seat` = the victim; reason `take2` or `any4`; the victim is also skipped); `catch {target,count}` (`seat` = catcher); `xray {target}`, `gift {target}`, `trade {target}` (twist; which card it was is never told); `reshuffle {count}` (`seat` -1); `forfeit`; `gameOver {scores,ranks}`.

Scoring: sum of cards left (number value, 20 for pause/turn/take2, 50 for any/any4). `result.winner` is the seat that emptied its hand (or the last seat left), listed first in `ranks`, then the others by lowest score; leavers last. One round is one match.

---

## 3. Words (`"words"`, 1-6 seats)

One hidden everyday word of five letters, the same for the whole table. Everybody guesses at the same time on their own eight rows. Six guesses are the game (`par`); a word found on row seven or eight is found in extra time and is no win. Fewest rows win, equal numbers share the place.

Colours: all greens first; then, from left to right, yellow only while the word still has an unused copy of that letter; further copies are grey.

```json
{"kind":"words","turn":0,"phase":"play","seat":0,"twist":true,"tries":8,"par":6,
 "players":[{"seat":0,"out":false,"done":false,"found":false,"used":2,
             "rows":[{"word":"stone","marks":"---yg"},{"pos":2,"letter":"a"}]},
            {"seat":1,"out":false,"done":false,"found":false,"used":1,"rows":[{"marks":"g--y-"}]}],
 "lamp":false,"fit":14,"legal":[{"type":"guess"},{"type":"stop"}],"result":null}
```

* `marks`: `g` right place, `y` elsewhere in the word, `-` not (or no longer) in the word. A row with `pos` was spent on the lamp.
* Other seats' `word` and `letter`, and `answer`, are sent only to a seat that has nothing left to guess, or when the game is over. Somebody who left is not told.
* Twist: `lamp` (may the lamp still be used), `fit` (how many everyday words agree with everything this seat knows).

Actions: `{"type":"guess","word":"crane"}`; `{"type":"lamp"}` shows one letter not yet known, costs a row, once a game, never the last row; `{"type":"stop"}` gives up and shows the word. A word twice is `illegal_action`.

Events: `guess {row,marks}`; `lamp {row}`; `found {used}`; `missed`; `stopped`; `forfeit`; `gameOver {ranks}`. They name no letters.

## 3b. Four words at once (`"words4"`, exactly 2 seats)

How two people (or one and the computer) play Hushword, unless the host turns it off. It is no game of its own: a table is opened with `kind` `"words"`, and everything that is counted between people is counted as `words`. In the view of a table of Hushword `four` says what the host has chosen (`op` `set` with `{"four":false}`), and `seats[i].four` whether that person's app knows it: an app says so with `"four":true` when it opens a table or joins one. At the start four words are played if `four` holds, exactly two sit there, and each is a computer or has such an app; else the game with one word. **For older apps:** while four words are played the `kind` of the room view and of the game is `"words4"`; an app that does not know it says "Unknown game" and draws nothing. Before and after, it is `"words"`.

Four hidden words lie on the table, all open from the start. Both play at once on any of them; there are no turns. The rows are shared: seven for each word, both see every guess and whose it is. A word is `found`, `closed` (seven rows and not found; then it is shown), or `left` (still open when the game ended).

**Points, in one sentence: the first to show that a letter is in the word gets 1 point, the first to put it in its place 2, and whoever finds the whole word 5 more; a letter the word has twice counts twice.** Exactly: green letters are looked at first, each place counts once, for whoever was first there. Then the others from left to right: a copy of a letter counts as found when the guess shows more copies of it than all rows before have shown. So a letter found (1) can still be placed by either of them (2), but a letter placed at once does not earn the 1 as well. A letter shown by the lamp earns nobody anything, then or later.

More points win; if equal, more whole words; if those are equal too, both win. Who left has lost. If nobody found anything, nobody wins. It ends when all four are found or closed, or both have stopped.

```json
{"kind":"words4","turn":0,"phase":"play","seat":0,"twist":true,"tries":7,"worth":{"near":1,"place":2,"word":5},
 "cloths":[{"state":"open","by":-1,"fit":14,"lamp":true,
            "rows":[{"by":0,"word":"react","marks":"yy-y-","finds":"nn-n-","points":3},{"by":1,"pos":2,"letter":"a"}],
            "places":[{"letter":"","by":-1},{"letter":"","by":-1},{"letter":"a","by":-2},{"letter":"","by":-1},{"letter":"","by":-1}],
            "near":[{"letter":"r","by":0},{"letter":"e","by":0},{"letter":"c","by":0}]}, ...],
 "players":[{"seat":0,"out":false,"done":false,"words":0,"placed":0,"letters":3,"points":3}, ...],
 "legal":[{"type":"guess","cloth":0}, ..., {"type":"lamp","cloth":0}, ..., {"type":"stop"}],"result":null}
```

* `finds`: for each letter of the row, whether it was new: `p` first in its place, `n` first shown to be in the word, `-` nothing new. `points` is what the row brought.
* `places[i].by`: who first had that place; `-1` nobody, `-2` the lamp. `near`: letters known to be in the word that have no place yet, with their finder.
* `answer` only when the word is found or closed, or the game is over. Who has stopped is not told the open words: the other one still plays.
* Twist: `fit` (how many everyday words agree with all rows of that word) and `lamp` (may this person still use it, and here).

Actions: `{"type":"guess","cloth":0-3,"word":"crane"}`; `{"type":"lamp","cloth":0-3}` shows both one letter in its place, takes a shared row, once for each person, never the last row; `{"type":"stop"}`. Besides the errors above: `already_tried` (that word was tried on this one, by whomever), `word_closed`. Both cost nothing.

Events: `guess {cloth,row,marks,finds,points}`; `lamp {cloth,row,pos}`; `word {cloth,used}`; `closed {cloth}`; `stopped`; `forfeit`; `gameOver {ranks}`. They name no letters.

**Letters while they are typed.** The fleeting signal `draft` (WebSocket `tell`, like `aim`) carries one number: the cloth and five letters, `((((cloth*27+a)*27+b)*27+c)*27+d)*27+e` with `a` = 1 for A to 26 for Z and 0 for nothing. It is taken only while four words are played, is passed on to the others who have the table open, and is stored nowhere. `-1` asks the others to say theirs again (whoever comes, or comes back, sends it); the service answers for a computer. The app says at most three a second, always the newest, and the last one once more after half a second.

**The computer** decides on a word, types it (signal `draft`) and sends it a little later; after 16 to 28 times the usual delay it goes on. Before it sends it looks again whether the word still makes sense. It guesses like the computer of the one-word game and is beaten by a person who uses all that is known.

**The timer.** Each has the time for each guess on their own. When it is up the app guesses any everyday word where most rows are free, using nothing of what is known; after three in a row it leaves the shared rows alone as long as the other one plays.

The hidden word is one of 1,920 everyday words, without plurals, names or rude words; 8,839 words are accepted as guesses (`cloud/src/games/wordlist.ts`). Computer players guess words that fit, but one time in three remember only the green letters; they need about 4.5 guesses.

---

## 4. Beads (`"beads"`, 2 seats)

Seven threads, six beads high, 69 possible lines of four. A bead falls to the lowest free place. Four or more in an unbroken line win at once; 42 beads without four are a draw.

```json
{"kind":"beads","turn":0,"phase":"play","seat":0,"twist":true,"cols":7,"rows":6,
 "cells":[42 numbers],"last":17,"count":5,"players":[{"seat":0,"out":false,"pull":true}, ...],
 "line":[],"legal":[{"type":"drop","col":3,"to":17,"risk":false},{"type":"pull","col":2,"risk":true}],"result":null}
```

* `cells[row*7+col]`, row 0 is the bottom; `-1` empty, otherwise the seat. `line` = every cell of the finished line.
* Twist: once a game a player may pull out their own bead at the bottom of a thread; all above come down by one. If both have four then, the one who pulled wins; if only the other has, the other wins. `pull` in `players` = still possible.
* `risk` = after this move the other could finish four at once. It is not set when every move has that problem.

Actions: `{"type":"drop","col":0-6}`, `{"type":"pull","col":0-6}`. Events: `drop {col,to}`; `pull {col}`; `four {cells}`; `full`; `forfeit`; `gameOver {ranks}`. The computer player looks five moves ahead (about 4 ms a move).
