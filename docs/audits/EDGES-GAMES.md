# Edge cases: games

Read by a fresh reader on 25 December 2026, then each case brought about on purpose, against the real service.

## What was wrong and is repaired

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| A game in which nobody has anything to say, against the computer above all | an empty strip as high as a finger stood above the seats in every game; what there is to say stands in the bar, in place of the name of the game, so that the board never moves for it | `GamesTest.noEmptyStripAboveTheBoard`; `GamesTest.theBoardNeverMovesForNews` |
| The app goes to the background while it is my turn | the phone woke itself again and again | wake.test.ts: a game: connecting, looking and going away wake nobody; only what happens at the table does |
| The app is ended while it is my turn, and connects again | "Your turn" sounded again each time | `TableEdgesTest.aTurnIsSaidOnceAlsoAfterANewStart` |
| Nudged in one turn, and again in a later one | the second nudge was not heard | `TableEdgesTest.aNudgeInALaterTurnIsHeardToo` |
| Called back to the table without a connection | never heard | `TableEdgesTest.aCallBackWaitsForThePhone` |
| A table is left on one of my two phones | the other kept a row that could not be opened or removed | `TableEdgesTest.aTableLeftOnTheOtherPhoneGoesQuietly`; edges.test.ts: left on one phone: the person's other phone hears it, the first is not told what it did itself |
| Somebody deletes the account during a game that is then finished | they came back in Head to head | edges.test.ts: an account deleted during a game does not come back with its result |
| From one open table to another by its notification | the others read "not at the table", and it rang on the open board | `TableEdgesTest.fromOneTableToTheOther` |
| The opening is touched away and a move made during the count-in | "The service said no (not_yet)" | `TableEdgesTest.noMoveDuringTheCountIn` |
| Refusals without a sentence | a code was shown | `StartEdgesTest.everyRefusalOfTheServiceHasASentence` |
| Hushword: found the word, then left | the win became a loss | words.test.ts: who has found the word and then leaves keeps the place |
| Without a timer: somebody guesses every few hours | nudged and stopped although they had just moved | edges.test.ts: who still guesses is not nudged and not stopped; who has done nothing for so long is |
| Back while a table is still being opened | the game jumped up over the page one had gone to | `TableEdgesTest.goingBackWhileATableIsOpened` |
| Messages read in the chat over the table | they rang and stayed unread | `TableEdgesTest.whatComesIntoTheChatOverTheTableIsRead` |
| The invitation to a new table cannot be sent | an empty table stayed and counted | `TableEdgesTest.noEmptyTableStaysWhenTheInvitationFails` |
| A stored table without seats | nobody could have connected | edges.test.ts: a stored table that cannot be read harms nobody |
| The timer is switched on, and the next tap ("10 s", "Start the game") comes before the service has answered | the tap was lost without a word: the game had 30 seconds instead of 10 | the choices go out in the order of the taps and show at once, the start waits for them; `GamesTest.noChoiceBeforeTheStartIsLost` |
| A timer is switched on and somebody plays against the computer | the service took no notice of it: no time ran, nothing counted down | api.test.ts: against computers alone the timer runs too: the full time for each turn, played for when it is up, at rest after three; the computer has none; `GamesTest.theTimerRunsAgainstTheComputer` |
| Alone against the computer with a timer, and the phone goes away | the time stands still; full time after | api.test.ts: alone against computers, and the phone goes away: nobody waits, so the time stops, nothing is played, and it is the full time after |
| The countdown is not noticed (a thin thread and small letters) | a ring with large seconds that empties; it stays, full and quiet, while a computer moves | `RingTest.theRingCountsDownAndStaysWhileAComputerMoves` |
| The first turn after the count-in | the count-in was added twice: the clock showed three seconds more than the service gave | `RingTest.theCountInIsCountedOnce` |
| Each turn begins with a moment to watch the last move | the clock counted "3, 2, 1" there; now it stands full | `RingTest.theMomentToWatchIsNoCountIn` |
| Sentences that were not true (ten minutes, a week, "took you out", "up to a day") | corrected; when a table goes is now worked out from the table itself | `TableEdgesTest.aForgottenTableSaysWhenItGoes` |
| Hushword: others are done while I still guess | not said anywhere; now it is | `TableEdgesTest.inHushwordTheOneWhoStillGuessesHearsThatOthersAreDone` |
| Any game: the end, with the banner and the page's own card | the winner, the draw or "All pairs found" stood on both; the card keeps the places and "Head to head", else it is only the button | `EndsTest.theWinnerIsSaidOnce`, `EndsTest.theWinnerIsSaidOnceWithTheLargestLetters`, `EndsTest.theWinnerIsSaidOnceLyingDown`, `EndsTest.theWinnerIsSaidOnceOnATablet` |
| Any game: the call is on hold while the table is open | "On hold" lay across the dimmed buttons, names and points looked out from behind it, and the dimmed buttons could still be pressed; now its place says only that, what everybody has, and the way back | `TableRoomTest.onHoldNothingLiesUnderTheWords`, `TableRoomTest.onHoldWithTheLargestLetters`, `TableRoomTest.onHoldOnTheSmallestPhone`, `TableRoomTest.onHoldOnTheSmallestPhoneWithTheLargestLetters`, `TableRoomTest.onHoldLyingDown`, `TableRoomTest.onHoldLyingDownWithTheLargestLetters`, `TableRoomTest.onHoldOnATablet`, `TableRoomTest.onHoldOnATabletLyingDown` |
| Hushword, one word: the answer to a guess is slow | the sent word vanished from its row until the answer came; now it stands there until its letters turn over, or until the next one is typed | `CardsAndWordsTest.theSentWordStaysInItsRowUntilTheAnswerComes` |
| Hushword, one word: nobody finds it, or both give up | pieces of the empty rows and half of "Gave up" looked out between the cards of the result; now the loom steps back and the cards stand together | `CardsAndWordsTest.nobodyFoundTheWordAndTheLoomStepsBack`, `CardsAndWordsTest.nobodyFoundTheWordOnTheSmallestPhone`, `CardsAndWordsTest.nobodyFoundTheWordLyingDown` |
| Half a word is typed when the app lock closes over the table | the letters were gone | `TableEdgesTest.aHalfTypedWordStaysThroughTheLockAndATurnedPhone` |
| A table is left in the list while "Your turn" stands outside the app | the notification stayed | `TableEdgesTest.aTableLeftOnTheOtherPhoneGoesQuietly` |
| A table is left while an answer about it, or a word the service had sent before, is still on its way | the table came back into the list | `TableEdgesTest.wordFromBeforeTheLeavingDoesNotBringTheTableBack` |

## Hushword together: one word after the other (26 December 2026)

What holds for the four words themselves is in `EDGES-FOURWORDS.md`; here is what came with their order.

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| A guess for a word that is still to come, also when it hits it by chance | refused, nothing is told by it | words4.test.ts: one word after the other: a found word is looked at for a moment in which nobody guesses, then the next begins for all at once |
| Somebody is quicker than the others with the next word | nobody can guess in the moment between two words; the next one begins for all in the same second | words4_live.test.ts: a race for the last row: one takes it, the other is told that the word is closed; the next word begins for both at once |
| The service starts anew in that moment | the next word begins all the same | words4_live.test.ts: the next word begins by itself, also when the service was started anew in that moment |
| The timer | none runs between two words; with the next one everybody has a whole new time | words4_live.test.ts: between two words no timer runs, and with the next one everybody's time begins anew |
| The computer types when somebody else finds the word | what it typed is forgotten, and nothing of it is seen at the next word | words4.test.ts: a computer player types what it then sends, and thinks again when that has become useless; `FourWordsTest.whatTheOtherOneTypesIsThereAndGoesWhenItIsSent` |
| A guess waits for the connection, and its word is done meanwhile | it says so and never counts for the next word | `FourWordsTest.aGuessThatWaitedForAWordThatIsDoneIsNotSent` |
| A word that is done is looked at again while the others go on | a touch or a swipe takes it; a letter typed, or the next word, leads back | `FourWordsTest.aWordThatIsDoneCanBeLookedAtAgain` |
| A word that is still to come is touched | it says after which word it comes; nothing changes | `FourWordsTest.aGuessGoesToTheWordOnTheLoom` |
| Somebody types while the next word is still being strung | the letter stands there at once | `FourWordsTest.aRevealNeverHoldsAnybodyUp` |
| What a word brought, on every size of screen and text | it takes the place of the keys and is whole there | `FourWordsTest.onTheSmallestPhoneWithTheLargestText`; `FourWordsTest.inHalfAScreen` |
| The points in the narrow place of a phone that lies down, with double text | the second person's number was cut in half; now it is as large as its place allows | `FourWordsTest.lyingDownUnderTheBarsWithTheLargestText` |
| Hardly any height (a third of a screen) and a timer | the page counts the line of news when it says how low it can get, and is moved with a finger below that; before, the board got too low to be read | `FourWordsTest.inHalfAScreenWithATimer` |
| One word, lying down, double text | the words EXTRA TIME lay behind the rows, "Costs a guess" was cut and two names side by side had two sizes; now the words have their own room between the rows, the lamp's picture gives way to its text, and the names share one size | `CardsAndWordsTest.theWordsOfExtraTimeStandBetweenTheRows`; `CardsAndWordsTest.theKeysStayWholeLyingDownWithTheLargestText` |
| Three to six people and computers | more rows (eight, nine); all race for the same ones; who leaves drops out and the others play on; whoever stays last has won | words4.test.ts: three to six people: the same game with a few more rows; whoever leaves drops out, the others play on; the last one left has won; words4_live.test.ts: three at the table: each hears the letters of both others, all race for the same rows, and when one leaves the others go on |
| The letters of up to five others on a phone of 360 dp, of 320 dp, with double text, lying down, on a tablet | a strip for each with name, points and five places; nothing is cut, the letters are never smaller than 9.5 dp in the strips, and the board keeps its room; where there is no height for strips they stand beside the points | `FourWordsTest.severalPeopleOnAPhone`; `FourWordsTest.severalPeopleOnTheSmallestPhone`; `FourWordsTest.severalPeopleWithTheLargestText`; `FourWordsTest.severalPeopleLyingDown`; `FourWordsTest.severalPeopleOnATablet` |
| The end of a game of four words, on any phone | the loom looked out half covered between the cards, and at 320 x 568 "Play again" lay below the edge; now the loom steps back (the closing page tells all four words), and where there is little room the score and the next round come first | `FourWordsTest.onTheSmallestPhone`; `FourWordsTest.onALowPhone`; `FourWordsTest.lyingDown` |
| One person alone | the same game: four words, the next one by itself, points for each, one end for all four; eight rows, two of them extra time (a word found there brings no 5 points), the lamp once for each word | words4.test.ts: alone: four words one after the other, six rows for each and two of extra time, the lamp once for each word; `FourWordsTableTest.aloneFourWordsOneAfterTheOther`; `FourWordsTest.aloneOnAPhone` |
| Alone: all found in time, one only in extra time, stopped, left | won only with all four within six rows each; every end shows all four words | words4.test.ts: alone it is won with all four words within their six rows; stopping or leaving ends it at once, and all words are shown; `FourWordsTest.aloneAllFourWordsAreAWin` |
| A tablet, held upright or lying down | the loom takes the height it has: letters of at least 60 dp, no third of the board is empty | `FourWordsTest.theLoomFillsAnUprightTablet`; `FourWordsTest.theLoomFillsATabletLyingDown` |
| The end on a wide stage | the places step back, the winner's card covers none of them, and the cards stand together in the middle | `FourWordsTest.theEndStandsTogetherOnATablet`; `FourWordsTest.theEndStandsTogetherOnATabletLyingDown`; with the list of games beside it `FourWordsTest.theEndIsWholeBesideTheListOnATablet`; fourwords:tablet; `FourWordsTest.theBannerMakesRoomForTheResult` |
| The end on a phone, upright or lying down | the same, and nothing stands on something else | `FourWordsTest.theEndStandsTogetherOnAPhone`; `FourWordsTest.theEndStandsTogetherOnAPhoneLyingDown` |
| Alone, and the service is from before four words for one person | it stays one word, and the page before the start says "Two or more players" over the four words | `FourWordsTest.aloneTheLobbyPromisesOnlyWhatTheServiceKnows` |
| Alone, small phone, double text, lying down, tablet | nothing cut, the line before extra time stands between two rows | `FourWordsTest.aloneOnTheSmallestPhoneWithTheLargestText`; `FourWordsTest.aloneLyingDown`; `FourWordsTest.aloneOnATablet` |
| One person with two phones, one of them with an app that knows four words only for several | that phone says "Unknown game" and draws nothing; without this it told "Nobody found anything" after a game with found words | words4_live.test.ts: one to six seats whose apps know it; with an older app, or when the host wants it, it is the one word |
| Alone with an app from before, or a game of one word that runs while the app is updated | one word to its end; the next round is four | words4_live.test.ts: one alone: four words one after the other, the next by itself; an app that was updated meanwhile is known for this too; a game of one word that is running stays one word |
| Several computers type at once | the letters of each are seen in their own strip | `FourWordsTableTest.withTwoComputersTheLettersOfEachAreSeen` |
| Three at the table and one has an older app | one word for all, and the lobby says why | words4_live.test.ts: one to six seats whose apps know it; with an older app, or when the host wants it, it is the one word |

## Join, and a game that begins together (28 December 2026)

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| "Join" on the page of the call | the list of chats, then the page of games, then the table coming in; now the table is there from the first picture on, and back leads to the page of games as before | `JoinTest.fromTheCallOverTheListOfChats`; `JoinTest.fromTheCallOverAChat` |
| Played, "Play again" twice, then both leave the page of the table (back arrow, Android's back, Home and the call again) | the line "Back to the table" goes on both phones, More offers a new game; the other one can ask to another kind, and a third game comes after that | `TableGoesTest.afterTheLastRoundBothAreFreeForAnotherGame` |
| The finished table is removed by the host, then by the guest | the call shows nothing of it on either phone | `TableGoesTest.removedByTheOneAndByTheOther` |
| A game still runs while both are on the page of the call | the line stays as the way back; it goes by itself when the game is over | `TableGoesTest.aRunningGameKeepsTheWayBackUntilItIsOver` |
| A new game is made in the call while another one still runs | the other one is asked; when the new one is over, the way back to the old one stands there again | `TableGoesTest.aNewGameWhileOneStillRuns` |
| One stays at the finished table and wishes for another round, the other is back in the call | a question with "Not now" and "Join"; "Not now" gives the seat back, and it does not come again | `TableGoesTest.theWishForAnotherRoundIsAskedInTheCallAndRefused` |
| The host begins another round while the guest is back in the call | the guest is asked, joins, and the round begins | `TableGoesTest.anotherRoundIsJoinedFromTheCall` |
| Whoever wished for another round goes back to the call too | the question goes, nobody waits there | `TableGoesTest.aWishWhoseOwnerHasGoneIsNoQuestion` |
| A table is opened from the call, and nobody is at it before the game began | nothing of it is left in the call | `TableGoesTest.aTableNobodyIsAtBeforeTheGameBegan` |
| Both go back to the call while the game is only opening | the opening is broken off, the table is as before the start, and the call shows nothing of it | `TableGoesTest.bothGoDuringTheOpening` |
| One still stands at the finished table while the other one asks to a new game from the call | the question stands above that table too, not only once it is left | `CallLooksTest.theAskOnTheLineAndInTheSmallWindow` |
| A table is left or removed, and its page is still in sight on the way out | the page stays as it was; it used to turn into the grey rows of a table that is only being fetched | `BeginTogetherTest.thePageOfALeftTableStaysAsItWasOnTheWayOut` |
| The game ends while one phone has no line, and the service is started anew | the line of the table goes with the next answer of the service | `TableGoesTest.theLineWasGoneWhenItEnded` |
| The table is too old for the service, or removed there | nothing leads to it | `TableGoesTest.theTableIsNotAtTheServiceAnyMore` |
| Three in a call: over, a wish, one refuses, a new game from the third | each phone by itself: gone, asked, gone, asked anew | `TableGoesTest.threeInACall` |
| What More offers while a game runs, as host and as guest | the way back, and below it a new game; without a running game only the new game | `CallLooksTest.moreOffersTheWayBackAndANewGame` |
| A second game in the same call after both left the first table | the call kept the first table: its page offered only the way back to a table that was gone, and the ask of the other person could be passed over; now the call forgets a table that is left for good | `CallTest.anotherGameInTheSameCall` |
| "Contact is coming" on one's own picture when the game has begun | not said any more: they are there | `CallTest.theAskIsSeenEverywhereAndAnswered` |
| From the call to its table on a slow phone | the page of the call was closed at once, and an empty sheet, then black, stood there until the table was drawn; now the call stays in sight until the table covers it | `SmallWindowTest.theCallStaysInSightUntilTheTableCoversIt` |
| The table needs longer than four seconds to be drawn | the page of the call closed after four seconds whatever happened, and black stood there for up to three more; now it goes only when it is covered | `SmallWindowTest.theCallWaitsForATableThatComesLate` |
| The table is slow to load when it is joined from a notification | the window kept its first picture back for up to three seconds; newer Android shows it after one second all the same, black; now 0.8 s at most, then the table that is still loading is shown | `JoinTest.fromTheNotification` |
| Call and app side by side on a divided screen | nothing covers the page of the call there: it goes when the table stands beside it | `SmallWindowTest.onADividedScreenTheCallGoesWhenTheTableStandsBesideIt` |
| The table does not come at all | the page of the call closed all the same; now it stays, an ordinary page again | `SmallWindowTest.aTableThatDoesNotComeLeavesTheCallWhereItWas` |
| "Join" on the line of the call over another page, and in the notification | the page of the call opened once more on the way; the app now sits down itself and goes straight to the table | `JoinTest.fromTheLineOfTheCall`; `JoinTest.fromTheNotification` |
| "Join" with the app not running | the first picture was the page of games; now it is the table | `JoinTest.withTheAppNotRunning` |
| "Join" with the lock of the app on | the lock first, with nothing of the table over or under it, then the table at once | `JoinTest.withTheAppLocked` |
| From an invitation in a chat, and from the page of games | the table comes as every page, and back leads where it was opened | `JoinTest.fromAChatAndFromThePageOfGames` |
| The host starts and somebody has not the table open | the game began without them and their time ran; now the table waits, says for whom, and the host may begin without waiting | `BeginTogetherTest.theHostSeesForWhomTheTableWaits`; api.test.ts: started together: the table waits until everybody is there, then the opening runs for both, and the first turn has its full time after it |
| A guest waits, or the app of somebody goes away while the table waits | it says for whom; it begins when they are back | `BeginTogetherTest.aGuestWaitsForTheHost`; `BeginTogetherTest.itWaitsForAnAppThatIsAway` |
| Somebody loses the line, or goes away, during the opening | the opening stops on every phone, no time was lost, the table waits again and says why, then a new opening | `BeginTogetherTest.anOpeningThatIsBrokenOffSaysWhy`; api.test.ts: the opening is broken off when somebody goes away: no turn was lost, the table waits, says why, and begins anew |
| Somebody leaves the table during the opening | counted as a lost game; now nobody has lost, and the table does not begin by itself with whoever is left | `BeginTogetherTest.leavingDuringTheOpeningIsNoLostGame` |
| Three people and a computer player | it waits for all people, never for a computer; who it waits for may leave | api.test.ts: three people: it waits for all of them; the one it waits for may leave, and a computer player waits with the others |
| An older app at the same table, as host or as guest; computers alone | an older host starts as before; an older guest sees no opening and loses no time by it; alone nothing is waited for | api.test.ts: the host does not want to wait, a round after a round, computers alone, and an older app |
| The service starts anew while a table waits or opens | the same table, the same moment | api.test.ts: a table that waits, and one in its opening, are the same after the service starts anew |
| The table comes late to one phone, or its page opens in the middle of the opening | the opening goes on from the moment that all share, so that both end together | `BeginningTest.itGoesOnFromTheMomentThatAllShare` |
| Coming back to a game that runs | no opening | `BeginTogetherTest.comingBackHasNoOpening` |
| Another round at the same table | a shorter opening, for all at once | `BeginTogetherTest.anotherRoundHasAShortOpening` |
| The board is touched during the opening | nothing goes through until it is over | `BeginningTest.noTouchGoesThroughUntilItIsOver` |
| Silent mode, sounds of games off, a call that goes on | nothing is heard in the first two; quiet under the voices in the third | `BeginningTest.whatIsHeard` |
| The person wants no movement | a calm 3, 2, 1 without the scene | `BeginningTest.withoutMovement` |
| A small phone, six people, under the faces of a call, lying down, a tablet | everything has its place, by day and by night | `BeginningTest.small`; `BeginningTest.underTheFacesOfACall`; `BeginningTest.lying`; `BeginningTest.tablet` |
| Somebody who does not see it | the game, who plays, who begins, and the seconds are said | `BeginningTest.itIsSaid` |

## Shades: turns that run by themselves (28 December 2026)

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Nothing in the hand fits | was: one had to find and press "Draw a card", then "Pass"; now the hand shakes its head, a card comes by itself, and if it does not fit either the turn ends in the same act and the next one's time begins there | `vannam.test.ts: ${seats} people: nothing fits, the table draws; what does not fit either ends the turn in the same step`; `shades_live.test.ts: nothing fits: the card comes after the moment, not before it, and the next one's time starts then` |
| The card that came fits | it lies beside the pile for 5 s: a touch plays it, no touch keeps it, for 2, 3 and 6 people | `vannam.test.ts: ${seats} people: the drawn card fits: it is offered, a touch plays it, no touch keeps it`; `ShadesTest.theDrawnCardThatFitsIsPlayedByATouch` |
| Something fits, but one would rather draw | a touch on the pile, which says "or draw" | `vannam.test.ts: ${seats} people: something fits, but one would rather draw`; `ShadesTest.aTouchOnThePileDrawsInstead` |
| The time is up while somebody is there | one card is drawn and the turn goes on; no card is played for them; when everybody is idle the table rests | `shades_live.test.ts: whoever is there has no card played for them, however often the time runs out; with everybody idle the table rests` |
| The person and the table act in the same instant | one card, never two; the refusal that comes too late is not shown | `shades_live.test.ts: the person and the table act in the same instant: one card, never two` |
| The five seconds end while a colour or a person is being chosen for the offered card | the choice closed under the finger; now it has 7 s more, once, and only from the phone whose turn it is | `shades_live.test.ts: whoever chooses a colour for the offered card is not hurried; who goes back, or somebody else, changes nothing`; `ShadesTest.aColourForTheDrawnCardIsChosenInPeace` |
| The person is away from the screen while a card is offered, in a game without a timer | the moment begins when they come | `shades_live.test.ts: without a timer a drawn card waits for whoever is not looking, and its moment begins when they come` |
| The service starts anew while a table is about to draw | it goes on | `shades_live.test.ts: the service starts anew while a table is about to act: it goes on` |
| An older app, with its two keys, at the same table | they work when pressed in time | `shades_live.test.ts: an older app at the table: its draw and its pass still work when they come in time` |
| A table that was running before the change | loads in every phase and goes on with its deck | `vannam.test.ts: tables that were running before turns ran by themselves go on, in every phase` |
| The service draws while the last card is still flying | the phones and the service count the same time, asserted on both sides | `vannam.test.ts: the phones and the service count the same time for what is shown`; `ShadesTest.thePhonesAndTheServiceCountTheSameTime` |
| The pile is empty when the table draws by itself | the played cards are turned first | `vannam.test.ts: ${seats} people: an empty pile is turned, also when the table draws by itself` |
| A touch while four cards still fly | counts; nobody waits for an effect | `ShadesTest.aTouchCountsWhileAnEffectStillEnds` |
| Weak colour sight, by day and by night | the four colours and black are far apart in all three kinds, and the small shape in the corner says it again | `ShadesTest.theFourColoursAreFarApartForEveryEyeByDayAndByNight` |
| Ten cards in the hand at 320 dp | each can be told by the strip that is seen | `ShadesTest.smallest`, its picture looked at |
| The first game | three short pictures, once, skipped by a touch, and a card can be played while they lie there | `ShadesTest.theFirstGameExplainsItselfOnceAndNeverStandsInTheWay` |
| "Last card!" forgotten, or not said by somebody else | the key is there only then | `ShadesTest.theLastCardIsCalledBeforeItIsPlayedOrJustAfter` |

## What was right and had no test

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| A second quick touch while a move is on its way | one move | `TableEdgesTest.aSecondQuickTouchIsNoSecondMove` |
| The app is ended while a move waits for the connection | still my turn, the next move counts once | `TableEdgesTest.anAppEndedWhileAMoveWaitsKeepsTheTurn` |
| My other phone makes the move | "Your turn" goes here too | `TableEdgesTest.aMoveOnTheOtherPhoneTakesYourTurnAway` |
| What was written down of the tables is damaged | left out | `TableEdgesTest.damagedSavedTablesAreLeftOut` |
| The phone is full while tables and scores are written down | the game goes on | `TableEdgesTest.aFullPhoneDoesNotStopTheGame` |
| Scores without a connection | the last ones | `TableEdgesTest.scoresWithoutAConnection` |
| Old tables | they go after their time, and say so two days before | edges.test.ts: what is old goes: messages, invitations, tables; and files nobody finished; `TableEdgesTest.aForgottenTableSaysWhenItGoes` |
| Ten open tables, a computer at a full table, computers left alone, the host leaves a game of three | refused, refused, the table goes, the next person leads | edges.test.ts: ten open tables, a full table, computers alone, a host who leaves in the middle |
| A table of a game that is no longer in the app | said, and nothing else offered | `TableEdgesTest.aTableOfTheGameThatWasTakenOut` |
| Notifications are not allowed | the game goes on | `TableEdgesTest.withoutTheRightToNotifyTheGameGoesOn` |
| The phone is turned during a game | the half word was gone where two pages stand side by side; nothing is lost now | `TableEdgesTest.aHalfTypedWordStaysThroughTheLockAndATurnedPhone` |
| Somebody calls during a game, and the call lies over it | away for the others meanwhile, then back in the same game | `TableEdgesTest.aCallOverTheTableTakesNothingFromTheGame` |
| A blocked contact sits at the same table | the game goes on and can be left at any time | `TableEdgesTest.aBlockedContactAtTheTable` |

## What was right and tested before

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Not on turn, wrong secret, joined twice, a restart, leaving, another round | refused or kept | api.test.ts: a game room: secrets, turns, restart, leave and rematch |
| A move sent twice | counts once | api.test.ts: a move sent twice counts once; the other phone has it within a second |
| A move without a connection | waits, then counts once | `GamesTest.aMoveDuringALostConnection` |
| The service breaks off in the middle of a game | the table survives | `GamesTest.aFriendJoinsAndTheTableSurvivesABreak` |
| Everybody away; offline when the turn starts | the table rests; the time begins when they are back | api.test.ts: everybody away: the table rests, without moves and without time; the first one back goes on with full time; `GamesTest.theTableWaitsUntilSomebodyIsBack` |
| The clock of the phone is wrong, or the line slow | both show the same second | `TurnClockTest.bothPhonesShowTheSameSecond` |
| Count-in when both are at the table | common to both | `GamesTest.aCountInWhenBothAreAtTheTable` |
| An older app at a table with a timer; wrong values | it goes on | api.test.ts: off unless the host switches it on; only 10, 15, 30 or 60 seconds; until the start; guests see it; older apps |
| Invitation to a table that is over, or full | said | `GamesTest.anInvitationToATableThatIsOver`; `GamesTest.anInvitationToAFullTable` |
| A game this app does not know | said | `GamesTest.aTableOfAnUnknownKind` |
| Host leaves before the start; a person leaves and comes back | it goes on | `GamesTest.theHostLeavesAndAPersonLeavesAndReturns` |
| An older list arrives late; a start without a connection | the newer table stays | `GamesTest.aListAskedForBeforeATableWasJoinedDoesNotTakeItAway`; `GamesTest.tablesAreKeptWithoutAConnection` |
| The app goes to the background | the others see it within seconds | `GamesTest.leavingTheAppEndsBeingAtTheTable` |
| Damaged games, hostile moves, leaving at any moment, only one left | never a broken table | games.test.ts: TestRestoreHostile; games.test.ts: TestHostileMidGame; games.test.ts: TestForfeitAnywhere; games.test.ts: TestOnlyOneLeft |
| Letters typed very fast; a busy board; a second touch | none lost, nothing offered | `CardsAndWordsTest.quickLettersAreNeverLost`; `BoardLooksTest.aBusyBoardOffersNothing` |
| Large text, a small screen, sideways | the board comes first | `GamesTest.theLobbyTurnedSideways`; `TableRoomTest.theBoardComesFirstOnTheSmallestPhone`; `TableRoomTest.theBoardComesFirstWithLargeText`; `TableRoomTest.theBoardComesFirstLyingDown` |
| A game in a call: declined, taken back, both ask at once, somebody joins later, the call ends | each leads somewhere | `CallTest.theSecondPersonDeclinesTheTable`; `CallTest.anAskTakenBackOrEndedGoes`; `CallTest.twoAsksThatCrossMeetAtOneTable`; `CallTest.theCallEndsAtTheTable` |
| The small window during a game in a call | the other person stays in sight | `SmallWindowTest.theOtherPersonStaysInSightAndTheTableIsLeftMeanwhile` |
| The call was made small, then its game is opened | the same person stood in the tile and again over the board; repaired: the small call closes, the call goes on at the table | `SmallWindowTest.theSmallCallGoesWhenItsTableIsInSight` |
| The table is small, then the call page is opened | the same person on the page and in the small window; repaired: the small table goes to the back | `SmallWindowTest.theSmallTableGoesWhenTheCallPageIsInFront` |
| The app is left from the table while nobody else has a camera on | a small window without a picture opened; repaired: none opens | `SmallWindowTest.noSmallWindowFromTheTableWithoutAPictureOfTheOther` |
| Any number of games on the page Play, on a phone, a tablet and a small phone | no row has a gap: the first cloth is as broad as two when a place would stay empty | `ScenesTest.theClothsFillTheirRows` |
| Games below the edge of the screen | their row waits rolled up and unrolls when it is seen; only a cloth on the screen plays its scene, and after ten scenes all is quiet | `ScenesTest.onlyWhatIsSeenPlays`; `ScenesTest.theGamesUnrollFromTheirCord` |
| All games in a sheet (from a chat, in a call) on a small phone | the sheet scrolls to the last one | `ScenesTest.theLastGameInTheSheetIsReached` |
| Sound, vibration and smooth movement in the hand | only there | PHONE: a virtual phone has no vibration and draws at another speed than a real one |
| The smallest phone, or the largest letters, on the Play page | was: the name of the game on the wide cloth ended in dots ("Hush…"). A name now gets smaller instead of being cut | `ScenesTest.theGamesOnASmallPhone`; `ScenesTest.theGamesInLargeText` |
| The board is touched while the other one plays, and again when it is my turn | in Beadfall my own tap did nothing: the board held it against the turn before; now each touch reads the newest table when the finger comes down | `BoardLooksTest.aTouchInTheOthersTurnDoesNotSwallowTheNextOne`; `HemlineTest.aTouchInTheOthersTurnDoesNotSwallowTheNextOne`; `TwofoldTest.aTouchInTheOthersTurnDoesNotSwallowTheNextOne` |
| The largest letters in a call, on every size of phone | was: "Computer 4" in its place, "Other piece" and "Move here" ended in dots; they get smaller instead, never below what can be read | `TableRoomTest.noWordIsCutWithTheLargestLetters`; `TableRoomTest.noWordIsCutOnTheSmallestPhoneWithTheLargestLetters`; `TableRoomTest.noWordIsCutLyingDownWithTheLargestLetters` |
| The smallest phone, a call, four people and the largest letters | was: the board as large as a stamp, because the places and the keys took more height than their words need; the board gets it now | `TableRoomTest.noWordIsCutOnTheSmallestPhoneWithTheLargestLetters` |
| My own picture in a call on a small phone, with large letters | was: my name shrank to dots beside the call's time, and the label lay over the buttons for microphone, camera and hanging up; its letters are now as large as fits below the buttons | `TableRoomTest.noWordIsCutOnTheSmallestPhoneWithTheLargestLetters`; `TableRoomTest.noWordIsCutOnTheSmallestPhone`; `TableRoomTest.noWordIsCutOnASmallPhoneWithLargeLetters` |
| "Your turn", "Pull a bead" and the line of the turn, with the largest letters | was: ended in dots, and the hint under "Roll" hung half out of its key; smaller or on two lines now, the hint only where it fits | `TableRoomTest.noWordIsCutWithTheLargestLetters`; `TableRoomTest.noWordIsCutLyingDownWithTheLargestLetters` |
| A name too long for its place even in small letters | its end stays, so that two that begin alike can be told apart | `TableRoomTest.aLongNameKeepsItsEnd` |
| The end of a game between two, or alone, on a phone lying down | was: after one word that nobody found, "Play again" lay below the edge; the card with the way on comes first there, and the banner says the word | `EndsTest.theWinnerIsSaidOnceLyingDown` |
| Shades on a very low table with large letters | was: "circles, clockwise" and the number of cards left stood half behind my own cards; they are shown only where the cloth has room for them | `TableRoomTest.noWordIsCutOnTheSmallestPhoneWithTheLargestLetters` |
| Words on the table of Shades | the ring of the colour in force ran through "Yellow · clockwise", the fan of the other one stood behind their name; repaired: the words lie on a patch, the fan ends above the name | `BoardLooksTest.nothingRunsThroughTheWordsOnTheTableOfShades` |
| A line that fits itself, in a sheet, with larger letters chosen in the app | was: it started from the phone's size instead of the chosen one | `TableRoomTest.aLineThatFitsItselfKnowsTheChosenLetters` |
