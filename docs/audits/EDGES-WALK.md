# Edge cases: the walk (steps, distance, calories, time)

Written while the page was built, 28 December 2026. The phone's own counter is looked at now and then, so everything that can happen between two looks
comes first. Then the numbers, the views, the cards, and the invitation. `WalkTest` is plain arithmetic, with a year in the life of four invented
people; `WalkKeptTest` has the database and a second phone; `WalkAppTest` and `WalkLooksTest` have the pages.

## Between two looks at the counter

| Case | What holds | Closed by |
|---|---|---|
| Steps from before it was turned on | not known, not counted, and the page says so | `WalkKeptTest.nothingIsCountedBeforeItIsTurnedOn` |
| Android gives no number at the moment it is turned on | counting begins with the first one that comes | `WalkKeptTest.withoutAFirstLookItBeginsWithTheNextOne` |
| The two looks lie in two quarters of an hour | each quarter gets its share | `WalkTest.stepsGoIntoTheQuarterHoursTheyWereMadeIn` |
| Hours without a look (battery saver, the app was killed) | spread evenly and marked; the page says "in part spread evenly" | `WalkTest.aLongTimeWithoutALookIsSpreadEvenlyAndSaysSo` |
| The phone says when the last step was | after it nobody walked: those quarters are a zero | `WalkTest.afterTheLastStepNobodyWalked` |
| The phone restarts, its counter begins at 0 | the time before is a gap, the new count is kept | `WalkTest.aRestartBeginsAtNothingAndTheTimeBeforeItIsAGap` |
| Off every night | those hours are unknown, no zero, and pull no average down | `WalkTest.aYearOfSomebodyWhoSwitchesThePhoneOffAtNight` |
| A number nobody can walk | left out | `WalkTest.numbersNobodyCanWalkAreLeftOut` |
| The clock is set forwards or back by hand | the time since the start of the phone counts, no step moves | `WalkTest.aClockThatIsSetMovesNoSteps` |
| Another time zone, also in the middle of a day | the clock of the place counts; no step is lost over a year of flights | `WalkTest.anotherTimeZoneCountsByTheClockOfThePlace`, `WalkTest.aYearOfATraveller` |
| Summer time begins and ends | nothing is lost, and the hour that never was is no gap | `WalkTest.summerTimeLosesNothingAndMakesNoGap` |
| Past midnight | a night belongs to the evening it began with: a day goes from 5:00 to 5:00 | `WalkTest.aNightBelongsToTheEveningItBeganWith` |
| Somebody works at night | one shift is one night | `WalkTest.aYearOfSomebodyWhoWorksAtNight` |
| The background gets no number from the phone | nothing is invented; the next look has all of it | `WalkAppTest.aCounterThatSaysNothingInTheBackgroundLosesNothing` |
| The alarm of the quarter hour | does not wake a phone that sleeps, and goes when counting ends | `WalkAppTest.theNextLookComesAfterTheQuarterAndWakesNobody` |
| The real chip: how often it reports, what it costs, how it counts in a pocket | asked for in try-outs with a pretended counter only | PHONE: a virtual phone has no step counter |

## Permission and the counter

| Case | What holds | Closed by |
|---|---|---|
| No counter in the phone | a friendly sentence; nothing on the own page, never an invitation | `WalkAppTest.aPhoneWithoutACounterIsNeverAsked` |
| Refused | what that means, "Ask again", then Android's settings; it goes on by itself when allowed there | `WalkAppTest.refusedItSaysWhatThatMeansAndGoesOnWhenItIsAllowedLater` |
| Taken back later | the page says that it is not counting; what was counted stays | `WalkAppTest.takenBackByAndroidThePageSaysSoAndKeepsWhatWasCounted` |
| Not allowed | the counter is not even asked | `WalkAppTest.whatIsNotAllowedIsNotAsked` |

## Numbers and views

| Case | What holds | Closed by |
|---|---|---|
| Height and weight not said, or impossible | a person in the middle | `WalkTest.whatIsNotSaidOrCannotBeIsAnOrdinaryPerson` |
| An impossible goal or height is typed | the field says what is possible, "Save" waits | `WalkAppTest.aGoalAndWhatOneSaysAboutOneself` |
| Standing still for a part of a quarter | walked for less, not slower | `WalkTest.whoStandsStillForAPartOfItHasWalkedForLess` |
| Today against whole days | compared up to this quarter of an hour, and no average has today in it | `WalkTest.theViewsAndWhatTheyAreComparedWith` |
| A day that is half unknown | counts in no average | `WalkTest.aDayThatIsHalfUnknownDoesNotPullTheAverageDown` |
| A long year, a short month | all days are there; a month is as high as its usual day | `WalkTest.aYearHasAllItsDaysAlsoALongOne` |
| Every part of the day in every view, and the time before | the same numbers as the arithmetic | `WalkAppTest.dayWeekMonthAndYearAndTheirParts` |
| Whoever does not see the band | a slider that says hour after hour | `WalkAppTest.anHourTellsItsNumbersAlsoToWhoeverHearsThem` |
| Smallest phone, largest letters, both, tablet, lying down, night | nothing broken, cut off or without a name | `WalkAppTest.looksOnASmallPhoneInLargeText`, `WalkAppTest.looksOnATablet`, `WalkAppTest.looksLyingDown`, `WalkAppTest.looksAtNight` |

## Cards

| Case | What holds | Closed by |
|---|---|---|
| Something was not chosen | it is not beside the picture, not in what is read out, and no joke or honour betrays it | `WalkLooksTest.nothingThatWasNotChosenIsBetrayedByAWord`, `WalkTest.onlyWhatWasChosenIsWritten` |
| Only the evening is shared | the other phone gets the four hours of the evening and no more | `WalkAppTest.onlyWhatWasChosenIsSentAndOnlyOfTheEvening`, walk:share |
| Nothing is chosen | it cannot be sent, and the page says why | `WalkAppTest.aCardWithNothingOnItCannotBeSent` |
| Numbers from outside that nobody can have walked, or beside something that is no single picture | dropped, the picture stays | `WalkTest.aCardFromOutsideIsBelievedOnlyWhenSomebodyCanHaveWalkedIt`, `WalkKeptTest.theChosenNumbersTravelBesideThePictureAndNothingElse` |
| No step, one step, four million | every walk has a line and an honour | `WalkLooksTest.everyWalkHasALineAndAnHonour` |
| Much, little, words, a photo and stickers on every look | nothing runs over anything else | `WalkLooksTest.everyLookWithMuchWithLittleAndOnAPhoto` |

## Kept and deleted

| Case | What holds | Closed by |
|---|---|---|
| Turned off | asks whether what was counted stays | `WalkAppTest.turnedOffItAsksWhatBecomesOfTheNumbers`, `WalkKeptTest.turnedOffItStaysOrGoes` |
| Delete all | everything goes, counting goes on | `WalkAppTest.deleteAllDeletesAllAndGoesOnCounting` |
| The own copy, and a second phone of the same person | the copy has it, the second phone does not: it has steps of its own | `WalkKeptTest.itGoesIntoTheOwnCopyAndNotToASecondPhone` |
| The database of 1.4.1 | gets the table and keeps everything | `WalkKeptTest.theDatabaseBeforeTheWalkGetsIts` |

## The invitation

| Case | What holds | Closed by |
|---|---|---|
| A new person | one page at the end of the start; Android is asked only after "Turn on" | `WalkAppTest.aNewPersonIsAskedOnceAtTheEndOfTheStart` |
| "Not now" at the start | not again on that day | `WalkAppTest.oneTapLeadsPastTheOfferAndItDoesNotComeRightAgain` |
| A second phone, a restored account | the same page at the same place, also when the old phone has counted | `WalkAppTest.whoComesFromAnotherPhoneIsAskedAtTheSamePlace`, `WalkAppTest.aRestoredAccountThatCountedHasToAskAndroidAgain` |
| After an update from 1.4.1, where nothing of it was stored | at the first opening, and the other offers wait for another day | `WalkAppTest.afterAnUpdateItIsOfferedAtTheFirstOpening`, walk:offer |
| "Not now" twice | never again by itself | `WalkAppTest.askedTwiceAtMost`, `WalkTest.anOfferComesOnceAndOnceMoreAndNeverTwoADay` |
| A chat is open | it waits until the list of chats is there | `WalkAppTest.nobodyIsAskedInAChat` |
