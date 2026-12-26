# Edge cases: the film of a chat (26 December 2026)

Area: how a chat moves (sending, arriving, holding a message, reactions, deleting and editing, pictures and voice, scrolling
through time, sheets and questions). Part CHAT of the order for big movement.

## The strongest frame of each moment

1. Sending: the written words hang in the air above the page as one waving cloth, a thread at its corner, the shuttle ahead of it.
2. Arriving: the lower half of a bubble is still bare standing threads; a shuttle runs across it on a thick bow of the writer's yarn.
3. Holding: the room is dark, the message floats tilted over it, beads hang on a bowed thread round it, a cloth unfolds below.
4. Reactions: hearts as large as a hand rise on long threads; for laughter the thread of the page itself is a laughing mouth.
5. Deleting: half a bubble with open loops at its edge, curled yarn flying off across the whole width of the page.
6. Pictures: the photo hangs tilted under the finger, its shadow on the chat below; a coarse weave of blocks turns fine row by row.
7. Time: the page is drawn away and the days fly past as tags on the thread; the message that was looked for is the only thing lit.
8. Sheets: a cloth falls on two taut threads and swings; a dangerous question hangs on red ones and is torn in two.
9. A first message: two threads in the dyes of both people are pulled across the page into one large knot.
10. At rest: nothing of all this is there; the page is as quiet as it was.

## Sending and arriving

| Case | What must happen | Closed by |
|---|---|---|
| The next message is written while the last one still flies | the field takes every letter at once, nothing is sent twice | `wordsCanBeWrittenWhileTheLastOnesFly` |
| The phone is busy and the message is not written for seconds | its words fly in their own size and wait in their place; the message takes over from them, and no frame is without them | `onABusyPhoneTheWordsFlyInTheirOwnSizeAndWait` |
| Three messages are sent within a tenth of a second | all three land, in their order | `threeSentQuicklyAllLand` |
| The chat is left while the words fly | nothing is lost, no frame is asked for afterwards | `leavingWhileTheWordsFlyLosesNothing` |
| Sent while old messages are being read | the list comes down and the message is seen | `sentWhileReadingOldOnesTheListComesDown` |
| A message of several thousand letters | flies and lands, the page comes to rest | `aVeryLongMessageFliesAndLands` |
| Five arrive at the same moment | all are woven, none stays half woven | `fiveAtOnceAreAllWoven` |
| Taken back for everybody while it flies | the words are gone, "Message deleted" stands there | `aMessageDeletedWhileItFliesGoes` |
| The very first message to a person | its scene plays once and the page is whole afterwards | `theFirstMessageByDay`, `theFirstMessageByNight` |

## Holding a message

| Case | What must happen | Closed by |
|---|---|---|
| The finger is lifted without sliding | the room stays and everything can be touched | `letGoWithoutSlidingItStaysAndIsUsedByTouch` |
| A single quick slide to a bead, then let go | that reaction is given | `aQuickSlideToABeadChoosesIt` |
| Slid down onto an action, then let go | the action is done | `slidOntoAnActionItIsDone` |
| Slid away onto nothing | the message goes back, nothing is done | `slidOntoNothingItGoesBack` |
| Back, or a touch beside it | the message goes back | `backAndATouchBesidePutItBack` |
| Touch while it goes back | the page behind takes it at once | `whileItGoesBackThePageTakesTouches` |
| The message is deleted while it is held | the room closes by itself | `aMessageThatGoesWhileItIsHeldClosesTheRoom` |
| The phone is turned while one is held | a whole page, the message once | `turningThePhoneWhileOneIsHeldLeavesAWholePage` |
| A screen reader opens it | every action and reaction with its old name, nothing of the page behind | `aScreenReaderHasEveryActionAndNotThePageBehind` |
| 320 dp wide with text 1.6 times as large | nothing cut, the last action can be reached | `onASmallPhoneWithLargeTextEverythingCanBeReached` |
| A page too low for the room (phone lying) | a sheet with the same actions | `onAPageTooLowForTheRoomASheetCarriesTheSame` |
| A tablet | the beads stay at the message | `onATabletTheRoomStaysAtTheMessage` |

## Reactions

| Case | What must happen | Closed by |
|---|---|---|
| A chat is opened in which reactions already stand | nothing is played again | `aReactionThatWasThereIsNotPlayedAgain` |
| Somebody changes the reaction five times quickly | the last one stands, the page comes to rest | `manyReactionsOneAfterTheOtherComeToRest` |
| A touch while a reaction fills the page | goes through to the page | `aTouchGoesThroughAReaction` |

## Deleting, changing, time running out

| Case | What must happen | Closed by |
|---|---|---|
| Deleted for me, then Undo | it stands there again, whole | `deletedForMeAndBroughtBackItStandsThere` |
| Changed twice within a tenth of a second | the last words stand | `twoChangesQuicklyShowTheLast` |
| Its time runs out while one looks | it burns and is gone | `aMessageWhoseTimeRunsOutBurnsAndIsGone` |

## Scrolling through time

| Case | What must happen | Closed by |
|---|---|---|
| A second jump during the first | ends at the message, which stands in the page | `twoJumpsAtOnceEndAtTheLast` |
| One movement begins in the very frame in which the last one ends | it runs, and the message that was looked for is lit | `theMessageThatWasLookedForIsTheOnlyThingInTheLight` |
| The chat is left during a jump | opens whole the next time | `leftWhileThePageFliesItOpensWhole` |
| A fast fling through weeks | the tags swing out and nothing asks for frames | `afterAFlingTheTagsComeToRest` |

## Sheets, questions, rest

| Case | What must happen | Closed by |
|---|---|---|
| A touch on a sheet that still swings | counts | `aSheetCanBeUsedWhileItStillSwings` |
| Yes touched twice | done once | `yesTwiceTearsOnce` |
| Back while the cloth tears | what was said counts, once | `backWhileItTearsDoesNotTakeTheYesBack` |
| Torn less than half way and let go | closes again, nothing is deleted | `tornHalfWayItClosesAgain` |
| Torn with the finger to the end | is a yes | `tornWithTheFingerItIsAYes` |
| Animations are switched off in the phone | everything is in place at once | `withoutMovementEverythingIsInPlaceAtOnce` |
| Nothing happens in an open chat | nothing moves, no frame is asked for | `withMovementTheChatIsStillWhenNothingHappens` |
| How the touch feedback feels in the hand | in step with the movement | PHONE: a virtual phone has no motor that can be felt |
| A second text is shared while the first one is still being sent | its page stays, with its words and the chat that was chosen; both arrive | `aSecondTextThatComesWhileTheFirstIsBeingSentKeepsItsPage` |
| A text is shared in the moment in which another way into the app ends | its page opens | `aSecondTextThatComesInTheMomentTheFirstDoorClosesIsNotForgotten` |
| Send is touched twice on the page for shared things | it is sent once | `sendPressedTwiceSendsOnce` |
| A chat is touched while the page for shared things still moves | it is chosen | `aTapWhileThePageStillMovesChooses` |
| A shared text cannot go, and another page is open by then | it is told, and one touch opens the text again | `aTextThatCannotGoWhileAnotherPageIsOpenIsNotGone` |
| The phone cannot write the message down | the words fall back into the field and can be sent later | `wordsThatCannotBeWrittenDownFallBackIntoTheField` |
| New words stand in the field when the old ones come back | both are there | `newWordsInTheFieldStayBesideThoseThatComeBack` |
| The connection ends while the words are in the air | they are in the field when it is there again | `wordsInTheAirWhenTheConnectionEndsAreKept` |
| A message comes apart, or the days fly past, at the upper edge of the list | nothing is drawn over the title bar and the pinned line | `nothingOfTheListIsEverDrawnOverTheBars` |
| A high message comes apart under another one | the other one stays where it is; the page closes up afterwards | `whileAClothComesApartTheOthersKeepTheirPlace` |
| Taken back for everybody, with older rows waiting above the page | first the cloth, then all rows over the gap glide down together, those that come in from above too | `takenBackForEverybodyThePageGlidesTogether` |
| Several taken back at once | one glide | `severalTakenBackAtOnceGlideTogether` |
| Deleted for me: the whole row goes | its room stays open until the cloth is gone, then it closes softly | `deletedForMeTheWholeRowClosesSoftly` |
| Several deleted for me at once | one glide | `severalDeletedForMeCloseSoftly` |
| The newest one is deleted for me: there is no message below it | the same | `theNewestDeletedForMeClosesSoftly` |
| The first of a day is deleted for me: the next one gets the tag of the day | no row jumps by the height of the tag | `theFirstOfADayDeletedForMeLeavesItsDayToTheNextWithoutAJump` |
| Undo is touched while the gap closes | every row stands where it stood | `broughtBackWhileTheGapClosesEverythingStandsAsBefore` |
| Movement is switched off | the page is closed up in one step | `withoutMovementItIsClosedAtOnce` |
| A forward ends when another page is in front | that page stays | `forwardingThatEndsLateDoesNotTakeThePageThatCameMeanwhile` |
| A group is made when another page is in front by then | that page stays | `aGroupThatIsMadeLateDoesNotTakeThePageThatCameMeanwhile` |
| Any movement over the chat, on a phone without a quick graphics chip | nothing complicated is given to the canvas anew in a frame | `wordsThatFly` and the other tests of ChatWorkTest |
