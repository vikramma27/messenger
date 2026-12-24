# Games protocol (ludo, vannam, santhai)

Server-authoritative. The client contains no rules: it draws `View`, offers exactly the entries in `legal`, and sends one action JSON per tap. Seats are numbers `0..n-1`; spectators use seat `-1` (their `legal` is always `[]`). All JSON below is what `View(seat)` marshals and what `Apply(seat, action)` accepts.

## Common

View header, identical in all games:

| key | meaning |
|---|---|
| `kind` | `"ludo"`, `"vannam"` or `"santhai"` |
| `turn` | seat that must act now, `-1` when over (santhai: the bidder in an auction, the addressee of a pending offer) |
| `phase` | game specific, see below; `"over"` at the end |
| `seat` | the viewer (`-1` spectator) |
| `players` | array indexed by seat, each has `seat` and `out` (true after leaving/forfeit/bankruptcy) plus public status |
| `legal` | actions this viewer may send right now; send an entry back as the action (add the extra fields named below). `[]` when it is not your move |
| `result` | `null`, or `{"winner":seat,"ranks":[seats best first],"scores":[by seat]}` (`scores` absent in ludo) |

Errors (codes, no text): `not_your_turn`, `illegal_action` (rules refuse it), `bad_action` (malformed JSON or missing/wrong-typed field), `game_over`. A refused action never changes state. `Event` = `{"type","seat","data"}`; `seat` is the acting seat (`-1` = none). Events carry no hidden information.

Timeouts and bots call `Auto(seat)`. Only a table with two or more people has a time limit (60 seconds for a turn, 20 for somebody who is offline); a person alone against the app is never hurried. `Forfeit(seat)` removes a seat that left.

---

## 1. Ludo (`"ludo"`, 2-4 seats)

Phases: `roll`, `move`, `over`.

```json
{"kind":"ludo","turn":1,"phase":"move","seat":1,"dice":4,"sixes":0,
 "safe":[0,8,13,21,26,34,39,47],
 "players":[{"seat":0,"corner":0,"start":0,"tokens":[-1,5,-1,20],"ring":[-1,5,-1,20],
             "home":0,"out":false,"finished":false,"rank":0}, ...],
 "legal":[{"type":"move","token":1,"to":9}],"result":null}
```

* Ring = 52 squares `0..51` (clockwise). `players[i].corner` is the board corner (0-3); `start = corner*13` is the ring square where that seat's tokens enter. With 2 seats the corners are 0 and 2.
* `tokens[t]`: `-1` base, `0..50` steps from own start (ring square `(start+p)%52`), `51..55` home column squares, `56` home. `ring[t]` is the ring square of the token, or `-1` when in base or in the home column. Draw home-column squares from `tokens`.
* `safe` = the 8 safe squares (starts and the star 8 after each start). `dice` is the last roll (0 before the first); `sixes` the current run of sixes.
* `rank` 1-based finishing order, 0 while still playing; `home` = number of tokens already home.

Actions: `{"type":"roll"}` (legal in `roll`), `{"type":"move","token":0-3}` (legal in `move`; `legal` lists each movable token with its target `to`).

Events (`seat` = mover): `roll {dice}`; `tripleSix` (turn forfeited); `noMove {dice}` (turn passes automatically); `move {token,from,to,ring}`; `capture {victim,token}` (seat of the captured token and its index; it is now `-1`); `home {token}`; `finish {rank}`; `forfeit`; `gameOver {ranks}`. After `move`, an extra roll shows as `turn` unchanged with `phase:"roll"`.

---

## 2. Vannam (`"vannam"`, 2-6 seats)

Phases: `play` (may play a card or draw), `drawn` (just drew one card: play it if allowed, or pass), `over`.

Cards: stable ids `0..107`. Card JSON (used everywhere): `{"id":9,"suit":"kaavi","kind":"num","value":5}`; `suit` is one of `kaavi` (brick red), `manjal` (yellow), `pachai` (green), `neelam` (blue), or `""` for wilds. `kind`: `num` (with `value` 0-9), `pause`, `turn`, `take2`, `any`, `any4`.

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
* `catch` = seat holding exactly one card that did not declare "last", or `-1`; `players[i].catchable` marks the same seat.

Actions:

| action JSON | when (see `legal`) |
|---|---|
| `{"type":"play","card":id,"last":bool}` | your turn; card in `legal`. `last` must be `true` when the play leaves you with one card (`leavesOne`), else you can be caught. |
| `{"type":"play","card":id,"suit":"pachai","last":bool}` | for `any` / `any4`; `suit` is one of `suits`. `any4` is offered only if the hand has no card of the colour in force. |
| `{"type":"draw"}` | phase `play`; draws exactly one card, phase becomes `drawn`. |
| `{"type":"pass"}` | phase `drawn` only. In `drawn`, only the drawn card may be played. |
| `{"type":"call"}` | the seat in `catch` declares late; legal until the next player acts. |
| `{"type":"catch","seat":n}` | any other seat, any time (also out of turn) while `catch == n`: seat `n` draws 2. |

Events: `play {card:{id,suit,kind,value},suit}` (`suit` = colour now in force); `draw {count}` (the card is NOT revealed); `pass`; `last` (declared); `reverse`; `penalty {count,reason}` (`seat` = the victim; reason `take2` or `any4`; the victim is also skipped); `catch {target,count}` (`seat` = catcher); `reshuffle {count}` (`seat` -1); `forfeit`; `gameOver {scores,ranks}`.

Scoring: sum of cards left (number value, 20 for pause/turn/take2, 50 for any/any4). `result.winner` is the seat that emptied its hand (or the last seat left), listed first in `ranks`, then the others by lowest score; leavers last. One round is one match.

---

## 3. Santhai (`"santhai"`, 2-6 seats)

Phases: `roll`, `buy` (landed on an unowned lot), `act` (build / sell / mortgage / redeem / offer, then `endTurn`), `debt` (raise cash or `bankrupt`), `auction`, `trade` (an offer waits for its addressee), `over`.

The 36-square board and the News deck are static: **do not expect them in the view**. Bundle `docs/santhai-board.json` (`{"version":1,"squares":[...],"news":[...],"rules":{...}}`, `view.boardVersion` says which version the server runs, currently `1`). Table below is the same data.

```json
{"kind":"santhai","turn":2,"phase":"act","seat":2,"round":3,"maxRounds":25,"roller":2,
 "dice":[3,5],"doubles":0,
 "players":[{"seat":0,"cash":1340,"pos":14,"out":false,"held":false,"tries":0,"passes":0,"worth":1900},...],
 "lots":[{"square":1,"owner":0,"mortgaged":false,"build":2},...],
 "newsLeft":13,"auction":null,"offer":null,"debt":null,"boardVersion":1,
 "legal":[{"type":"build","square":1,"cost":50},{"type":"endTurn"}],"result":null}
```

* `lots`: the 27 ownable squares (22 towns, 3 ferries, 2 workshops); `owner` = seat or `-1` bank; `build` 0-4 stalls, 5 = warehouse (towns only).
* `roller` = seat whose turn it is; `turn` differs from it during an `auction` (current bidder) and a `trade` (addressee). `held` = in Customs; `tries` = failed double attempts; `passes` = hold-pass cards in hand. Cash is public. `worth` = cash + lots (mortgaged lots at mortgage value) + buildings at cost.
* `auction`: `{"square","bidder","high","highSeat","passed":[bool by seat]}` or `null`. `offer`: `{"from","to","giveSquares":[],"giveCoins","wantSquares":[],"wantCoins"}` (from's point of view: from gives `give*`, wants `want*`) or `null`. `debt`: `{"amount","creditor","after"}` (`creditor` -1 = bank) or `null`.
* `newsLeft` = cards left in the draw deck; their order is never sent.

Actions and their `legal` entries:

| action JSON | legal entry / rule |
|---|---|
| `{"type":"roll"}` | phase `roll`. Two dice; doubles roll again; third double goes to Customs. |
| `{"type":"payHold"}` / `{"type":"useHoldPass"}` | phase `roll` while `held`: pay 50 (`amount`), or spend a hold-pass card. A held player may also `roll`: a double frees and moves; third failed try forces the 50 and moves by that roll. |
| `{"type":"buy"}` | `{"type":"buy","square","price"}` (only if cash suffices). |
| `{"type":"decline"}` | starts an auction of that lot. |
| `{"type":"bid","amount":n}` | `{"type":"bid","min","max"}`: `min` = high+10 (10 first), `max` = your cash. |
| `{"type":"pass"}` | auction only; you are out of that auction. Seats that cannot afford the minimum are skipped automatically. |
| `{"type":"build","square":n}` | `{"type":"build","square","cost"}`: full unmortgaged group, built evenly, up to 4 stalls then a warehouse. |
| `{"type":"sellBuilding","square":n}` | entry has `refund` (half cost); highest level in group first. Legal in `act` and `debt`. |
| `{"type":"mortgage","square":n}` | entry has `value`; no buildings in the group. Legal in `act` and `debt`. |
| `{"type":"redeem","square":n}` | `act` only; entry has `cost` (mortgage + 10%). |
| `{"type":"offer","to":seat,"giveSquares":[..],"giveCoins":n,"wantSquares":[..],"wantCoins":n}` | `{"type":"offer","to":[seats]}` lists valid addressees. All four fields optional; at least one thing must change hands; lots must be owned by the right side and their group must have no buildings. |
| `{"type":"accept"}` / `{"type":"reject"}` | addressee in phase `trade`. |
| `{"type":"withdraw"}` | the proposer, in phase `trade` (it is not the proposer's `turn`, but `legal` has it). |
| `{"type":"endTurn"}` | phase `act`. |
| `{"type":"bankrupt"}` | phase `debt` only. Debt is settled automatically as soon as cash covers it. |

Fixed rules: start cash 1500, passing/landing on Threshold +200, Customs fee 50, auction step 10, 25 rounds then highest `worth` wins (ties: lower seat), or earlier when one non-bankrupt seat remains. `ranks`: survivors by worth, then bankrupt seats latest-first.

Events (`seat` = acting seat unless noted): `roll {dice:[a,b],double}`; `move {from,to}`; `collect {amount,why}` (`passStart`, `news`); `rent|toll|newsPay|holdFee {amount,to,square}` (`to` -1 = bank); `debt {amount,creditor,why,square}`; `debtPaid {amount,to}`; `buy {square,price}`; `decline {square}`; `auctionStart {square}`; `bid {amount,square}`; `auctionPass`; `auctionEnd {square,winner,price}` (`winner` -1 = unsold); `news {card,key,text}` (public once drawn); `customs {why}` (`tripleDouble`, `gate`, `news`); `released {how}` (`double`, `forced`, `paid`, `pass`); `build {square,level,cost}`; `sellBuilding {square,level,refund}`; `mortgage {square,value}`; `redeem {square,cost}`; `offer` / `tradeDone` `{from,to,giveSquares,giveCoins,wantSquares,wantCoins}`; `tradeRejected {from}`; `tradeWithdrawn`; `endTurn`; `round {round}` (`seat` = who starts it); `bankrupt {creditor}`; `forfeit`; `gameOver {ranks,scores}`.

### Board (static, also in `santhai-board.json`)

Rents: towns = base / 1 stall / 2 / 3 / 4 stalls / warehouse (base rent doubles when the owner holds the whole colour group with no buildings); ferries = rent when 1 / 2 / 3 ferries are owned; workshops = dice total times the multiplier. Tolls are paid to the bank; Customs House (9) is just visiting unless held; Customs Gate (27) sends the player to 9; Rest Garden (18) does nothing; News draws a card.

| idx | type | name | good | colour | price | rents | build cost | mortgage |
|---|---|---|---|---|---|---|---|---|
| 0 | start | Threshold | - | - | - | - | - | - |
| 1 | town | Uppuvadi | salt | clay | 55 | 2/8/20/50/80/120 | 50 | 27 |
| 2 | town | Karuvel Gate | palm sugar | clay | 65 | 3/12/30/75/120/180 | 50 | 32 |
| 3 | news | News | - | - | - | - | - | - |
| 4 | toll | Harbour Toll | - | - | toll 150 | - | - | - |
| 5 | ferry | Neerkal Ferry | - | - | 200 | 25/50/100 | - | 100 |
| 6 | town | Thenmalai | honey | lagoon | 100 | 5/20/50/125/200/300 | 50 | 50 |
| 7 | town | Veppur | neem oil | lagoon | 105 | 5/20/50/125/200/300 | 50 | 52 |
| 8 | town | Ilanji Pettai | turmeric | lagoon | 120 | 6/24/60/150/240/360 | 50 | 60 |
| 9 | customs | Customs House | - | - | - | - | - | - |
| 10 | town | Koorai Thurai | coir rope | orchid | 140 | 7/28/70/175/280/420 | 100 | 70 |
| 11 | workshop | Oil Press | - | - | 150 | dice x4 one owned, x10 both | - | 75 |
| 12 | town | Mannar Kuppam | clay toys | orchid | 150 | 8/32/80/200/320/480 | 100 | 75 |
| 13 | town | Sarugu Odai | leaf plates | orchid | 165 | 9/36/90/225/360/540 | 100 | 82 |
| 14 | ferry | Padagu Ferry | - | - | 200 | 25/50/100 | - | 100 |
| 15 | town | Nellikkara | gooseberry pickle | ochre | 180 | 10/40/100/250/400/600 | 100 | 90 |
| 16 | town | Pavala Nagar | coral beads | ochre | 185 | 11/44/110/275/440/660 | 100 | 92 |
| 17 | town | Vetiver Paadi | vetiver | ochre | 200 | 12/48/120/300/480/720 | 100 | 100 |
| 18 | rest | Rest Garden | - | - | - | - | - | - |
| 19 | town | Thoppur | tamarind | vermilion | 220 | 13/52/130/325/520/780 | 150 | 110 |
| 20 | news | News | - | - | - | - | - | - |
| 21 | town | Perun Ur | brass | vermilion | 230 | 14/56/140/350/560/840 | 150 | 115 |
| 22 | town | Alagu Kottai | handloom | vermilion | 245 | 15/60/150/375/600/900 | 150 | 122 |
| 23 | ferry | Alai Ferry | - | - | 200 | 25/50/100 | - | 100 |
| 24 | town | Muthu Thurai | pearls | lemon | 260 | 16/64/160/400/640/960 | 150 | 130 |
| 25 | town | Milagu Kottai | pepper | lemon | 270 | 17/68/170/425/680/1020 | 150 | 135 |
| 26 | town | Vellai Kudil | cotton | lemon | 285 | 18/72/180/450/720/1080 | 150 | 142 |
| 27 | goCustoms | Customs Gate | - | - | - | - | - | - |
| 28 | town | Pattu Nagar | silk | palm | 300 | 19/76/190/475/760/1140 | 200 | 150 |
| 29 | town | Chandana Vanam | sandalwood | palm | 310 | 20/80/200/500/800/1200 | 200 | 155 |
| 30 | toll | Road Toll | - | - | toll 100 | - | - | - |
| 31 | town | Ponni Pettai | rice | palm | 330 | 22/88/220/550/880/1320 | 200 | 165 |
| 32 | workshop | Foundry | - | - | 150 | dice x4 one owned, x10 both | - | 75 |
| 33 | town | Kadal Mugam | cardamom | midnight | 360 | 25/100/250/625/1000/1500 | 200 | 180 |
| 34 | news | News | - | - | - | - | - | - |
| 35 | town | Aranmanai Pettai | zari thread | midnight | 400 | 30/120/300/750/1200/1800 | 200 | 200 |

Totals: 36 squares = 1 Threshold + 22 towns (8 colour groups: 2,3,3,3,3,3,3,2) + 3 ferries + 2 workshops + 3 News + 2 tolls + Customs House + Rest Garden + Customs Gate.

### News cards (16, drawn from a shuffled deck; used cards are reshuffled when it runs out; `holdPass` cards stay with the player until used)

| id | key | effect | text |
|---|---|---|---|
| 0 | `fair-day` | collect 120 | A festival crowd buys out your stall. Collect 120. |
| 1 | `grain-levy` | pay 80 | The guild levies your grain store. Pay 80. |
| 2 | `harbour-run` | moveTo | A fast boat takes you back to Threshold. Advance there and collect the passing bonus. |
| 3 | `trade-winds` | nearestFerry | The winds are fair. Advance to the nearest ferry. |
| 4 | `river-flood` | perBuilding 40 / 115 | The river floods. Pay 40 per stall and 115 per warehouse. |
| 5 | `guild-bonus` | collect 50 | The merchants' guild pays a bonus. Collect 50. |
| 6 | `lost-cart` | back 3 | A cart goes astray. Go back 3 squares. |
| 7 | `customs-pardon-a` | holdPass | A clerk owes you a favour. Keep this card to leave Customs for free. |
| 8 | `customs-raid` | customs | Inspectors find an unsealed crate. Go to Customs. |
| 9 | `debt-repaid` | collect 200 | An old debt is repaid. Collect 200. |
| 10 | `road-repairs` | perBuilding 25 / 100 | The road needs mending. Pay 25 per stall and 100 per warehouse. |
| 11 | `pearl-find` | moveTo 24 | A diver's tip leads you to Muthu Thurai. Advance there; collect the passing bonus if you pass Threshold. |
| 12 | `well-digging` | pay 100 | You fund a new well. Pay 100. |
| 13 | `customs-pardon-b` | holdPass | A second pardon. Keep this card to leave Customs for free. |
| 14 | `pilgrim-tip` | collect 30 | Pilgrims leave a tip. Collect 30. |
| 15 | `caravan-guide` | nearestWorkshop | A caravan guide leads you on. Advance to the nearest workshop. |

Effects: `collect n`, `pay n` (to bank), `perBuilding stall/warehouse` (pay per building owned), `moveTo sq` (forward; passing Threshold pays 200), `back n` (no bonus), `nearestFerry`/`nearestWorkshop` (forward), `holdPass`, `customs`. After any move the new square is resolved normally.
