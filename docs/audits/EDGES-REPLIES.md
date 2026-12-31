# Edge cases: suggested words

Reviewed 28 December 2026 on branch `replies15`. Paths are under `android/app/src/main/java/app/relay/`: `ai/Sayings.kt`, `ai/Habits.kt`, `ai/Rounds.kt`,
`ai/Assistant.kt`, `ui/Suggested.kt`, `ui/LearnedPage.kt`, `core/Offers.kt`. "New": there was nothing of it before.

## An answer to what was said

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| The same question from two people, spelled in two ways | each gets the words this person uses with them | new | `RepliesTest.eachPersonIsAnsweredInTheWordsUsedWithThem` |
| One word in many spellings, in Latin or Tamil letters | read as the same word; words that only look alike stay apart | new | `HabitsTest.oneWordInManySpellings` |
| Several short lines in a row | they are one question, and one answer in several lines is learned line by line | new | `RepliesTest.severalShortLinesBelongTogether` |
| Three answers that say the same | only one of them is shown | new | `RepliesTest.atMostThreeAndNoTwoThatSayTheSame` |
| A new contact | a small start in the language of the chat, and in its spelling | new | `RepliesTest.aNewContactGetsAStartInTheLanguageOfTheChat`; `RepliesTest.theStartTakesOverTheSpellingOfTheChat` |
| Nothing fits | no row at all | new | `RepliesTest.whereNothingFitsNothingIsShown`; `OffersLooksTest.nothingFitsNothingStandsThere` |
| Money, codes, promises, love | nothing is offered and nothing learned | new | `RepliesTest.nothingIsOfferedForMoneySecretsPromisesAndLove` |
| Sad news | never a cheerful answer, and no habit under it | new | `RepliesTest.sadNewsNeverGetsACheerfulAnswer`; `RepliesTest.badNewsIsNoMomentForAHabit` |
| A message that quotes another | it answers the quoted one | new | `RepliesTest.aQuotedMessageIsWhatWasAnswered` |
| What is offered again and again and never taken | it goes down | new | `RepliesTest.whatIsShownAndNeverTakenGoesDown` |
| A model that never answers | it is not asked; the row is there at once | new | `RepliesTest.theRowDoesNotWaitForAModelAndNoneWritesIt` |

## What stays private

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Something said in one chat fits in another | it does not show up there | new | `RepliesTest.whatWasSaidInOneChatNeverShowsUpInAnother` |
| An everyday phrase used with two people, and with three | with two it stays where it is, with three it may be offered to a fourth | new | `RepliesTest.onlyEverydayPhrasesUsedWithThreePeopleCross` |
| Hidden and disappearing chats, blocked people | they teach nothing, have no habits, and are not on the page | new | `RepliesTest.lockedDisappearingAndBlockedChatsTeachNothing`; `RepliesTest.hiddenDisappearingAndBlockedChatsHaveNoHabits` |
| Forwarded words, words under something that opens once | not learned | new | `RepliesTest.messagesThatDisappearAreForwardedOrOpenOnceTeachNothing` |
| Numbers, addresses, links, names of others | never in a suggestion | new | `RepliesTest.neverNumbersCodesAddressesLinksOrNames`; `RoundsTest.neverMoreThanThreeNorWhatIsNobodysBusiness` |
| "da", "anna", "sir" in a group | only to the person they were said to | new | `RepliesTest.formsOfAddressBelongToThePersonAlsoInAGroup` |
| A message is deleted or changed; a chat is emptied; a person is removed | what came from it is forgotten, the notes about it too | new | `RepliesTest.whatIsDeletedOrChangedIsForgotten`; `OffersLooksTest.whatWasNotedGoesWithTheMessage` |
| A backup, a linked phone, the log | none of them gets anything of it | new | `RepliesTest.nothingNotedIsInACopy`; `RepliesTest.nothingIsKeptAndNothingGoesIntoTheLog` |

## Habits

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Written on two days, on three days | a habit from the third day on | new | `RoundsTest.threeDaysMakeAHabitAndTwoDoNot` |
| Written often, but on few of the days | not offered | new | `RoundsTest.whatIsWrittenOnFewOfTheDaysIsNoHabit` |
| A frequent answer | no habit: it is offered under its question only | new | `RoundsTest.anAnswerIsNoHabit` |
| Another hour; already said today | not offered | new | `RoundsTest.onlyAroundItsTimeAndNotTwiceADay` |
| Somebody who is never on time | the while in which it is offered is as wide as they scatter | new | `RoundsTest.theTimeIsAsWideAsThePersonScatters` |
| Work days, Sundays | each on its days | new | `RoundsTest.workDaysAndSundays` |
| Around midnight | one evening is one day, also after twelve | new | `RoundsTest.overMidnight` |
| Another time zone | the habit follows the clock there | new | `RoundsTest.aTravellersHabitsFollowTheLocalTime` |
| "Leaving home" was said; the whole day is late | "reached" comes next, at its distance and not by the clock | new | `RoundsTest.afterLeavingHomeComesReached`; `RoundsTest.theOrderHoldsOnALateDay` |
| A habit ends, or moves by an hour | gone, or followed, within one to two weeks | new | `RoundsTest.aHabitThatStoppedIsGoneWithinTwoWeeks`; `RoundsTest.aLunchThatMovesByAnHourIsFollowedWithinAWeek` |
| Another spelling from now on | it wins after a few times, at once when it was put right by hand | new | `RoundsTest.aNewSpellingWins` |
| Offered every day and written every day | it is not worn out by being offered | new | `RepliesTest.aHabitIsNotWornOutByBeingOffered` |
| Something is told that never gets an answer, or now this one and now that | nothing is offered; silence is learned too | new | `HabitsTest.silenceIsLearnedToo` |
| A habit of the evening and one of the morning | last evening was yesterday, and does not silence the morning | found by measuring | `RoundsTest.anEveningHabitDoesNotSilenceTheMorning` |
| A question right after money or a password | silent until one has answered: it may still be about it | kept | `RepliesTest.afterMoneyItStaysSilentUntilOneAnswers` |
| "Not this one" | never again in this chat | new | `RoundsTest.whatWasRefusedNeverComesBack`; `RepliesTest.notThisOneAndForgetEverything`; `OffersLooksTest.heldLongItNeverComesAgain` |
| Very many notes, a very long chat | at most five thousand notes; as fast as in a short chat | new | `RepliesTest.theNotesAreBounded`; `RepliesTest.aLongChatIsNoSlowerThanAShortOne`; `RepliesTest.aLongChatIsOpenedAsFast` |

## Places and the offer

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Nobody said yes | the position is not even asked for | new | `RepliesTest.placesOnlyAfterAYes` |
| One arrives | what is written on arriving is offered then, and not before | new | `RoundsTest.whatIsWrittenOnArrivingIsOfferedOnArriving` |
| Only the rough position | parts of a town are told apart, not houses | new | `RepliesTest.theRoughPositionTellsPartsOfATownApart` |
| The first day; another offer on the same day; "Not now"; twice | no offer; no offer; once more after three weeks with another example; never again | new | `RepliesTest.placesAreOfferedTwiceAndNeverAgain` |
| No sentence about coming or going | offered from the second week on, with what there is | new | `RepliesTest.atTheLatestInTheSecondWeek` |
| Somebody writes | the offer does not come | new | `OffersLooksTest.itNeverComesWhileSomebodyWrites` |
| A call runs | the offer waits until it is over | new | `RepliesTest.placesAreNotOfferedDuringACall` |
| A place helped for the first time | said once, with the way to change it | new | `RepliesTest.thatAPlaceHelpedIsSaidOnce` |
| Android's no | taken kindly, with the way to change it, and not offered again | new | `OffersLooksTest.androidIsAskedForTheRoughPositionAfterTurnOnAndItsNoIsTakenKindly`; `RepliesTest.afterAnAnswerPlacesAreNotOffered` |
| Arrived where one always writes "reached", and just then on the phone with the same person | told in the call: it is not offered, that evening or at midnight; the next evening it is | new; found by the owner | `RoundsTest.theEveningAtTheHotel`; `RoundsTest.onlyACallAtThatMomentCounts` |
| Written in other words, or past ("got the parcel", "leaving now") | understood in English, Tamil and Tamil in Latin letters: it goes; any other message changes nothing | new | `RoundsTest.whatWasWrittenIsUnderstood` |
| Somebody writes it although they have just spoken | learned after a few days: then it is offered after a call, too | new | `RoundsTest.whatACallMeansIsLearned` |
| Shown and left lying until its time has passed | it goes for that day | new | `RoundsTest.leftLyingItGoes` |
| What one would ask for was just told | it is not asked for | new | `RoundsTest.whatIsAskedForWasJustTold` |
| Asked where one is, and then spoken with each other | no answer is offered any more | new | `RepliesTest.whatWasAskedBeforeACallIsAnswered` |
| Android has not known the position for a quarter of an hour | the place is left out; nothing is searched for | new | PHONE: only a real phone moves; how often Android knows its position without being asked shows in use |

## The row

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| The last message is long | the row stands below it, never over it | new | `OffersLooksTest.itNeverLiesOverTheLastMessage` |
| A tag is touched while the chat is still being opened | the row is thought of once, when the newest message is known, and the touch counts | found by a test | `OffersLooksTest.onOpeningItIsThoughtOfOnce`; `OffersLooksTest.heldLongItNeverComesAgain` |
| A finger lies on a message when the row would open | the row waits until the finger is lifted; the long touch is not lost | found by a test of the chat page | `OffersLooksTest.itWaitsWhileAFingerLiesOnTheMessages`; `ChatEdgesAppTest.anAnswerInProgressSurvivesTheLockAndTurning` |
| Another message comes while it stands there | the page does not move; the tags change | new | `OffersLooksTest.itDoesNotJumpWhenTheNextMessageComes` |
| A tag is touched | its words are in the field and nothing is sent | new | `OffersLooksTest.aTouchPutsTheWordsIntoTheFieldAndTheRowGoes` |
| The narrowest phone, the largest letters, lying, a tablet, night, no movement | nothing cut, everything has a name to be read out | new | `OffersLooksTest.looksOnTheNarrowestPhone`; `OffersLooksTest.looksWithTheLargestLetters`; `OffersLooksTest.looksLying`; `OffersLooksTest.looksOnATablet`; `OffersLooksTest.theCardWithTheLargestLetters` |
| Switched off | no row, and what was in memory is forgotten | new | `RepliesTest.offMeansOff` |
