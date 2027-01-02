# Edge cases: reminders and wake-ups report back

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Wiped away by hand or with "Clear all" | Android tells the app only that it was wiped away; that is what is told, never "did not look" | `ToldAppTest.wipedOutOfTheNotificationsIsTold`, `waking:told` |
| Opened, wiped away and answered one after the other | each is told once; nothing undoes an answer | `ToldTest.wipedAwayOpenedAndDoneAreEachTold` |
| Opened first, wiped away afterwards | stays opened: it was not avoided | `ToldTest.wipedAwayOpenedAndDoneAreEachTold` |
| Opened, and its notification is gone | before, nobody could answer it any more; now the page and the list ask | `ToldAppTest.wipedOutOfTheNotificationsIsTold`, `ToldAppTest.theListAsksTooAndLaterRingsAgain` |
| Read receipts are off on either side | opened and wiped away are neither sent nor shown; answers always are | `ToldTest.withoutReadReceiptsOnlyAnAnswerIsTold` |
| It rang, and nobody does anything | told after a quarter of an hour, once | `ToldTest.leftLyingIsSaidOnce`, `ToldAppTest.silenceIsToldByItself` |
| The phone is off or without a network | "No word from the phone", once, and put right when it rings after all | `ToldTest.noWordIsSaidAndPutRight` |
| My own phone was off for a day | what is older than six hours is not told, and of several times only the last one | `ToldTest.whatIsLongOverIsNotTold` |
| "Remind again" pressed many times | once a minute, three times for one time of day, for an hour; the other phone counts itself | `ToldTest.onceMoreRingsAgainButNotForEver` |
| "Remind again" after "Done", or turned off there | does not ring | `ToldTest.onceMoreRingsAgainButNotForEver`, `ToldTest.offMeansOffAndIsTold` |
| Somebody else asks for another ringing | left out: only who set it may | `ToldTest.onlyTheOneWhoSetItMayAsk` |
| A reminder somebody turns off | told once, and nobody is waited for any more | `ToldTest.offMeansOffAndIsTold` |
| Six times a day a word is too much | everything, only if it is not done, or nothing: for each reminder | `ToldTest.howMuchToHearIsChosen` |
| A reminder for a group | silence is one piece of news for all, and only who has not answered is rung again | `ToldTest.aGroupIsOnePieceOfNews` |
| News for a hidden chat, or "show nothing" | names nobody, and has no button | `ToldAppTest.hiddenNamesNobody` |
| Several words about one reminder | one notification; the newest takes the place, and reading the page takes it away | `ToldAppTest.theNewsAndOnceMore` |
| A wake-up is wiped away while it rings | it goes on ringing, and the other one hears it | `ToldTest.aWakeUpTellsEachStep`, `ToldAppTest.aWakeUpInWords` |
| A wake-up without "call if nobody answers", and the phone is off | told all the same, without offering a call | `ToldTest.aSilentPhoneIsToldWithoutTheCallToo` |
| A message, a voice message or a photo is wiped away, one by one or with "Clear all" | nobody is told anything; the ticks stay as they were | `ToldAppTest.anOrdinaryNoteWipedAwayTellsNobody`; the check `wiped-away-is-private` |
