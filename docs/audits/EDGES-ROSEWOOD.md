# Edge cases: Rosewood (carrom on a polished board)

Written while the game was built, 25 December 2026. The service moves the discs and decides, so its cases come first; then the shot as it is
seen, the hand, what is said, and the table with its people. App tests are in `RosewoodSimTest` and `RosewoodPlanTest` (the shot and its film),
`RosewoodTest` (the board and the hand) and `RosewoodTableTest` (with the real service).

## The board and the rules, at the service

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Any shot at all, thousands of them | nothing leaves the board, nothing lies in another coin, everything comes to rest | carrom.test.ts: whatever is played, nothing leaves the board, nothing lies in another, and it comes to rest |
| A coin that hangs over the edge of a pocket | falls when 60 of 100 parts of it are over it, not before | carrom.test.ts: a disc is in when 60 of 100 parts of its area lie over the pocket |
| The same shot from another side of the board | ends the same, turned | carrom.test.ts: the same shot from every side does the same |
| A place off the line, backwards, wider than the arrows, stronger than 100, a word for a number | refused, nothing changes | carrom.test.ts: only what a hand could do: on the line, forwards, not in a coin, not stronger than 100 |
| A coin lies on the base line | the striker cannot stand in it; between two it can if there is room | carrom.test.ts: the striker may not stand in a coin; between two coins it may, if there is room |
| The whole line is full of coins | was a dead end; then the striker may stand anywhere | carrom.test.ts: a line that is full of coins does not end the game: then the striker may stand anywhere |
| Nothing is touched | the turn is over, nothing else | carrom.test.ts: nothing touched: the turn is over, nothing else |
| A coin of the other's falls | it counts for them, and the turn is over | carrom.test.ts: a coin of one's own: ten points and another turn; one of the other's counts for them and the turn is over |
| The striker falls together with coins | mine come back and one more; theirs stays theirs | carrom.test.ts: what fell with it comes back too, and lies beside what is there already; carrom.test.ts: a coin of the other's that fell with it stays theirs |
| The striker falls and there is no coin to give | owed: the next one that falls goes back, and still gives another turn | carrom.test.ts: who has none owes it: the next one that falls goes back, and still gives another turn |
| The middle is taken when a coin has to go back there | it lies beside what is there | carrom.test.ts: what fell with it comes back too, and lies beside what is there already |
| Queen and own coin in one shot | covered at once | carrom.test.ts: in and covered by the same shot: thirty points at once |
| Queen in, then a miss, a coin of the other's, or a foul | she goes back to the middle | carrom.test.ts: not covered: back to the middle, for a miss, for a coin of the other's only, and for a foul |
| Queen and striker in one shot | she comes back at once | carrom.test.ts: queen and striker together: she comes back at once |
| The last coin falls before the queen is covered | does not count and comes back | carrom.test.ts: the last coin does not count before she is in and covered: it comes back, and the turn is over |
| My last coin is pocketed by the other | I have won, whatever the points say | carrom.test.ts: two people: all nine in wins, however many points the other has; also by the other's hand |
| Nobody pockets anything any more | after twenty shots for each person the points decide | carrom.test.ts: a game that does not get on ends: so many shots without fewer coins, then the points decide |
| Coins that come and go, for ever | do not keep a game alive | carrom.test.ts: the count begins again only when fewer coins lie there than ever: coins that come and go do not keep a game alive |
| Equal points at that end | a draw | carrom.test.ts: equal points when the shots run out are a draw |
| Powder asked for twice, or in the plain rules | refused | carrom.test.ts: powder: once a game, for one's own shot, and the board is three times as smooth |
| Somebody leaves while the queen waits for them | she comes back, the others play on, who left is last | carrom.test.ts: leaving: with two the other has won; with more the others play on, the queen that waited comes back, who left is last |
| Somebody leaves when no shot is left | there is still one | carrom.test.ts: somebody leaves when the shots are nearly used up: there is still one |
| A saved game contradicts itself (two coins in one place, a coin nowhere, a queen covered by nobody) | refused instead of played on | carrom.test.ts: a state that cannot be is refused |
| The service starts anew at any moment | every state comes back as it was | carrom.test.ts: every state comes back as it was |
| A shot takes six seconds to be seen, and the next has fifteen | the next time, and the app's own shot, begin when it has been seen | carrom.test.ts: the next turn's time and the computer's shot wait until the shot was seen; the live aim passes |
| The time is up | nobody shoots, the turn goes to the next one at once; after three in a row the app plays | carrom.test.ts: when the time is up the turn goes to the next one at once, without a shot; who misses three in a row is played for; `RosewoodTableTest.whenMyTimeIsUpTheTurnPassesOn` |
| Coins in a row: the second, third, sixth; the last coin of the game; a miss after them | counted by the service, told from the second on, one cord round the field for each; a miss and they fall | carrom.test.ts: shots in a row are counted: each that earns the next one, from the second on they are told, a miss ends it; `RosewoodTest.coinsInARow` |
| A game that began before runs were counted; a snapshot with a count that cannot be | goes on from nought; refused | carrom.test.ts: a game from before the runs were counted goes on; a count that cannot be is refused |
| The celebration of a run is in the way of the next shot | a touch ends it at once, the words stay | `RosewoodTest.aRunIsToldInWordsAndCanBeSkipped` |
| The number on the bar of force and what is sent | the same | `RosewoodTest.theBarSaysWhatIsSent` |
| The time is up while the queen waits for her cover | she goes back to the middle, the turn passes | carrom.test.ts: the time is up while the queen waits to be covered: she goes back, and the turn passes |
| A coin falls with two seconds left on the clock | the clock stands full while the shot is seen, then the whole time runs | `RingTest.aNewTurnOfMineHasItsWholeTime`, `RingTest.aNewTurnOfTheOtherHasItsWholeTime`, `RingTest.aNewTurnHasItsWholeTimeWithoutMovement` |
| A live aim with a number that means nothing | not passed on | carrom.test.ts: the next turn's time and the computer's shot wait until the shot was seen; the live aim passes |

## The shot as it is seen

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Phone and service work out the same shot | every bit is the same after it, in 92 shots of every kind | `RosewoodSimTest.everyShotOfTheServiceEndsTheSameBitForBit` |
| A film ends elsewhere than the service says | cannot be seen: the last picture is what the service sent, and nothing jumps on the way there | `RosewoodPlanTest.everyShotEndsAsTheServiceSays`, `RosewoodPlanTest.nothingJumps` |
| The app shows longer than the service waits | they are the same length, for every table there is | `RosewoodPlanTest.theServiceWaitsAsLongAsThePhoneShows` |
| A shot this phone cannot work out: damaged numbers, a kind of event it does not know | no film, the board as it is, never an end of the app | `RosewoodPlanTest.nonsenseDoesNotStopTheTable` |
| Twenty clicks in a tenth of a second | the loudest are heard, by the strength of the hit | `RosewoodPlanTest.soundsFollowTheShot` |
| Touched while a shot runs | the end at once; the touch is no shot | `RosewoodTest.aTouchSkipsWhatIsShown` |
| The names at the table know the score before the coin has fallen | was so; the score now changes when the coin hangs in its net | `RosewoodTest.nothingIsToldBeforeItIsSeen` |
| Movement switched off | the end is there at once, no frame is asked for | `RosewoodTest.withoutMovementEverythingStandsAtOnce` |
| Opened later, in any state | the same board as for whoever watched | `RosewoodTest.everyTableCanBeOpened`, `RosewoodTableTest.leftInTheMiddleAndOpenedAgain` |
| From the first shot to the last | nothing on the stage moves its place | `RosewoodTest.nothingOnTheStageMoves` |

## The hand

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Pulled as far as it goes, or further | the hardest shot, not more | `RosewoodTest.pulledBackAndLetGoTheStrikerIsShot` |
| Pulled back to the start, or forwards | no shot | `RosewoodTest.pulledBackToTheStartIsNoShot` |
| Pulled far to one side | never wider than the arrows, and always a shot the service takes | `RosewoodTest.neverWiderThanTheArrows`, `RosewoodPlanTest.everyShotOfTheHandIsAllowed` |
| The system takes the finger away (a call, the back gesture) | no shot | `RosewoodTest.aTouchTheSystemTakesAwayIsNoShot` |
| Slid and pulled in one touch | first the place, then the thread | `RosewoodTest.slidAndPulledInOneTouch` |
| A coin lies in the middle of the line while somebody else's striker waits there | it was drawn over the coin; now it stands at the nearest free place, for everybody who looks on | `RosewoodPlanTest.aWaitingStrikerLiesOnNoCoin` |
| Slid into a coin on the line, or off its end | stands at the nearest free place | `RosewoodTest.offTheEndOfTheLineItStops`, `RosewoodPlanTest.theStrikerFindsTheNearestFreePlace` |
| Two quick shots, two shots at once | one goes | `RosewoodTest.oneShotForOneTurn`, `RosewoodTableTest.twoShotsAtOnceAreOne` |
| The service refuses, or the answer never comes | the striker is back on the line and can be shot | `RosewoodTest.oneShotForOneTurn`, `RosewoodTableTest.whatTheServiceRefusesChangesNothing` |
| The second shot, and every one after it | the finger was not heard until the table was opened again; now each touch asks for the table that lies there | `RosewoodTest.theHandIsThereForEveryShot`, `GamesTest.rosewoodAgainstTheApp` |
| The table goes on under the finger (time up, the other left) | the striker is let go of, nothing is sent | `RosewoodTest.theTableGoesOnUnderTheFinger` |
| Something else changes while I pull (a name, who is here) | the thread stays in the hand | `RosewoodTest.freshNamesDoNotTakeTheStrikerAway` |
| Another's turn | the board only shows | `RosewoodTest.onAnothersTurnTheBoardOnlyShows` |
| No fine movement possible, or a screen reader | every coin that can be reached is named, with three strengths; the striker moves by name | `RosewoodTest.aimAtACoinWithTheKeys`, `RosewoodTest.withAScreenReader` |
| "Aim at" a coin, then the striker is moved | aims at the same coin from there, or at the next it can reach | `RosewoodPlanTest.aimedAtACoinTheStrikerMeetsIt`, `RosewoodTest.withAScreenReader` |
| "Aim at", then changed one's mind | Cancel, or a touch beside a coin | `RosewoodTest.aimingCanBeGivenUp` |
| Powder touched, then touched again | not used | `RosewoodTest.powderIsForOneShot` |
| The host switched powder off | no button for it, and the rules do not name it | `RosewoodTest.plainRulesHaveNoPowder` |
| The long line shows something else than what happens | it is worked out like the shot | `RosewoodPlanTest.theLongLineIsTheTruth` |
| The phone is turned with the striker to one side | it stands where it stood | `RosewoodTableTest.turnedWithTheStrikerToOneSide` |

## The table, its people and the phone

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Large text, 320 dp, lying down, tablet, dark | the board and the controls are whole on the screen | `RosewoodTest.largeText`, `RosewoodTest.onASmallPhoneTheFinishedBoardIsFree`, `RosewoodTest.lyingDown`, `RosewoodTest.tablet` |
| The longest words of every scene, on the smallest phone, with the largest text, in a call, while a coin is chosen | sentences were cut after one line with large text; now none is, and the seats keep to one thing | `RosewoodTest.nothingIsCutOnTheSmallestPhone`, `RosewoodTest.nothingIsCutWithLargerText`, `RosewoodTest.nothingIsCutWithTheLargestText`, `RosewoodTest.nothingIsCutLyingDown` |
| Pale and dark cannot be told apart by colour | they differ in rim and holes, the queen has a knot, each striker its seat's shape | `RosewoodTest.nothingIsToldByColourAlone` |
| A foul, a debt, the queen, the last coin, few shots left | each has its own true words | `RosewoodTest.whatIsSaidOfAShot` |
| The aim of somebody else, live | arrives as one small number, at most four times a second | `RosewoodTest.myAimIsToldLive`, `RosewoodPlanTest.theLiveAimIsOneSmallNumber`, `GamesTest.rosewoodOnTwoPhones` |
| No connection | nothing is offered, no touch is taken; a shot on its way goes exactly once | `RosewoodTableTest.aShotDuringALostConnection` |
| Phone and service both start anew after a shot | every coin, the powder and the turn are as they were | `RosewoodTableTest.everythingStartedAnewInTheMiddle` |
| One of three leaves | "Left" stands at the seat, the others play on | `RosewoodTableTest.aThirdPersonLeavesAndTheOthersPlayOn` |
| A shot after the end | nothing is offered, the service refuses | `RosewoodTableTest.afterTheEndNothingIsTaken` |
| A whole game against the app, to the next round | the other one begins then | `GamesTest.rosewoodAgainstTheApp` |
| Android ends the app in the middle; the phone is turned; no connection | the same board, and the next shot can be made | rosewood:play |
| Two phones, shot by shot | both show the same board; who resigns has lost | rosewood:pair |
| A wide screen is folded in the middle of a game | the table is still open on both | rosewood:pair |
| An answer of the service comes in the moment the page that asked is left | the app could end; now the answer is let go of away from the page | `PartsTest.anAnswerNobodyWaitsForIsNotLetGoByTheThreadThatAsked` |
| Inside a video call; another call puts it on hold and it comes back | the board stays whole under the faces, and is shot at, on hold too; the faces are there again after it | rosewood:call |
| An older app is invited | it says "Unknown game" and asks for an update | `GamesTest.aTableOfAnUnknownKind` |
| How a hit feels in the hand and sounds from the phone | | PHONE: a virtual phone has neither a motor nor ears; the moments and strengths themselves are tested |
