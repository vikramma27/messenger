# Edge cases: Hemline (dots and boxes on cloth)

Written while the game was built, 25 December 2026. The service decides, so its cases come first; then the hand, what is seen and said, the
table and its people, and the phone. App tests are in `HemlineTest` (the board) and `HemlineTableTest` (with the real service).

## The rules, at the service

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| A line closes two patches at once | both belong to the one who sewed it, and it is one more turn, not two | boxes.test.ts: one line can close two patches, and that is still one more turn |
| Three sides are from the others | the fourth side alone decides whose patch it is | boxes.test.ts: the fourth side closes the patch, whoever stitched the other three, and gives another turn |
| The last line of all closes a patch | the game ends, no further turn is given | boxes.test.ts: the game ends when no line is left, and most points win |
| Two people with the same number of points | cannot be: 25 points, or 31 with the gold thread, are odd | boxes.test.ts: two people can never end even: the points are always odd |
| Several of three or four have the most points | they share the first place; everybody even is a draw | boxes.test.ts: equal points are a draw for two, and a shared place for more |
| A line that is there already, one that is on no cloth, a word instead of a number, another's turn | refused, nothing changes | boxes.test.ts: a line that is there, a line that is not on the cloth, the wrong seat and nonsense are refused |
| Nonsense from every seat, thousands of times | nothing changes, nothing breaks | boxes.test.ts: nonsense from every seat changes nothing |
| The host switches the gold thread off | no patch is marked, every patch counts one | boxes.test.ts: gold thread marks three patches that count three; without the twist there are none |
| Somebody leaves in the middle | the patches stay theirs, the turn goes to the next who is there | boxes.test.ts: who leaves keeps the patches, and the others play on |
| Somebody has the most patches and leaves | stands behind everybody who stayed | boxes.test.ts: somebody who left is behind at the end of a full game too |
| One of two gives up, though ahead | the other has won | boxes.test.ts: giving up between two ends the game for the other |
| Everybody leaves in any order, at any time | the game always ends | boxes.test.ts: any lines, anybody leaving at any time: the game still ends |
| The service starts anew in the middle of a row | the same person goes on, the row is counted on | boxes.test.ts: a patch is closed, the service starts anew in the middle of the run, and the same person goes on |
| A saved game contradicts itself (a closed patch with an open side, a wrong number of lines, gold on no patch) | refused instead of played on | boxes.test.ts: a saved game that contradicts itself is refused |
| The time runs out in the middle of a row | the app sews the next line of the same person, who gets the full time for each | boxes.test.ts: the timer runs out in a run: the app stitches the next line of the same person, with the full time for each |
| A table for one, for five, or more people than places | refused | boxes.test.ts: a table for one, for five and with one phone more than there are places is refused |
| The computer has only bad lines left | opens the row that is worth least | boxes.test.ts: the computer opens the shortest row, and gives two patches with the line between them |
| The computer could take a long last row whole | leaves two patches when the rest is worth more | boxes.test.ts: the computer keeps the turn at the end: it leaves the last two of a long row when the rest is worth more |
| A computer thinks in a cloth of 84 lines | an answer in far less than the 10 ms allowed | boxes.test.ts: the computer plays well and answers quickly |
| A signal with a number that is on no cloth, or from somebody who is not at the table | not passed on | boxes.test.ts: where somebody holds the needle goes to the others at the table, and nothing else |

## The hand

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Each of the 60 and 84 lines | a touch in its middle sews it and no other | `HemlineTest.everyLineCanBeTouched` |
| Six by six on the smallest phone, the finger a little beside the line | the line meant is sewn | `HemlineTest.everyLineCanBeTouchedOnTheSmallestPhone` |
| Right on a pin, where four lines meet | nothing is guessed; the line under the cloth says how it is done | `HemlineTest.touchesThatMeanNothingSendNothing` |
| Drawn from pin to pin, also backwards | sewn; let go halfway, across a patch or along a sewn line: nothing | `HemlineTest.aLineIsDrawnFromPinToPin` |
| The finger slides on before it is lifted, or off the cloth | where it lets go counts; off the cloth takes it back | `HemlineTest.aFingerThatSlidesOnMeansWhereItLetsGo` |
| A second finger on the cloth | is no second line | `HemlineTest.aFingerThatSlidesOnMeansWhereItLetsGo` |
| Two or three quick touches | one line; the next only after the answer | `HemlineTest.oneTouchIsOneLine`, `HemlineTableTest.twoTouchesAtOnceAreOneLine` |
| The service refuses, or the answer never comes | the loose thread goes away again and the cloth can be used | `HemlineTest.oneTouchIsOneLine`, `HemlineTableTest.whatTheServiceRefusesChangesNothing` |
| Touched while another's line is still being sewn | the present is shown at once; the touch is never a line by mistake | `HemlineTest.aTouchShowsThePresentAndIsNoLineByMistake` |
| Touched while my own patch still unfolds | in my own row it is the next stitch | `HemlineTest.inMyOwnRowEveryTouchIsTheNextStitch` |
| The time runs out under the finger | was: the line was still sent, for another's turn. Now the newest table is asked | `HemlineTest.theTurnEndsUnderTheFinger` |
| Another table comes under the finger | nothing of the first one's hand stays | `HemlineTest.anotherTableBeginsAfresh` |
| A sewn line is touched | said so, nothing sent | `HemlineTest.aSewnLineSaysSo` |

## What is seen and said

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Movement switched off | was: the new line was missing until the act had passed. Now it lies there at once | `HemlineTest.withMovementOffTheEndIsThereAtOnce` |
| Opened later, or after the app was ended | the same cloth as for whoever watched | `HemlineTest.whoComesLaterSeesTheSameCloth` |
| Many lines at once after a tunnel | the present at once, and the right lines are offered | `HemlineTest.afterABreakThePresentIsShownAtOnce` |
| Colours cannot be told apart | each seat has its own weave and its own way to tie a thread down | `HemlineTest.theFourClothsDifferWithoutColour` |
| Nobody asked for hints | nothing is said or shown about a risk | `HemlineTest.onlyWithHintsSomethingIsSaidAboutARisk` |
| A screen reader | each patch says its four sides; each open side can be sewn by name | `HemlineTest.aScreenReaderCanSewEverything` |
| A row, a gold patch, two at once, somebody leaves, one line left | each has its own true words | `HemlineTest.everythingThatHappensIsSaid` |
| Two people share the first place | both are named as winners | `HemlineTest.aSharedPlaceIsNamedSo` |
| Large text, 320 dp, lying down, tablet, dark | cloth and controls are whole on the screen | `HemlineTest.smallestPhone`, `HemlineTest.lyingDown`, `HemlineTest.tablet`, `HemlineTest.largeText` |
| The game ends on a phone lying down or on a tablet | the banner comes down beside the keys; the quilt gives way and lies whole below it, not faded | `HemlineTest.lyingDownTheQuiltIsFree`, `HemlineTest.onATabletTheQuiltIsFree` |
| Two people finish upright: the card with the score between them is high | the quilt gets smaller and lies whole between the banner and the card | `HemlineTest.uprightTheQuiltIsFree`, `HemlineTest.onANarrowPhoneTheQuiltIsFree`, `HemlineTest.theQuiltMovesOnlyWhenItMust` |
| The others leave in the middle and one person is left | the words say who left and never speak of a finished quilt | `HemlineTest.whoWinsBecauseTheOthersLeftIsToldSo` |
| A game runs from the first to the last line | nothing on the stage moves its place | `HemlineTest.nothingMovesWhileAGameIsPlayed` |
| Events or a view this app does not know, damaged numbers | drawn as far as they go, never an end of the app | `HemlineTest.eventsThisAppDoesNotKnowAreLeftOut`, `HemlineTest.aDamagedTableDoesNotCrash` |
| A long row of the computer | each patch comes sooner after the one before, and no sound falls out of its act | `HemlineTest.anActIsShortAndARowGrowsQuicker`, `HemlineTest.everySoundFallsIntoItsAct` |

## The table, its people and the phone

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| No connection | nothing is offered, no touch is taken; a line on its way goes exactly once | `HemlineTableTest.aLineDuringALostConnection` |
| Phone and service both start anew in a row | row, gold and turn are as they were | `HemlineTableTest.aRowGoesOnAfterEverythingStartedAnew` |
| My time is up | the app sews something that gives nothing away | `HemlineTableTest.whenMyTimeIsUpTheAppSewsForMe` |
| One of three leaves | "Left" stands at the seat, the others play on | `HemlineTableTest.aThirdPersonLeavesAndTheOthersPlayOn` |
| The app is left in the middle and lines come meanwhile | all of them are there at once | `HemlineTableTest.leftInTheMiddleAndOpenedAgain` |
| A line after the end | nothing is offered, the service refuses | `HemlineTableTest.afterTheEndNothingIsTaken` |
| The needle over the cloth on the other phone, and a number that is on no cloth | arrives as one number; the odd one does not | `HemlineTableTest.twoPhonesSewTogether` |
| A patch is closed while its cloth is still falling into the frame | the point stood at the seat before the patch was seen; now it is counted when the patch lies there | `HemlineTest.theWordsKeepStepWithTheCloth` |
| My own turn while the pins still fall, or while my own line is pulled tight | the words said "You is looking for a line", and the bar still named the one before | `HemlineTest.theWordsKeepStepWithTheCloth` |
| A turn clock above the words | a sentence of two lines ran into the clock's thread; the words now keep to one | `HemlineTest.clockAndHands` |
| Text at twice the size | the line under the cloth was cut off in the middle of a word; now it is a short one, and whole | `HemlineTest.theWordsAreShortWithLargeText`, `HemlineTest.largeText` |
| Inside a video call, also on a small phone | the cloth stays whole under the faces | `HemlineTest.insideACall`, `HemlineTest.insideACallOnASmallPhone`, hemline:call |
| Android ends the app in the middle; the phone is turned | the same cloth, and the next line can be sewn lying down | hemline:play |
| Two phones, line by line | both show the same cloth; who resigns has lost | hemline:pair |
| An older app is invited | it says "Unknown game" and asks for an update | `GamesTest.aTableOfAnUnknownKind` |
| How a stitch, a patch and the hoop feel in the hand and sound from the phone | | PHONE: a virtual phone has neither a motor nor ears; the moments themselves are tested |
