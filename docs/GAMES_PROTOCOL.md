# Games protocol (words, beads, ludo, vannam, carrom, pairs, boxes)

Server-authoritative. The client contains no rules: it draws `View`, offers exactly the entries in `legal`, and sends one action JSON per tap. Seats are numbers `0..n-1`; spectators use seat `-1` (their `legal` is always `[]`). All JSON below is what `View(seat)` marshals and what `Apply(seat, action)` accepts.

## Common

View header, identical in all games:

| key | meaning |
|---|---|
| `kind` | `"words"` (Hushword), `"beads"` (Beadfall), `"ludo"` (Homeward), `"vannam"` (Shades); `"words4"` while Hushword is played with four words (section 3b), `"carrom"` (Rosewood) or `"pairs"` (Twofold) or `"boxes"` (Hemline) |
| `turn` | seat that must act now, `-1` when over (words: with one word, and with four where somebody has an older app, everybody plays at once, so it is the viewer's own seat while they can still guess) |
| `phase` | game specific, see below; `"over"` at the end |
| `seat` | the viewer (`-1` spectator) |
| `players` | array indexed by seat, each has `seat` and `out` (true after leaving or giving up) plus public status |
| `legal` | actions this viewer may send right now; send an entry back as the action (add the extra fields named below). `[]` when it is not your move |
| `result` | `null`, or `{"winner":seat,"ranks":[seats best first],"scores":[by seat]}` (`scores` only in vannam, carrom, boxes, pairs and words4). Words, beads, carrom, boxes and pairs add `"places":[by seat, 1 is best, ties share]` and `"winners":[seats]`; `winner` is `-1` and `winners` empty for a draw or a word that nobody found in six |

**Twist or plain rules.** All games have a twist, most of them helpers too, which the host can switch off in the lobby (`op` `set` with `{"twist":false}`; the room shows `twist`). Plain rules are exactly the classic ones; the fields named "twist" below are then missing or empty.

**Hints are personal.** Some fields only help the person who reads them: `fit` and the lamp in `words`, `risk` in `beads` and `boxes`, `danger` and `catches` in `ludo`, `seen` in `pairs`. The app shows them only if that person has turned hints on (`gameHints`, off when the app is new, kept on the phone, never sent). Nobody else's screen changes. The twist is a rule and therefore the same for the whole table.

**Head to head.** When a game ends, the service counts it for each pair of people at the table (not for computer players): whoever won has beaten everybody who did not; two winners, or a table without one, are a draw. In a room view before the start and after the end, `duels` holds the score with each other person in this game: `{"with":"<account>","kind":"beads","won":7,"lost":4,"drawn":1,"past":"wwlwd…"}`, told from the reader's side; `past` has the last 20 results, the newest at the end. `GET /v1/duels` gives all scores of the account. Both rows are written together, so both phones always show the same numbers.

Errors (codes, no text): `unknown_word` (words: not in the list, costs nothing), `not_your_turn`, `illegal_action` (rules refuse it), `bad_action` (malformed JSON or missing/wrong-typed field), `game_over`. A refused action never changes state. `Event` = `{"type","seat","data"}`; `seat` is the acting seat (`-1` = none). Events carry no hidden information.

Timeouts and bots call `Auto(seat)`. The host picks a turn timer: none, or 10, 15, 30 or 60 seconds. Without one nobody is hurried; after a day of waiting the others may nudge and the host may let the app play that turn. With one, the app moves for a person whose time is up, and after three in a row plays for them at once until they move again (**never in `words`: there a guess is somebody's own word, so the app writes none for a person, in no way: not when the time is up, not for somebody away, not with `playFor`; the turn passes**); somebody who is offline is waited for two minutes. It runs for a person alone against computers too; there nobody else waits, so while that person's phone is away the time stands still and nothing is played for them. Computer players have no timer. In `words` with one word each person has the time for each guess on their own. After a rematch the next seat begins. `Forfeit(seat)` removes a seat that left.

**Beginning together.** `start` with `{"together":true}` begins a game with two or more people only when everybody has the table open (computers count as there). Until then the table stays `lobby` and its view has `"gathers":true`; with `"call":true` those who are not there are called to it. When all are there the service sets the game up and runs one opening for all: the view then has `beginsAt` (the moment the first turn begins, in the service's time) and `opens` (how long the whole opening is, in ms: 6600, for another round 4400). Nobody can play before `beginsAt` (`not_yet`), and the turn timer begins with it. If somebody goes away before that, the game is taken back, nobody has lost anything, `gathers` is true again and `stopped` is `"away"`; if somebody leaves the table, `stopped` is `"left"` and the table waits for its host. `start` without `together` (older apps, or a host who does not want to wait) begins at once, as it always did. An app that does not know these fields sees a table that is still in its lobby, then one whose first turn begins a little later.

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

Cards: stable ids `0..107`, with the twist `0..123`. Card JSON (used everywhere): `{"id":9,"suit":"kaavi","kind":"num","value":5}`; `suit` is one of `kaavi` (brick red), `manjal` (yellow), `pachai` (green), `neelam` (blue), or `""` for wilds. People read them as Red, Yellow, Green and Blue; these names in the protocol stay, for apps that are out there. `kind`: `num` (with `value` 0-9), `pause`, `turn`, `take2`, `any`, `any4`; with the twist also `xray` (two of each suit), `gift` and `trade` (one of each suit).

```json
{"kind":"vannam","turn":0,"phase":"play","seat":0,"dir":1,"suit":"manjal",
 "top":{"id":34,"suit":"manjal","kind":"num","value":5},"drawCount":57,"discardCount":3,
 "hand":[{"id":3,...},...],"drawn":-1,"catch":-1,
 "players":[{"seat":0,"count":7,"out":false,"last":false,"catchable":false},...],
 "legal":[{"type":"play","card":3,"leavesOne":false},
          {"type":"play","card":100,"leavesOne":false,"suits":["kaavi","manjal","pachai","neelam"]},
          {"type":"draw"}],"result":null}
```

* **The deck** is the classic one of 108 cards unless the host switches the new cards on before the start (`twist`); a table that runs keeps its deck.
* **Turns run by themselves.** `soon` in the view says what the service is about to do for the seat on turn: `"draw"` (nothing fits; it draws a card for it), `"keep"` (the drawn card fits; it stays in the hand if it is not played by then), or `""` (it waits for the person). `settlesIn` of the room is the time until then, in ms. Before `"draw"` the service waits until everything of the last move has been seen (`vPace` in `vannam.ts`, `Pace` in `Shades.kt`: the same numbers) and 450 ms more; an offer stays for 5000 ms after the card has come. While the person chooses a colour or somebody for it, their phone says so with the signal `pick` (`1`; `0` when they go back): the offer then ends 7000 ms later than it would have. The service takes it only from the seat on turn and tells nobody else. A drawn card that does not fit ends the turn in the same act, and the next seat's time starts then. `draw` and `pass` still work when somebody sends them in time, so older apps play at the same table; when the service was quicker they get `not_your_turn` or `illegal_action`, and nothing is changed. When the time of a turn runs out, a person who is there draws one card and the turn goes on: no card is played for them. After three turns in a row the app plays for them, as in every game.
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
| `{"type":"draw"}` | phase `play`; draws exactly one card. If it fits, phase becomes `drawn`; otherwise the turn is over. |
| `{"type":"pass"}` | phase `drawn` only. In `drawn`, only the drawn card may be played. |
| `{"type":"call"}` | the seat in `catch` declares late; legal until the next player acts. |
| `{"type":"catch","seat":n}` | any other seat, any time (also out of turn) while `catch == n`: seat `n` draws 2. |

Events: `play {card:{id,suit,kind,value},suit}` (`suit` = colour now in force); `draw {count,auto?}` (the card is NOT revealed); `pass {auto?}`; `auto` says that the service did it: `"none"` nothing fitted, `"time"` the time was up, `"kept"` the offered card was not played; `last` (declared); `reverse`; `penalty {count,reason}` (`seat` = the victim; reason `take2` or `any4`; the victim is also skipped); `catch {target,count}` (`seat` = catcher); `xray {target}`, `gift {target}`, `trade {target}` (twist; which card it was is never told); `reshuffle {count}` (`seat` -1); `forfeit`; `gameOver {scores,ranks}`.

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

The timer: when the time for a guess is up nothing is written and no row is used; the time begins anew, and when everybody has let it run out three times in a row the table rests until somebody touches it.

Events: `guess {row,marks}`; `lamp {row}`; `found {used}`; `missed`; `stopped`; `forfeit`; `gameOver {ranks}`. They name no letters.

## 3b. Four words, one after the other (`"words4"`, 1 to 6 seats)

How Hushword is played, by one person alone or by two to six (people and computers), unless the host turns it off. It is no game of its own: a table is opened with `kind` `"words"`, and everything that is counted between people is counted as `words`. In the view of a table of Hushword `four` says what the host has chosen (`op` `set` with `{"four":false}`), and `seats[i].four` whether that person's app knows it: an app says so with `"four":true` when it opens a table or joins one, and with `"alone":true` beside it (`seats[i].alone`) that it also knows it for one seat. At the start four words are played if `four` holds and each at the table is a computer or has such an app (for one alone: such an app with `alone`); else the game with one word. **For older apps:** while four words are played the `kind` of the room view and of the game is `"words4"`; an app that does not know it says "Unknown game" and draws nothing. Before and after, it is `"words"`.

One game is four hidden words, one after the other. Everybody looks for the same word, and one guesses after the other. The rows are shared: nine for each word (ten with three or four people, eleven with five or six), and all see every guess and whose it is. A word is `coming`, `open` (only `cloths[at]`), `found`, `closed` (its rows are used up; then it is shown), or `left` (not done when the game ended).

**One after the other.** `turn` is the seat that guesses now, for every reader the same; `nth` counts the turns of the game and `first` is who began this word. A guess that counts ends the turn at once, and the next one's time begins in that moment. A word that is not in the list, or was tried here already, costs nothing: the same time runs on. The lamp belongs to one's own turn and does not end it. With every word the next seat begins. Whoever has stopped or left is passed over; the last one left guesses on alone. A guess out of turn is `not_your_turn`; one that arrives within the grace after the time (as for all timers) still counts, and of two things in the same instant only the first is done, so nobody has two turns.

**The length of the words.** `letters` in the game tells the four lengths from the beginning: 4, 5 or 6, drawn anew for each game: at least two different ones, and not the same row as in the last game of this table. The host may choose words of five letters only: the room view has `letters` 0 (mixed) or 5, set with `POST /v1/rooms {"letters":5}` or `op` `set` `{"letters":5}`. A guess has as many letters as the word it is for, else it is `bad_action`.

**For apps from before that.** An app that knows all this says `"turns":true` when it opens a table or joins one (`seats[i].turns`). When anybody's app at the table does not, the game is as those apps know it: all guess at the same time (`turn` is the reader's own seat, no `nth`), on seven, eight or nine rows, and every word has five letters. A game that is running when the service is renewed goes on as it began: the number of rows and the turns stand in it.

**Alone** each word has eight rows, `par` (6) of them within time: a word found below them is found, with its letters and places, but without the 5 points. The lamp can be lit once for each word. It is won (`winner` 0) with all four words within `par` rows each; else `winner` is -1. The view has `par` only then, and the `kind` of the room view is `"words4alone"` (that of the game stays `"words4"`): the first apps with four words know them only for several and would tell the end wrongly, so they say "Unknown game".

**Between two words.** When a word is found or closed and it was not the last, `phase` is `"between"` and the room view has `settlesIn` (ms): about 5 s after a found word, 4 s after a closed one, in which everybody sees it and nobody can guess (`word_closed` for this one, `illegal_action` for the next). Then the service begins the next word for everybody at once: event `next {cloth}`, `phase` `"play"`, `at` one further. The computer and the timer begin anew with it.

**Points, in one sentence: the first to show that a letter is in the word gets 1 point, the first to put it in its place 2, and whoever finds the whole word 5 more; a letter the word has twice counts twice.** Exactly: green letters are looked at first, each place counts once, for whoever was first there. Then the others from left to right: a copy of a letter counts as found when the guess shows more copies of it than all rows before have shown. So a letter found (1) can still be placed by either of them (2), but a letter placed at once does not earn the 1 as well. A letter shown by the lamp earns nobody anything, then or later.

More points win; if equal, more whole words; if those are equal too, both win. Who left has lost. If nobody found anything, nobody wins. It ends with the fourth word, or when all have stopped. With more than two, whoever leaves drops out and the others play on; the last one left has won.

```json
{"kind":"words4","turn":0,"nth":2,"first":0,"phase":"play","at":0,"seat":0,"twist":true,"tries":9,"letters":[5,6,4,5],"worth":{"near":1,"place":2,"word":5},
 "cloths":[{"state":"open","by":-1,"fit":14,"lamp":true,
            "rows":[{"by":0,"word":"react","marks":"yy-y-","finds":"nn-n-","points":3},{"by":1,"pos":2,"letter":"a"}],
            "places":[{"letter":"","by":-1},{"letter":"","by":-1},{"letter":"a","by":-2},{"letter":"","by":-1},{"letter":"","by":-1}],
            "near":[{"letter":"r","by":0},{"letter":"e","by":0},{"letter":"c","by":0}]}, ...],
 "players":[{"seat":0,"out":false,"done":false,"words":0,"placed":0,"letters":3,"points":3}, ...],
 "legal":[{"type":"guess","cloth":0},{"type":"lamp","cloth":0},{"type":"stop"}],"result":null}
```

* `finds`: for each letter of the row, whether it was new: `p` first in its place, `n` first shown to be in the word, `-` nothing new. `points` is what the row brought.
* `places[i].by`: who first had that place; `-1` nobody, `-2` the lamp. `near`: letters known to be in the word that have no place yet, with their finder.
* `answer` only when the word is found or closed, or the game is over. Who has stopped is not told the other words: somebody still plays. Of a word that is `coming` nothing is told.
* Twist, for the open word: `fit` (how many everyday words agree with all its rows) and `lamp` (may this person use it now).

Actions: `{"type":"guess","cloth":0-3,"word":"crane"}`; `{"type":"lamp","cloth":0-3}` shows all one letter in its place, takes a shared row, once in a game for each person, only in their own turn, never the last row; `{"type":"stop"}`. `cloth` names the word a guess was meant for: one that comes too late for a word is refused and never counts for the next. Besides the errors above: `already_tried` (that word was tried here, by whomever), `word_closed`. Both cost nothing.

Events: `guess {cloth,row,marks,finds,points}`; `lamp {cloth,row,pos}`; `word {cloth,used}`; `closed {cloth}`; `next {cloth}`; `passed {to}` (the time of `seat` ran out and nothing was written; `to` is on turn now); `stopped`; `forfeit`; `gameOver {ranks}`. They name no letters.

**Letters while they are typed.** The fleeting signal `draft` (WebSocket `tell`, like `aim`) carries one number: which word (0 to 3) and five letters, `((((cloth*27+a)*27+b)*27+c)*27+d)*27+e` with `a` = 1 for A to 26 for Z and 0 for nothing. In a game with a word that has not five letters there are six places instead of five, in all its words. It is taken only while four words are played, is passed on to the others who have the table open, and is stored nowhere. `-1` asks the others to say theirs again (whoever comes, or comes back, sends it); the service answers for a computer. The app says at most three a second, always the newest, and the last one once more after half a second.

**The computer** decides on a word, types it (signal `draft`, all letters at once; the phones show them one after the other, at the pace of a hand) and sends it 5 times the usual delay (0.9 s) later; after 13 to 25 times that delay it goes on. Before it sends it looks again whether the word still makes sense. It guesses like the computer of the one-word game and is beaten by a person who uses all that is known.

**The timer.** The host chooses 15 seconds, 30 (chosen beforehand) or no limit for a turn. When it is up nothing is written and no row is used: event `passed`, and the next one's time begins. Letters that were begun stay on that person's phone for their next turn and are shown to nobody. When everybody has missed two turns in a row the table rests (`resting`) until somebody touches it. A person who has missed two turns is passed over at once until they are back; they are not woken for it. Between two words nobody has a time. Alone there is none. At a table with an older app each has the time for each guess on their own, and nothing is written there either.

**The words** lie at the service only (`cloud/src/games/wordlist.ts`): how they are collected, tested, drawn, and how their number grows is told in [WORDS.md](WORDS.md). For each account the service remembers which hidden words it has met, one bit for each, and draws from those that nobody at the table has met. For each word it keeps a few counters: at how many tables it was typed, met, and found. What is typed and stands in no list of ours is neither kept nor counted. Computer players guess words that fit, but one time in three remember only the green letters.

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

---

## 5. Carrom (`"carrom"`, 2-4 seats)

A square board with a pocket in each corner, nine pale coins, nine dark ones, the queen and a striker that is flicked from one's own base line. Coins 0 = queen, 1-9 pale, 10-18 dark. Lengths are whole hundredths of a millimetre from the middle of the board, x to the right and y down as seat 0 sees it; the board reaches from -37000 to 37000. Two people sit across, three and four around: `side` 0 bottom, 1 left, 2 top, 3 right.

* Two people: pale is seat 0's, dark seat 1's; the first with all nine in wins, by whoever's hand the last one fell. Three and four: a coin counts for whoever pockets it, and the most points win when the board is empty.
* A coin of one's own in: another shot. The queen in: another shot, and she is covered when a coin of one's own falls in the same shot or in the next one; if not she goes back to the middle. The last coin does not count before she is covered.
* The striker in (foul): what fell for this person in the shot comes back, the queen too, and one coin more; who has none owes it, and the next one that falls for them goes back.
* Ten points for a coin, thirty for the covered queen, ten less for each coin owed.
* 20 shots for each person at the table without fewer coins on the board than ever before: the points decide. Equal points of everybody: a draw.
* Twist: once a game, for one shot of one's own, powder: everything runs about three times as far.

```json
{"kind":"carrom","turn":0,"phase":"play","seat":0,"twist":true,"lying":[0,0,0, 1,3200,0, ...],"cover":-1,"left":40,
 "players":[{"seat":0,"side":0,"out":false,"coins":[3,7],"queen":false,"owes":0,"points":20,"powder":true}, ...],
 "legal":[{"type":"shoot","free":[-21900,4310,10670,21900],"widest":3,"powder":true}],"result":null}
```

* `lying` = coin, x, y for every coin on the board, one after the other. `coins` = what hangs in this seat's net. `cover` = the seat whose queen waits to be covered, `-1` none. `left` = shots left before the points decide.
* `free` = first and last place of each stretch of the base line where the striker touches no coin.

Action: `{"type":"shoot","place":p,"dx":x,"dy":y,"power":1-100,"powder":true}` (`powder` may be left out). `place` lies in a `free` stretch; `dx`, `dy` is the direction as the shooter sees it, to the right and ahead: `dy` 1 to 10000, `dx` at most `widest` times `dy` to either side. Everything else is `illegal_action`.

Events: `shot {place,dx,dy,power,powder,side,from,ms}` (`from` like `lying`, before the shot; `ms` until everything rests), then `pocket {coin,to}` for each coin in its order, `miss` if nothing was touched, `foul`, `covered`, `owes {count}`, `back {coin,x,y,why}` (`why`: `foul`, `fine`, `queen`, `debt`, `last`; the seat is the one it is taken from), `quiet` when the shots are used up; `forfeit`; `gameOver {ranks,scores}`. Who leaves is last.

**The service moves the discs.** `carromsim.ts` works a shot out in steps of 1/512 s with numbers that every machine rounds the same way, and the end is what `lying` says. A phone gets `from` and the shot, works out the same steps (`RosewoodSim.kt`) and shows them. Both are held against one file of shots, `cloud/test/carrom-shots.json`, down to the last bit after every step; whoever changes one changes the other and writes the file again (`node cloud/test/carromshots.ts`). A shot costs the service about 0.3 ms.

A shot takes seconds to be seen. The time of the next turn and a computer's shot begin only after that (`shown()` of the game; the app's own film of it is `RosewoodPlan.kt`).

While a person slides or pulls the striker, their phone may tell the others: the signal `flick`, `place*512 + direction*8 + strength` with 64 places, 64 directions between the arrows and 8 strengths, `-1` for nothing. It is passed on and never kept. The computer player looks for a coin, a pocket and a place from which it sees both, tries the best three, and aims a little beside it as a hand does (less than 2 ms).

---

## 5. Pairs (`"pairs"`, 1-6 seats)

Shown as Twofold. Two of every pattern lie folded on a tray: 20 cards for one or two people, 24 for more. The seat on turn turns two. The same pattern: one point, the seat turns again. Two that differ lie open for a moment, fold back, and the next seat has the turn. When everything is found, the most pairs win; the same number shares the place, and if all have the same it is a draw.

```json
{"kind":"pairs","turn":0,"phase":"two","seat":0,"twist":true,"size":20,
 "cards":[-1,7,-1,...],"found":[-1,1,-1,...],"open":[4],"seen":[2,4],"misses":1,
 "players":[{"seat":0,"out":false,"pairs":2,"tries":5,"pile":[11,3]}, ...],
 "legal":[{"type":"turn","cell":0}, ...],"result":null}
```

* `cards[i]` = the pattern (0-23) at place `i`, **only while it lies open or once it was found; otherwise `-1`**. The view is the same for everybody, also for a spectator, after a reconnect and after the end. No answer, event, list or signal ever tells what lies under a folded card, and `legal` names places alone.
* `found[i]` = the seat that found the card, else `-1`. `open` = the places that lie open now, in the order of turning. `seen` = folded or open places that were open before (what the app's hints show as a crease).
* `pile` = the patterns a seat has found, the newest last. `tries` = how often the seat has turned two.
* `phase`: `one` (turn the first card), `two` (turn the second), `look` (two that differ lie open), `over`.

**The look.** In `look` `legal` is empty for everybody and every `turn` is refused with `illegal_action` (`not_your_turn` for the others). The room view then carries `settlesIn`, the ms until the service folds the two back by itself (1900, `LOOK_MS`); nobody sends anything for it. It survives a restart of the service, and a table whose moment has passed is folded back at the next look at it. No turn timer runs during it. An app folds the two back on its own screen when the time is over and no word has come, and asks for the table.

Actions: `{"type":"turn","cell":i}`.

Events: `turn {cell,card}`; `pair {cells,card}`; `miss {cells}` (now the look begins); `fold {cells}` (from the service, when the look is over, or when somebody leaves with a card open); `draught {cells}` (seat `-1`); `forfeit`; `gameOver {ranks}`.

Twist: `misses` counts the misses in a row at the whole table. With the third a draught lets two folded cards change places; the event names the two places and nothing else, and both may carry the same pattern.

A seat that leaves keeps its pairs, but ranks behind all who stayed; when one of several is left, the game is over and that seat has won. The computer player remembers most of what was shown to everybody, and forgets the more, the more it holds; for a person whose time is up any folded card is turned. Neither looks under a card (0.01 ms a move). Alone, `winners` is the one seat; the app keeps the fewest `tries` on the phone.

---

## 5. Boxes (`"boxes"`, 2-4 seats)

Dots and boxes on a cloth of 5 by 5 patches for two people, 6 by 6 for three and four. Somebody who leaves does not change the size. A turn is one line between two pins that stand beside each other. Whoever sews the fourth side of a patch keeps it, whoever sewed the others, and sews again; one line can close two patches. The game ends when no line is left. The most points win; equal points share the place. If everybody is even it is a draw (`winner` -1, `winners` empty); between two people that cannot happen, because all points together are an odd number.

```json
{"kind":"boxes","turn":0,"phase":"play","seat":0,"twist":true,"size":5,
 "edges":[60 numbers],"boxes":[25 numbers],"gold":[6,13,22],"last":17,"run":[6,7],"left":31,
 "players":[{"seat":0,"out":false,"boxes":2,"points":4}, ...],
 "legal":[{"type":"line","edge":3,"closes":0,"risk":true}, ...],"result":null}
```

* `edges`: who sewed each line, `-1` = open. First the level lines, `row*size+col` with row 0 to `size` from the top; then the upright ones, `size*(size+1) + row*(size+1)+col` with col 0 to `size` from the left. Every line is there once.
* `boxes[row*size+col]`: whose patch it is, `-1` = open. Its lines are `row*size+col` (top), `(row+1)*size+col` (bottom), `size*(size+1)+row*(size+1)+col` (left) and the one after it (right).
* `last` = the newest line, `-1` before the first. `run` = the patches closed so far in this turn, in their order. `left` = open lines.
* Twist: `gold` = three patches chosen at the start, for everybody to see; each counts three points instead of one.
* `closes` = how many patches the line would close (0, 1 or 2). `risk` = it leaves a patch with only one side open. Hints only; both follow from `edges`.

Action: `{"type":"line","edge":n}`. A line that is sewn, or is not on this cloth, is `illegal_action`.

Events: `line {edge}`; then for each patch it closes `close {box,points,run}` (`run` counts the patches of this turn); `forfeit`; `gameOver {scores,ranks}`. Who leaves keeps the patches and stands behind everybody who stayed; if only one is left, that one wins.

The computer player closes what can be closed and gives nothing away while it can. Then it opens the row that is worth least. Between two people, when only long rows are left, it leaves the last two patches of a row (four of a ring) to the other if the rest is worth more. A move takes less than a millisecond.

While a person holds the needle over a line, their phone may tell the others at the table which one: the signal `needle` with the number of the line, `-1` when it is taken away. It is passed on and never kept.
