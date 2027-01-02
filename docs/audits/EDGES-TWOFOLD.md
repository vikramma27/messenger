# Edge cases: Twofold (two folds of cloth that belong together)

Written while the game was built, 25 December 2026. The secret of the folded cloths and the lock while two that differ lie open are decided by
the service, so those cases come first; then the hand, what is seen and said, the table and its people, and the phone. App tests are in
`TwofoldTest` (the tray) and `TwofoldTableTest` (with the real service).

## The secret

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Somebody reads everything the service sends, in every phase, from every seat | a pattern is there only while its cloth lies open or was found | pairs.test.ts: a pattern under a folded cloth is in no view, no event and no list, whatever happens |
| The two that folded back, looked for afterwards in every answer: page, list, action, connection | in none | pairs_live.test.ts: the patterns of the two that folded back are in no answer afterwards: page opened, list, action, connection |
| Somebody who is not at the table, or has left it, asks for it | not found, also while two lie open | pairs_live.test.ts: a person who is not at the table sees nothing, and whoever left neither |
| The computer player could look | it plays the same when what it has not seen is exchanged under its hands | pairs.test.ts: a computer player knows only what was shown: exchanging what it has not seen or has forgotten changes nothing it does |
| A draught says which two change places | the places alone; both may have the same pattern, or it would tell that they differ | pairs.test.ts: a draught takes any two folded cloths, also two of the same pattern: it tells nothing |
| The phone itself knows more than it shows | it is told nothing, at any step of a whole game | `TwofoldTableTest.aWholeGameAgainstTheApp` |
| A screen reader reads the folded cloths | "hidden", never a pattern | `TwofoldTest.nothingTellsWhatIsHidden` |
| Somebody gives up before the tray is empty | what lay under the rest is told to nobody | `TwofoldTableTest.afterTheEndNothingIsTaken` |

## The lock while two that differ lie open

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| A third touch, by the same person or another | refused by the service; the screen sends nothing | pairs_live.test.ts: while two that differ lie open nobody can turn a third; then they fold back and the next person has the turn; `TwofoldTest.nothingIsTurnedWhileTwoLieOpen` |
| Touches during the lock, and then the turn is mine again | they are forgotten, nothing opens by itself | `TwofoldTest.nothingIsTurnedWhileTwoLieOpen` |
| No word comes that they folded back | the screen folds them at their time, asks for the table a few times, and stops asking | `TwofoldTest.theLockEndsByItself` |
| Movement is switched off during the lock | it ends all the same | `TwofoldTest.withoutMovementTheLockEndsToo` |
| The connection breaks during the lock | folded back here, and the game goes on when it is back | `TwofoldTableTest.theLockEndsWithoutAConnection` |
| The app was ended during the lock and is opened without a connection | the two are not shown again as if they had just been turned | `TwofoldTest.openedAgainLater` |
| The service starts anew during the lock | they are still open, and fold back at the time that was set | pairs_live.test.ts: the service is restarted while two lie open: they are still open, and fold back at their time |
| App and service both start anew | nobody is locked out | `TwofoldTableTest.everythingStartedAnewInTheMiddle` |
| The table is opened by somebody while two lie there | both are seen until they fold back | `TwofoldTableTest.openedWhileTwoLieOpen` |
| Whoever turned them leaves during the lock | they fold at once, the next one goes on; another one leaving does not make the moment longer | pairs_live.test.ts: the person who missed leaves while two lie open: they fold at once and the next one goes on; another one leaving changes nothing about the moment |
| Three touches in the same moment, from several hands or phones | two cloths, never three | `TwofoldTableTest.threeTouchesAtOnceAreTwoCloths` |

## The rules, at the service

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| An open cloth, a found one, a place that is on no tray, a word for a number, another's turn | refused, nothing changes | pairs.test.ts: what is refused, with every wrong type, changes nothing; `TwofoldTableTest.whatTheServiceRefusesChangesNothing` |
| Everybody has the same number of pairs, or some of them share the first place | a draw, or a shared place | pairs.test.ts: all found: most pairs win, the same number shares the place, and everybody alike is a draw |
| Whoever has the most pairs leaves | the pairs stay theirs, but they stand behind all who stayed | pairs.test.ts: whoever leaves keeps the pairs, the others play on; who left stands behind everybody who stayed |
| Whole games at every size, thousands of them | they end, every pair is found once | pairs.test.ts: whole games: they always end, the pairs add up, nothing is lost |
| A saved game contradicts itself | refused instead of played on | pairs.test.ts: a snapshot that does not fit together is refused |
| Saved and read again after every single touch | goes on exactly there | pairs.test.ts: a snapshot goes on exactly where it was, in every phase |
| The same touch arrives twice, the first answer was lost on the way | one cloth | pairs_live.test.ts: the same touch sent twice turns one cloth |
| Nobody at the table touches anything any more | the app turns any folded cloth, and the game comes to its end | pairs_live.test.ts: people whose time runs out: the app turns any cloth for them, and the whole game comes to its end |
| Alone with a timer switched on | while two that differ lie open no time runs, then it does | pairs_live.test.ts: computer players finish a table by themselves, and alone two that differ lie open without a clock, then the time runs |
| A misbehaving source of chance | no crash, no endless search | pairs.test.ts: a misbehaving source of chance does no harm |

## The hand

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Each of the cloths on a small phone | a touch in its middle turns it and no other | `TwofoldTest.aTouchTurnsThatCloth` |
| The finger slides on before it is lifted, or off the tray | the cloth under it when it lets go; off the tray none | `TwofoldTest.slidingChoosesWhereItIsLetGo` |
| The second cloth is touched while the first is still on its way | it goes as soon as the first is answered; a third touch is not remembered | `TwofoldTest.aSecondQuickTouchWaitsForTheFirst` |
| The table already shows the first cloth open, but the answer to that touch is still on its way, and the second cloth is touched | it was lost without a word; now it goes with the answer, unless that takes longer than a second and a half | `TwofoldTest.aTouchBetweenTheWordAndTheAnswerIsNotLost`, `TwofoldTest.aTouchIsNotKeptForLong` |
| The service refuses, or no answer comes | the lifted cloth lies down again and can be touched again | `TwofoldTest.aRefusedTouchFreezesNothing` |
| Touched while there is no connection | nothing is sent, and nothing later | `TwofoldTest.aBusyTableTakesNothing`, `TwofoldTableTest.aClothDuringALostConnection` |
| The turn ends under the finger | asked again when it is lifted: nothing is sent for another's turn | `TwofoldTest.theTurnEndsUnderTheFinger` |
| My pair still flies and I want to go on | not while it is tied, then at once: the flight ends | `TwofoldTest.aHandNeedNotWaitForTheFlight` |
| The flight is ended by my touch | the pair hung in the air until the next act, in the old state of the shared reel (every game: a skipped act was drawn once more at its old time and stayed so); now it lies on its pile and counts | `TwofoldTest.aHandNeedNotWaitForTheFlight` |
| Touched while the cloths are being dealt | they lie there at once; it is no turn | `TwofoldTest.aTouchEndsTheDeal` |
| Found places, open cloths, another's turn, somebody who only watches | nothing | `TwofoldTest.onlyWhatMayBeTurned` |

## What is seen and said

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Colours cannot be told apart, the cloth is as small as a finger | twenty-four forms of their own, looked at in grey and at 44 dp | `TwofoldTest.allPatterns` |
| The smallest phone, lying down, large text, a call, a tablet | every cloth is whole on the screen and at least 44 dp, nothing scrolls | `TwofoldTest.narrow`, `TwofoldTest.lyingSmall`, `TwofoldTest.largeTextNarrow`, `TwofoldTest.insideACall`, `TwofoldTest.tablet` |
| A phone that lies down and is as broad as a tablet (840 dp and more) | the app showed the list beside the table, and the cloths were 25 dp small, too small for a finger, in the other games as well; now a table has the whole window there, clear of the camera, and the list is back after it | `TwofoldTableTest.aTableHasTheWholeWindowOnAPhoneThatLiesDown`, phone step `twofold:play` (`t-side`) |
| What is said under the tray, with letters of twice the size, on the smallest phone, in every state of the table | with large letters the line broke off after its first half ("You turned a lotus flower. No..."), in every game: Android gives small letters more than their share of the height, so smaller letters did not fit either; now the lines come closer together with the letters, and the sentences are shorter where there is little room | `TwofoldTest.largeWordsAreWhole`, `TwofoldTest.largerWordsAreWhole`, `TwofoldTest.wordsOnANarrowPhoneAreWhole` |
| Three and more seats with letters of twice the size | the tails of "2 pairs" lay on the edge of the seat, and "Comput..." did not say which computer player it was, in every game; now the two lines stand closer and the end of a name stays | `TwofoldTest.largeWordsAreWhole`, `TwofoldTest.largeTextNarrow` |
| A screen reader | row, card and what lies there; each folded cloth can be turned by name | `TwofoldTest.everyClothHasItsName` |
| Somebody else turns a cloth, a pair is found, two differ, a draught, somebody leaves | each is said once in true words | `TwofoldTest.whatIsTurnedIsSaid` |
| The phone is turned | every cloth keeps its place on the glass, so nobody loses what they remember | `TwofoldTest.thePlacesStayWhenThePhoneIsTurned`, `TwofoldTableTest.aTurnedPhoneKeepsTheTray` |
| A newer service has more patterns or more cards, or leaves something out | drawn all the same, with a name of its own | `TwofoldTest.aNewerService` |
| A pair of mine is found | felt twice; my own turn is never held up by its own movement | `TwofoldTest.theTimesFit` |

## The table, its people and the phone

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Alone for the first time, better, worse, seen twice | the fewest tries stay, a worse game changes nothing | `TwofoldTableTest.aloneAgainstTheOwnBest`, `TwofoldTest.howItEnded` |
| What was kept as the own best is damaged | as if there were none | `TwofoldTableTest.aloneAgainstTheOwnBest` |
| Six people at one table | 24 cloths, six piles, six places in two rows | `TwofoldTableTest.aWholeGameOfSix` |
| The draught is switched off | no misses are counted, none is announced | `TwofoldTableTest.aWholeGameInThePlainRules` |
| Two phones | what one unfolds lies open on the other within a second, and which cloth a hand holds is seen | `TwofoldTableTest.twoPhonesSeeTheSame` |
| One of three leaves | the others play on, nobody waits for who left | `TwofoldTableTest.aThirdPersonLeavesAndTheOthersPlayOn` |
| The app is left in the middle of an act and opened again | the present at once | `TwofoldTableTest.leftInTheMiddleAndOpenedAgain` |
| My time runs out | the app turns a cloth for me and the table goes on | `TwofoldTableTest.whenMyTimeIsUpTheAppTurnsForMe` |
| Android ends the app in the middle of a game | the same tray after the start | twofold:play |
| Out of a call, both phones turning cloths under two live pictures | the tray stays whole | twofold:call |
| How strong the light and the double beat feel in the hand | the right ones are asked for | PHONE: a virtual phone has no motor to feel |
| Whether the two sounds of cloth are pleasant | small and quiet by measurement | PHONE: only an ear can say whether cloth sounds like cloth |
