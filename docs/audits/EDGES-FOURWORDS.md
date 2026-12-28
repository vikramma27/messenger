# Edge cases: Hushword together (four words, one after the other)

Written while the game was built, 25 and 26 December 2026. What the moment between two words and the way of the four cloths added is in
`EDGES-GAMES.md`. The hidden words and the count of the points are the service's, so those cases come first;
then several hands on one word, the letters that are seen while they are typed, the table and its people, and the phone. App tests are in
`FourWordsTest` (the board, from hand-written tables) and `FourWordsTableTest` (with the real service); what runs on the virtual phone is in
`scripts/device/fourwords.py`.

## The secret

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| One of the four words is known: what does it tell about the others | they were neighbours in the alphabet in every game (JAUNT, JEANS, JELLY, JERKY); each is drawn for itself | words4.test.ts: each of the four words is drawn for itself: one tells nothing about the others |
| The source of chance gives the same number again and again | four different words all the same, and no endless search | words4.test.ts: a broken source of chance still gives four different words, and never an endless search |
| Somebody reads everything the service sends, in every phase, from both seats | a hidden word, or a letter of it nobody has found, is in no view and no event before the word is found, closed, or the game is over | words4.test.ts: no hidden word is told before it is found, closed, or the game is over |
| Somebody has stopped and looks on | they see the rows and what the others type, never a word that is not done | words4.test.ts: both stop: it ends there; one stops: the other goes on, and what was found stays; `FourWordsTest.whoStopsSeesTheOtherOneGoOn` |
| The computer player could look | it guesses only from the rows both see | words4.test.ts: a computer player types what it then sends, and thinks again when that has become useless |
| The number of a draft is made up by a changed app | only four words of five letters fit into it (six places where a word may have six), larger ones are refused | words4.test.ts: the number of a draft: the cloth and five letters, and nothing above the largest |

## Who found what

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| A letter one has shown to be in the word, the other puts in its place | 1 point for the first, 2 for the second | words4.test.ts: a letter, a place and a word count once, for whoever is first |
| A letter the word has twice; a guess that has a letter twice and the word once | it counts as often as the word has it, never more | words4.test.ts: letters that the word has twice count twice, and never more |
| Any rows in any order | no place twice, no more copies than the word has, the sum is that of the rows | words4.test.ts: the count holds for any rows: every place once, no more copies than the word has, the sum is the sum of the rows |
| A letter shown by the lamp | nobody has points for it, and nobody can have them afterwards | words4.test.ts: the lamp shows one letter to both, for nobody's points, once for each person |
| The same points | more whole words win; if those are the same too, both; nothing found by anybody is no win | words4.test.ts: it ends with the fourth word: more points win, then more words, then both |
| The points on the screen, in the view and in the rows | the same on both phones | `FourWordsTableTest.aWholeGameBetweenTwo` |
| A line that tells what a row brought | letters in their places and letters in the word are named apart, nothing new is said to be nothing new | `FourWordsTest.everyRowIsToldInOneLine` |

## Several hands on one word

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Both send in the same moment, on one word | both rows stand, one below the other, on both phones in the same order | words4_live.test.ts: both send in the same moment: both guesses stand, one below the other; the same guess counts for the first only |
| Both send the same word in the same moment | one row, for the first; the second reads who tried it, keeps the letters and pays nothing | `FourWordsTableTest.theSameGuessInTheSameMoment` |
| A word somebody tried there already | refused before it is sent, with the name of who tried it | `FourWordsTest.whatWasTriedThereIsNotSentAgainWhoeverTriedIt` |
| With an older app at the table both race for the last row | one takes it, the other is told that the word is closed | words4_live.test.ts: a race for the last row: one takes it, the other is told that the word is closed; the next word begins for both at once |
| The last row | the word can still be found there; if not it is closed and shown | words4.test.ts: seven common rows: the word can still be found on the last one, and is closed and shown when they are full |
| Somebody else finds the word while I type at it | its scene is seen, my letters go with it, and the next word begins with none | `FourWordsTest.aWordThatIsFoundGivesWayToTheNext` |
| Both type | both rows of letters stand below each other, each where it will land, also when only the last row is left | `FourWordsTest.allStatesByDayAndNight` |
| Letters typed, then a word that is done is looked at | they stay, and the next letter goes on with them | `FourWordsTest.aWordThatIsDoneCanBeLookedAtAgain` |
| Sent while the last guess is still on its way | it waits and goes by itself; a refused one comes back into the hand | `FourWordsTest.aRefusedGuessComesBackAndOneThatWaitedIsSentWhenTheLineIsFree` |
| With turns: my guess is on its way, and the turn ends with it | no second row of mine waits below it; letters typed all the same are seen, and wait like begun letters | `FourTurnsTest.whileMyGuessIsOnItsWayNoSecondRowWaitsForMe` |
| An answer is lost and the app asks again | it counts once | words4_live.test.ts: the same guess sent again after a lost answer counts once |
| There is no connection when a guess is sent; the page is made anew meanwhile | the guess waits, the page says so, and it goes once when the connection is back | `FourWordsTest.aGuessWithoutAConnectionWaits`; `FourWordsTableTest.aGuessDuringALostLineCountsOnce` |
| A word that is not in the list, too short, on a closed word, before the start, after the end | refused, nothing changes | words4.test.ts: what is refused, and that it changes nothing |

## One after the other, and nobody guesses for anybody

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| The time is up; somebody is away; the host lets the table go on; an old snapshot holds a plan for a person; the alarm comes an hour late | the app wrote a word that nobody had typed (28 December); now only a computer player ever writes one | ghost.test.ts: whatever people do at any table, in any order: rows carry only their own words and those of computer players, and no table acts without end |
| A word that is not in the list, or was tried | it costs nothing, the same time runs on | turns.test.ts: one at a time: a word that counts hands the turn on at once, one that does not count changes nothing |
| A guess arrives in the last moment; both act in the same instant | it counts within the grace; otherwise the turn has passed and it is refused; never both | turns_live.test.ts: time up: the turn passes after the grace, no row is used; a guess of the last moment still counts, and never both |
| The other one opens the table while it is not their turn | whoever has the turn gets no more time by it | turns_live.test.ts: what does not end the turn leaves its time running: the lamp, a word that is not in the list, one that was tried, somebody else's call |
| Letters are begun, and the time runs out | they stay on this phone only and are there again in the next turn; nobody else sees them meanwhile | `FourTurnsTest.begunLettersWaitForTheNextTurnAndNobodyElseSeesThem`; `FourWordsTableTest.theTimeRunsOutAndTheLettersWait` |
| Somebody types while the other one guesses | the keys rest, a touch says who is guessing, nothing is typed or told | `FourTurnsTest.onlyWhoeverHasTheTurnTypesAndTheKeysOfTheOtherRest` |
| The turn comes while a finger is already typing | the shuttle runs beside it, the letters count at once | `FourTurnsTest.theTurnGoesOverInStagesAndNeverHoldsTheFingersUp` |
| The next word has more letters or fewer | the squares keep their size, one is sewn on or taken off; Enter asks for the right number | `FourTurnsTest.aSquareIsSewnOnAndTakenOffBetweenTwoWords`; `FourTurnsTest.aWordOfAnotherLengthNeedsItsOwnNumberOfLetters` |
| Nine to eleven rows on a phone of 320 by 640, with large letters, lying down, on a tablet | every row in sight; the points stand beside the words and the way is lower before letters get small | `FourTurnsTest.onASmallPhone`; `FourTurnsTest.withTheLargestText`; `FourTurnsTest.lyingDown`; `FourTurnsTest.onATablet` |
| Nobody plays | after two missed turns of each the table rests until somebody touches it | turns_live.test.ts: nobody plays: after two missed turns of each the table rests, and nothing passes to and fro; a touch brings it back with a whole time |
| One is away, the other plays | the missed turns pass at once | turns_live.test.ts: only one is away: their turns pass at once, and the other one plays on |
| Somebody stops or leaves in the middle of their turn, or outside it | they are passed over; the last one left goes on alone | turns.test.ts: whoever stops or leaves is passed over, and the last one left goes on alone |
| The one who begins has an advantage | somebody else begins each word | turns.test.ts: somebody else begins each word; the word after a found one is not begun by whoever found it because they found it |
| One app at the table is older | all guess at once, on the rows and with the five letters it knows | turns_live.test.ts: turns, two more rows and words of other lengths only where every app knows them; one older app, and the table is as it was |
| A table that was running before the update | it goes on with the rows it began with | turns.test.ts: a game that runs goes on with the rows it began with, one after the other or all at once |
| The service starts anew in the middle of a turn | the same turn, the same time | turns_live.test.ts: the snapshot of a running table goes on after a restart: whose turn, how much time, what was chosen |

## The stock of words

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| The same people play for months | words came again after about 13 games; now none before a round is over | wordstock.test.ts: 20,000 games of the same people: no word again before a round is over, every word equally often, no order that comes again, no pattern within a game |
| Somebody plays with several people, and alone | nobody at a table meets a word that anybody there has met | turns_live.test.ts: no word comes twice for anybody, at whatever tables they meet; a game that was broken off uses up only what was shown |
| Everything was met | the words that the fewest have met and that lie back the longest | wordstock.test.ts: when everything was met: the words that the fewest have met, and among them those that lie back the longest |
| Somebody types a waiting word a hundred times, or one that is shut, or no word | a table and a day count once; what is not on the waiting list can never open and is not kept | wordstock.test.ts: a waiting word opens when people at enough tables typed it: a table and a day count once, so nobody can push one in |
| A word that hardly anybody finds | it goes back to waiting, never so many that few are left | wordstock.test.ts: an open word that hardly anybody finds goes back; it needs twice as many tables to come again; never so many that few are left |
| Two years with few people, or with many | the stock grows, nothing wrong gets in | wordstock.test.ts: two years of many people: words open because people type them, nothing wrong gets in, and there is always a game |
| What is kept could tell who typed what | counters for each word, and nothing else | turns_live.test.ts: what people type is counted for the word and for nobody: once at a table, never a word that is not in the list |
| The kept stock is damaged | a new one, and the service goes on | wordstock.test.ts: a stock that was kept is read again exactly; a damaged one is a new one, and the service goes on |

## Letters while they are typed

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Normal typing | the other sees the letters at once, never stored anywhere | words4_live.test.ts: what one types is seen by the other at once, letter by letter; it is never kept |
| Very quick typing | at most three signs a second; the newest always arrives, and once more when the hands rest | `FourWordsTableTest.quickTypingIsToldWithFewSigns` |
| The line breaks while both type | the other one's letters are taken away here (nobody knows whether they are still true), mine stay and are told anew, theirs are asked for | `FourWordsTableTest.lettersComeBackAfterALostLine` |
| The other one closes the table, or the app is ended | their letters go | `FourWordsTableTest.lettersOfSomebodyWhoClosesTheTableGo` |
| Somebody comes to the table in the middle | they ask, and see what is being typed | words4_live.test.ts: the computer types, then sends exactly that; whoever comes to the table meanwhile is told its letters too; `FourWordsTest.whatITypeIsToldWithItsWordAndAgainWhenSomebodyComes` |
| The word is sent | the letters stay in sight until its row is there, then go | `FourWordsTest.whatTheOtherOneTypesIsThereAndGoesWhenItIsSent` |
| At a table with one word | no letters are told: there everybody has their own rows | words4_live.test.ts: no drafts at a table that plays the one word: there the letters are everybody's own |
| Several letters in one sign | they appear one after the other; at once when movement is off | `FourWordsTest.lettersAppearOneAfterTheOther` |
| The number of the letters differs between app and service | the same number on both sides | `FourWordsTest.lettersTravelAsOneNumber` |

## The table and its people

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Somebody with an older app; a host who wants one word | today's game, each on their own rows | words4_live.test.ts: one to six seats whose apps know it; with an older app, or when the host wants it, it is the one word |
| An older app opens a table that plays four words (a second phone of the same person) | it is told a game it does not know and says so, nothing is drawn wrongly | words4_live.test.ts: an older phone of the same person is told a game it does not know, never one it would draw wrongly; the next round is Hushword again |
| An older app sits down with a new one | the lobby says that one word will be played, and why | `FourWordsTableTest.withAnOlderAppItIsOneWord` |
| A guest wants to change the switch | only the host may | words4_live.test.ts: the host may choose while the table waits, the guest may not; an app that was updated meanwhile is known when it comes back |
| The host turns four words off | one word, as before | `GamesTest.aFriendGuessesTheSameWord` |
| A service that does not know four words yet | no switch, today's game | `FourWordsTest.theTableSaysFourWordsAndIsStillHushword` |
| One leaves or is deleted in the middle | the other has won, no table hangs | words4_live.test.ts: one leaves: the other has won; one stops: the other plays on and hears of it; an account deleted in the middle leaves no table stuck; `FourWordsTableTest.theOtherOneLeavesAndThisPersonHasWon` |
| One stops | the other hears it, also with the app closed, and plays on; stopping never wins | `FourWordsTableTest.oneStopsTheOtherGoesOn`; `TableEdgesTest.inHushwordTheOneWhoStillGuessesHearsThatOthersAreDone` |
| Somebody is blocked during the game | the table is left like any other; no letters go to somebody who is not at it | CANNOT: blocking leaves the table by the same way for every game (EDGES-GAMES.md), there is no way of its own for four words |
| The turn timer at a table with an older app, where all guess at once | nothing is written for whoever lets it run out (before, the app guessed for them); after three in a row they count as away | words4_live.test.ts: the timer: whoever lets it run out has nothing written for them, and is counted away after the third time; `FourWordsTableTest.theClockWritesNothingForAnybody`; fourwords:timer |
| The time runs out, and in the same second somebody else guesses | the sentence about it stays for eight seconds, or until one guesses oneself; before, it was gone before anybody could read it | `FourWordsTest.thatTheTimeRanOutStaysUntilItIsRead` |
| Both are away; one has stopped and the other is away | the table rests; in the second case it ends, for nobody is guessed for | words4_live.test.ts: both are away: the table rests; one has stopped and the other is away: it ends, for nobody is guessed for |
| No timer | nobody is hurried, nobody is woken by a guess | words4_live.test.ts: without a timer nobody is hurried and nobody is woken by a guess; who has stopped may nudge after a day |
| The start | with both at the table it begins for both in the same second; nobody can guess before | words4_live.test.ts: with both at the table it begins for both in the same second, also without a timer; nobody can guess before |
| Another round | Hushword again, four words if the switch still says so | `FourWordsTableTest.aWholeGameBetweenTwo` |
| The service starts anew in the middle | the same rows, the same finders | words4_live.test.ts: the service starts anew in the middle: the same rows, the same finders, and it goes on |
| A damaged snapshot | refused, never a crash | words4.test.ts: a snapshot that does not fit together is refused, and none can crash the service |

## The phone

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| The app is ended in the middle and opened again | the same rows; letters of the other one come again | fourwords:bot |
| The line is cut on the phone while a guess is sent | it goes when the line is back, once | `FourWordsTableTest.aGuessDuringALostLineCountsOnce`; fourwords:line |
| 320 dp wide; the largest text; lying down; tablet; half a screen | four words, the loom and the keys inside the page, no word broken or cut | `FourWordsTest.onTheSmallestPhone`; `FourWordsTest.onTheSmallestPhoneWithTheLargestText`; `FourWordsTest.withTheLargestText`; `FourWordsTest.lyingDown`; `FourWordsTest.onATablet`; `FourWordsTest.inHalfAScreen` |
| The time of the other one runs out while I begin to type | the sign "Time!" is only on the phone of the one whose time it was: nobody else's board is covered, the letters are seen at once | `FourTurnsTest.theSignOfTheTimeNeverCoversTheBoardOfTheNextOne` |
| Little height in turns, nine to eleven rows (a phone that lies down, under its bars) | every row is in sight, with squares a little smaller, but never under 15 dp; nothing is rolled up | `FourTurnsTest.lyingDown`; `FourTurnsTest.lyingDownUnderTheBarsOfARealPhone`; `FourWordsTest.nothingOverlapsAtAnySize` |
| Not enough height for all rows, nine to eleven in turns (half a screen, large faces of a call, six people on a low phone that lies down under high bars) | the loom rolls: the row somebody types in is always in sight, a finger rolls back to the rows before; in half a screen the points stand beside the words | `FourWordsTest.nothingOverlapsAtAnySize`; `FourWordsTest.inHalfAScreen` |
| A phone that lies down, under Android's bars, the title, the line of news and the offer to call | hardly 200 dp are left: every key stays whole; the points move beside the words, and the offer to call gives way before the keys do | `FourWordsTest.lyingDownUnderTheBarsOfARealPhone`; `FourWordsTest.lyingDownOnAShortPhone`; `FourWordsTest.lyingDownUnderTheBarsWithTheLargestText`; `CardsAndWordsTest.theKeysStayWholeLyingDown`; `CardsAndWordsTest.theKeysStayWholeLyingDownWithTheLargestText` |
| Any size in between | no part of the board stands on another | `FourWordsTest.nothingOverlapsAtAnySize` |
| In a voice or video call | faces and the whole board together, as large as the other games | `TableRoomTest.phone`; `TableRoomTest.smallPhone`; `TableRoomTest.theBoardComesFirstOnTheSmallestPhone`; fourwords:call |
| A narrow picture of one's own in a call at the table | the name is whole; the time gives way to it | `TableRoomTest.theBoardComesFirstOnTheSmallestPhone` |
| A key of the keyboard, or the line of what happens, while a row still turns over | neither tells what the row has not shown yet, nor that a word is found | `FourWordsTest.aRevealNeverHoldsAnybodyUp` |
| Dark | the same in dark | `FourWordsTest.allStatesByDayAndNight` |
| A touch during a reveal | the scene ends at once, its sound too; typing goes on meanwhile | `FourWordsTest.aRevealNeverHoldsAnybodyUp` |
| Movement off | every step of the reveal is told by what stands at its end | `FourWordsTest.allStatesByDayAndNight` |
| A second guess while one is being shown | the first is told at once, the second has its scene; the points count when they arrive | `FourWordsTest.aSecondRowDuringTheFirst` |
| Screen reader | the four words, their rows, finders and the letters of the other one are said; their typing only as a state, not as news with each letter | `FourWordsTest.whoDoesNotSeeTheBoardHearsAllOfIt` |
| A keyboard is attached | letters, Enter, Backspace, and left and right to look at the words that are done | PHONE: a real keyboard; the keys go the same way as the touched ones |
| How the light, the sound and the touch of a reveal feel | tied, looped and falling thread, each with a sound of its own | PHONE: on the owner's phone; the emulator has no sound and no vibration |
