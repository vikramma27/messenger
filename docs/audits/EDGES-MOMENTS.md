# Edge cases: the great moments (the last seconds, the living score, the end)

Written while they were built, 26 December 2026. One part shows them for all games, so a case stands here once and holds everywhere. The tests
are in `MomentsTest`; the clock itself is in `RingTest`, the free board after the end in `HemlineTest` and `BoardLooksTest`.

## The last seconds

| Case | What holds | Closed by |
|---|---|---|
| A turn is short, or a minute long | the thread is laid in the last third, never for less than six seconds or more than the time itself | theThreadIsLaidInTheLastThird |
| A touch in the very frame a number turns, on its blow and after it | the move is sent, each time | aTouchGoesThroughTheLastSeconds |
| The countdown over the board, the cards, the letters, the keys, the die or the words | not one point of them changes; it is seen around them | nothingLiesOnTheGame |
| A move in the last second | patch and glow are gone with it, the thread mends in half a second | aMoveInTheLastSecondEndsItAll |
| A new turn begins while the old one burned | it stands full and inherits nothing | aNewTurnOfMineHasItsWholeTime |
| The new turn waits until the last move has been watched, and no frame runs for it | what is derived from the clock sees the new time all the same | aNewTurnOfTheOtherHasItsWholeTime |
| The service passes the turn on in the moment the time is up | "Time!" is seen to its end, over the new turn | timeUpIsSeenAlsoWhenTheNextTurnHasBegun |
| The service says it before this phone's clock does | it is "Time!", not a relief | timeUpToldBeforeTheClockEnds |
| The connection is lost in the last seconds | everything goes at once; nothing says that somebody moved or was late | aLostConnectionIsNoMove |
| Somebody comes to the table in the last seconds | the same turn told again leaves no gap | theSameTurnToldAgainChangesNothing |
| It is the other one's time | the same, quieter; their plate beats | whoWatchesSeesItQuieter |
| Everybody plays at once (Four words) | each sees their own last seconds | theLastSecondsOfEveryGame |
| No movement is wanted, or the battery is saved | the number changes in the clock, the rim shortens, and a clear "Time!" | stillItIsPlain |
| A screen reader | hears what it heard before, once, and nothing of the show | nothingNewIsSaidAloud |
| The smallest phone: no room for a large patch | it has the size and the place of the clock; rim, glow and plate carry it | theLastSecondsOnTheSmallestPhone |
| The phone lies down: the seats stand beside the board | the light sweeps sideways to them | theLastSecondsLyingDown |
| A tablet | the same, larger | theLastSecondsOnATablet |
| In a call | the faces stay free of it | theLastSecondsInACall |
| Large text | the label keeps to the board | theLastSecondsWithLargeText |
| The phone is silent, or the app is not in front | no sound, no touch | PHONE: the ringer and the motor of a real phone, the code asks for both before every sound |
| How strong the growing touch feels | stronger from second to second, only for the one whose turn it is | PHONE: only a hand can judge the strength of the motor |

## The living score

| Case | What holds | Closed by |
|---|---|---|
| Points are won | a thread flies from the board, then the number rolls | whatIsWonFliesToTheName |
| Two are won before the first has arrived | the number ends at the newest | twoWinsInARowEndAtTheNewest |
| Points are taken away | the number falls and says how many | whatIsWonFliesToTheName |
| From 9 to 10, from 99 to 100 | the tens turn with the ones, and the seat does not move | theNumberRollsLikeACounter |
| A debt below nought, and hundreds | there is room for every place | roomForEveryNumber |
| Nobody, or two, have most | no sign of a leader | whoLeads |
| The lead is shared in the middle | the sign goes | aSharedLeadHasNoSign |
| Fewer is better (Shades) | the one with the fewest leads | whoLeads |
| Somebody left, or owes a coin | the words stay beside the number | theNoteBesideTheScoreIsKept |
| A rematch | the numbers begin at nought without a show of loss | aNewGameBeginsWithoutAShow |
| No movement is wanted | the number is the new one at once | theScoreStandsStillWhenNothingMayMove |
| Beadfall counts no points | the longest line that can still become four is the way | theLongestLineThatCanStillBecomeFour |
| Six seats on the smallest phone | everybody has a number | sixSeatsOnTheSmallestPhone |
| The largest text | number and name have room | theScoreWithTheLargestText |
| The smallest phone with the largest letters (the line under the names was cut) | every word and number in a place is whole | thePlacesAreWholeOnTheSmallestPhoneWithTheLargestLetters |
| In a call the places are the faces | number and sign stand on the pictures | theScoreInTheRoomOfACall |
| Nobody does anything | no frame is drawn, also not for the gold of a seat before its victory | atRestNoFrameIsDrawn |

## The end

| Case | What holds | Closed by |
|---|---|---|
| One is far ahead | nobody can see who wins before the last moment | itStaysOpenUntilTheLastMoment |
| A draw | the ribbons stand level and one knot ties them | theEndOfEveryGame |
| Nobody found the word | the word is told, no ribbon wins | theFactsAreTrue |
| Alone (Hushword, Twofold) | one ribbon | theEndOfTheOtherGames |
| Somebody left with more points than the winner | their ribbon is frayed and never the longest | whoeverLeftIsNeverAboveTheWinner |
| The table says less than the scene needs | no scene, the result as before | aTableWithoutAResultHasNoScene |
| A touch | goes to the end of it at once | aTouchEndsTheScene |
| Two touches, one of them late | nothing behind the scene is pressed | twoTouchesDoNotPressWhatComesAfter |
| A finished table opened later, or the phone turned during the scene | the result at once, no show | openedLaterThereIsNoScene |
| No movement is wanted | the result at once | withoutMovementTheResultIsThereAtOnce |
| Another round | has its own end | theNextRoundHasItsOwnEnd |
| A screen reader | hears the whole result at the start and has a way on | theSceneIsReadAloud |
| Every number that is told | is counted from the table | theFactsAreTrue |
| Five players and large text on the smallest phone | every name has two lines | theEndOnTheSmallestPhone |
| Lying down, tablet, in a call | ribbons on one side, words on the other; the faces stay | theEndLyingDown |
| The board afterwards | lies small beside the facts, whole | theWayOnIsInSight |
| Somebody who never found the word | a dash stands there, no number that looks like a lead | theEndNeverShowsANumberThatMisleads |
| Shades without points from the service | the cards in the hands are counted | theEndNeverShowsANumberThatMisleads |
| A name that ends in a figure | a colon stands between it and its number | aNameWithAFigureIsToldApartFromItsNumber |
| A tablet | larger places, and the board keeps its size | thePlacesAreLargerOnATabletAndTheBoardIsNot |

## The stage that stays

| Case | What holds | Closed by |
|---|---|---|
| The scene is over | the same ribbons, bow, numbers and title settle into the page; no list takes their place | theStageThatStays |
| The smallest phone with letters at 200 % | "Play again" is whole on the page without moving it, with the ribbons over it | theWayOnIsInSightOnTheSmallestPhoneWithTheLargestLetters |
| The phone lies down with larger letters | the same | theWayOnIsInSightLyingDown |
| First game with everybody at the table | no row, no dash, no heading | onlyWhoeverOneHasPlayedWithBeforeHasALine |
| One has played before with some of them only | a line for each of these and for nobody else | onlyWhoeverOneHasPlayedWithBeforeHasALine |
| The light would tell who wins before the ribbons do | both lamps go the same way whoever wins, until the last moment | theLightFindsTheWinner |
| The winner stands at the edge; or nobody has won | both lamps stop there; in a draw each on its own ribbon | theLightFindsTheWinner |
| This person has the second seat | they stand on the left all the same, as in the score between the two | ofTwoYouStandOnTheLeft |
| The small board is too small to read | a touch takes it into the hand, another lays it back, and nothing is played by it | theFinishedBoardIsSeenLarge |
| Somebody asks for another round while the scene plays | it goes on where it was | newsDuringTheSceneDoesNotBeginItAgain |
| Homeward, four players, the smallest phone, letters at 200 % | the board has 170 dp or more, with a clock and without; what happened is said on the card of the die | homewardHasABoardOnTheSmallestPhoneWithTheLargestLetters |

## The game and the faces of a call

| Case | What holds | Closed by |
|---|---|---|
| Every game while it is played, two and four people in the call | the board is as wide as the phone, less three parts of a hundred | theBoardComesFirst |
| The same on a small phone, the smallest, lying down, with large letters | each board has a size it never goes below | theBoardComesFirstOnTheSmallestPhone |
| The game ends in a call | the faces slide together once into a low row, after the last move has been seen, and never open on the way | theFacesGiveWayAtTheEnd |
| A face is touched at the end; the next game begins | it grows and the way on stays; the room opens again | theFacesGiveWayAtTheEnd |
| The finished board | more than half as wide as the page, with the ribbons, the faces and the way on beside it and nothing over it | atTheEndTheGameComesFirst |
| The end in a call on the smallest phone, letters at 200 % | the same, and every button of the call is whole | atTheEndTheGameComesFirstOnTheSmallestPhoneWithTheLargestLetters |
| The end in a call, the phone lies down | faces beside the board, the way on in sight | atTheEndTheGameComesFirstLyingDown |
| A low picture | the plate has one line, a quarter of the picture at the most; the face stands higher | aLowPictureKeepsItsFace |
| A low picture with letters at 200 % | the same; letters give way, never below eleven of the usual size | aLowPictureKeepsItsFaceWithTheLargestLetters |
| An upright tablet in a call | the keys go below the board where that makes it larger | theBoardComesFirstOnAnUprightTablet |
| Four people on the smallest phone at the end | the ribbons stand beside the board, each on its sign, and the names in one row below | atTheEndTheGameComesFirstOnTheSmallestPhone |
| Four people in a call, narrow pictures, the longest name | the name is whole on one line or two, never below eleven of the usual size, and the number stands with the sign instead of words | fourNamesAreWholeOnTheirPictures |
| The same on a narrow phone; with large letters | the same; no word is broken | fourNamesAreWholeOnANarrowPhone, fourNamesAreWholeOnTheSmallestPhone, fourNamesAreWholeWithLargeLetters |
| The end of two, a high board (Twofold, Hushword, Shades) | the card of the score is whole, or only the names and who leads are there | theWayOnIsInSight |
| The end of four, a high board | the ribbons give way, a board higher than wide is shown smaller in its frame, and it is whole; nothing fades over it | atTheEndTheGameComesFirst |
| Many facts beside the finished board | what is higher than the board is left out; the scene has said it | theWayOnIsInSight |
| The low row at the end | plates and buttons keep to the upper and the lower third of a picture | atTheEndTheGameComesFirst |
| A board that does not fill its place (Twofold on a tablet) | the picture of the finished board shows the tray alone, not the empty page around it | aTrayFillsItsPicture |
| Homeward on the smallest phone, letters at 200 %, a piece to choose | both lines on the card of the die are whole | homewardHasABoardOnTheSmallestPhoneWithTheLargestLetters |
| Hushword where one gave up | the facts say the word, that you stopped, and after how many rows | theFactsAreTrue |
| Three, two, one in a call, of two and of four | not one point of the game changes | nothingLiesOnTheGameInACallOfTwo, nothingLiesOnTheGameInACallOfFour |
| Three, two, one on the smallest phone, alone and in a call | not one point of the game changes | nothingLiesOnTheGameOnTheSmallestPhone, nothingLiesOnTheGameInACallOnTheSmallestPhone |
| Three, two, one lying down and on a tablet | not one point of the game changes | nothingLiesOnTheGameLyingDown, nothingLiesOnTheGameOnATablet |
| Three, two, one with letters at 200 % | not one point of the game changes | nothingLiesOnTheGameWithTheLargestLetters |
| Whoever watches wants to plan their next move | their board is as free | nothingLiesOnTheGameOfWhoWatches |
| A touch at 2.9, 1.5 and 0.2 seconds | sends and shows what it would with much time left | aTouchDoesTheSameInTheLastSeconds |
| Rosewood: a pull that begins at 2.9 seconds and is let go at 0.2 | the very shot it would have been | aWholePullThroughTheLastThreeSeconds |
| Words of two lines beside the clock, a board that fills all the height | the patch takes the largest free room and touches neither board, words nor keys | thePatchHangsWhereThereIsRoom |
| The glow of the room behind the words and the keys | it ends softly before them, no box is cut out of it | nothingLiesOnTheGame, nothingLiesOnTheGameInTheOtherLight |
| The same game by day and by night, alone and in a call | the same in both lights | nothingLiesOnTheGameInTheOtherLight, nothingLiesOnTheGameInACallInTheOtherLight |
| Three, four and six people at the table and in the call | as free as with two | nothingLiesOnTheGameOfThreeToSix, nothingLiesOnTheGameOfThreeToSixInACall, nothingLiesOnTheGameOfThreeToSixOnTheSmallestPhone |
| The board stands right above the line of the clock | the row of weaving gives way while the thread burns there | theRowGivesWayToTheThread |
| An old or slow phone in the last seconds | thread, glow, patch and "Time!" are sewn once into pictures; in each frame only pictures, lines and circles are drawn | nothingIsWorkedOutAnewInTheLastSeconds, nothingIsWorkedOutAnewInTheLastSecondsOfACall |
| The same at the end of a game | title, ribbons, bow, numbers and flying threads too, and the finished board is made smaller as a picture | nothingIsWorkedOutAnewAtTheEnd, nothingIsWorkedOutAnewAtTheEndOfACall |
| The same while a number rolls and "+3" lifts off it | each figure is sewn once | nothingIsWorkedOutAnewWhenAScoreFlies, theFiguresAreSewnOnce, whatIsAddedIsSewnOnce |
| No movement is wanted, between two seconds | the picture is the very same | withoutMovementOnlyTheSecondsChange |
