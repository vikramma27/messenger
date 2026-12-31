# Edge cases: a countdown with a knot for each day

What is in a knot travels ahead, sealed once more with a key of its own. Where the maker wants it so, that key leaves the phone of whoever filled the knot only on its day.

| Case | What holds | Proof |
|---|---|---|
| A knot before its day | shut; nobody can read it, and opening is refused | `ThreadsTest.aSealedKnotOpensOnItsDayAndNotBefore` |
| The app is closed or ended after a knot was opened | it stays open | `ThreadsTest.aSealedKnotOpensOnItsDayAndNotBefore` |
| Day by day, and the phone of the maker is off on the day | the knot waits and says for whose phone; it opens when that phone is back | `ThreadsTest.aPhoneThatIsOffKeepsTheKnotShutUntilItIsBack` |
| All at once, and the phone of the maker is off | opens on time | `ThreadsTest.allAtOnceOpensWithoutTheOtherPhone` |
| The app of the maker sleeps when a day comes | the alarm of the app wakes it, and the key goes | `ThreadAppTest.theAlarmLetsTheKeyGo` |
| A question holds the next knot | shut until an answer is given; any answer counts, the last one stays | `ThreadsTest.aQuestionHoldsTheNextKnot` |
| An empty answer | refused | `ThreadsTest.aQuestionHoldsTheNextKnot` |
| A picture is sent ahead | the service and the phone do not know what it is before its day | `ThreadsTest.aPictureComesAheadAndShowsWhenItsKnotOpens` |
| The message is deleted for everybody | the countdown goes with it on every phone, with its files | `ThreadsTest.aPictureComesAheadAndShowsWhenItsKnotOpens` |
| Everybody in a group fills knots; two want the same one | whoever is first has it; the maker may take it out | `ThreadsTest.everybodyInAGroupTiesAndAnswersAndWhoComesLaterGetsIt` |
| Somebody comes into the group while it runs | gets the countdown and every knot | `ThreadsTest.everybodyInAGroupTiesAndAnswersAndWhoComesLaterGetsIt` |
| It is ended early | what is shut goes everywhere, what was opened stays | `ThreadsTest.everybodyInAGroupTiesAndAnswersAndWhoComesLaterGetsIt` |
| Somebody who may not fills a knot, or speaks for the maker | left out | `ThreadsTest.onlyWhereTheMakerSaysSoOthersTieAndAnswersAreForTheMaker` |
| Answers that are only for the maker | reach nobody else in the group | `ThreadsTest.onlyWhereTheMakerSaysSoOthersTieAndAnswersAreForTheMaker` |
| A knot is changed or emptied before its day | the newest version counts | `ThreadsTest.aKnotIsChangedUntilItsDay` |
| A knot is changed after its day; the message is edited | refused | `ThreadsTest.aKnotIsChangedUntilItsDay` |
| The app ends while a countdown is being made | it is kept, and nobody has got it | `ThreadsTest.aDraftIsKeptAndRefusesWhatCannotBe` |
| The first day went by before it was sent; no title, no day, no knot, a poll with one choice | refused with a sentence | `ThreadsTest.aDraftIsKeptAndRefusesWhatCannotBe` |
| In the notes to oneself | one can surprise oneself, and has to answer one's own question | `ThreadsTest.inTheNotesOneSurprisesOneself` |
| The first phone is off, a second own phone is on | the second one gives the key | `ThreadsTest.theOtherPhoneOfAPersonOpensTheDayAndSeesWhatWasOpened` |
| Opened on one own phone | open on the other one, too | `ThreadsTest.theOtherPhoneOfAPersonOpensTheDayAndSeesWhatWasOpened` |
| The maker deletes it only on their own phone | it ends for the others: its days could never open | `ThreadsTest.whoDeletesItForThemselvesEndsItForTheOther` |
| The chat is deleted | nothing of it stays on the phone | `ThreadsTest.whoDeletesItForThemselvesEndsItForTheOther` |
| The maker is blocked | no key comes in, the knot stays shut and nothing else is held up | `ThreadsTest.aBlockedMakerHoldsNothingUp` |
| A changed app sends nonsense: days without order or without end, knots that do not exist, seals that do not open, the name of another countdown | left out; a knot that cannot be read says so and holds nothing back | `ThreadsTest.nonsenseOfAChangedAppChangesNothing` |
| Something was lost on its way | the page asks the phone it came from, at most every ten minutes | `ThreadsTest.aLostKnotIsAskedFor` |
| An older app | reads the title, and that the newest version is needed | `ThreadsTest.anOlderAppReadsWords` |
| The clocks change while it runs, or the hour does not exist on a day | the same hour by the clock of the maker, the same moment for everybody | `ThreadsTest.theHourStaysTheSameWhenTheClocksChange` |
| Fewer knots than days | spread evenly, the last day always has one | `ThreadsTest.knotsAreSpreadAndTheLastDayAlwaysHasOne` |
| The key of one knot is tried on another | opens nothing | `ThreadsTest.aKeyOpensOnlyItsOwnKnot` |
| Knots with nothing in them | passed over by the time to the next knot | `ThreadsTest.theNextKnotAndTheEnd` |
| The thread is let go before it is drawn far enough | the knot stays shut | `ThreadAppTest.aKnotIsDrawnOpenByFinger` |
| Notifications: a hidden chat, no preview, only names | as much is said as the settings allow; never what is in the knot | `ThreadAppTest.itIsToldQuietlyAndAHiddenChatSaysNothing` |
| Opened while its notification stands | the notification goes | `ThreadAppTest.itIsToldQuietlyAndAHiddenChatSaysNothing` |
| Deleted while its page is open | the page says so | `ThreadAppTest.whatIsDeletedIsSaidOnItsPage` |
| Ended early, or thrown away before it was sent | asked first; nothing is left of a draft | `ThreadAppTest.itIsEndedAndThrownAway` |
| The hour of today is nearly over or past | the first knot is tomorrow | `ThreadAppTest.wordsAndDays` |
| The light in the list of chats | on the day of a knot by the calendar here, not the evening before | `ThreadAppTest.wordsAndDays` |
| A small phone with large letters, night, a tablet | nothing is cut, everything has a name | `ThreadAppTest.looksSmallWithLargeText` |
| The keepsake as a picture | 1080 wide, smaller letters where there is much, no names and no answers | `ThreadAppTest.aQuestionIsAnsweredAndThenTheNextOpens` |
| The hands feel each turn of the knot give way | a short touch at each quarter, a firm one when it opens | PHONE: only a real phone can be felt |
