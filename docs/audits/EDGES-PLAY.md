# Edge cases: a game in the chat of two people

The word chain, played whenever there is time, over encrypted messages. "Guess what I am doing" of 1.9.0 was taken out again.

| Case | What holds | Proof |
|---|---|---|
| A question to guess that a version from 1.9.0 to 1.9.2 sends, or that lies in the chat already | it is read as plain words, without the promise that a newer app can play it; guesses and answers of older apps are left out | `PlaysTest.anOldQuestionIsPlainWordsAndItsAnswerIsForgotten` |
| Answers to such questions that lie on the phone | taken away at the next start | `PlaysTest.anOldQuestionIsPlainWordsAndItsAnswerIsForgotten` |
| Somebody looks for the question to guess | it stands neither among the games nor on the page of the two | `PlayAppTest.theQuestionToGuessIsGone` |
| The app is renewed while a page is open that the new version no longer has | the pages that another version kept are not opened again, the app begins at the front | `PlayAppTest.pagesKeptByAnotherVersionAreNotOpened` |
| An older app on the other side of a chain | reads the first word, and that the newest version is needed | `PlaysTest.anOlderAppReadsWords` |
| Letters written with several signs, Tamil, accents | counted as a reader counts them, the same on every phone | `PlaysTest.lettersAsAReaderSeesThem` |
| A word with the wrong letter, twice, of two words, or not one's turn | refused with a sentence | `PlaysTest.aThreadGrowsWordByWord` |
| Tamil in a chain of English words | only in a chain of free words | `PlaysTest.tamilWordsInAFreeChain` |
| Words in the wrong order, twice, two at the same place | the same thread on both phones | `PlaysTest.inAnyOrderAndTwiceItIsTheSameThread` |
| A word was lost on its way | the phone asks for it; nobody can say a word for the other one | `PlaysTest.aLostWordIsAskedForAndNobodySpeaksForTheOther` |
| A changed app sends nonsense words | left out, and a true word still fits | `PlaysTest.nonsenseOfAChangedAppChangesNothing` |
| One asks for the end | the other one agrees or refuses, or it is taken back | `PlaysTest.theEndIsAgreedOn` |
| Both ask for the end at once, offline | it is finished | `PlaysTest.bothAskForTheEndAtOnce` |
| Both begin at once; more than five threads | two threads; a sixth is refused | `PlaysTest.bothBeginAtOnceAndTwoThreadsGrow` |
| The chain or the chat is deleted | the thread goes; the other one is told; no deleted chat comes back | `PlaysTest.aDeletedChainEndsOnBothAndNothingComesBack` |
| Blocked in the middle | no word goes, afterwards it goes on | `PlaysTest.whileBlockedNothingGoesAndAfterwardsItGoesOn` |
| A second own phone plays along | the same thread everywhere | `PlaysTest.aSecondPhonePlaysTheSameThread` |
| Reminders at night, twice a day, without end, unwanted | by day, once a day for all threads, three times for one word, off with one switch | `PlaysTest.aReminderComesByDayOnceAndCanBeSwitchedOff` |
| Messages disappear in this chat | the thread stays | `PlaysTest.aChainStaysWhereMessagesDisappear` |
| A thread without end | full after 300 words, and worked out in under a second | `PlaysTest.aLongThreadIsFullInTime` |
| No word comes to mind | a hint after six hours; there is one for every letter | `PlayAppTest.everyLetterHasAHint` |
| The hint in Tamil | only after the wait, and it fits | `PlayAppTest.tamilAndAHintAfterALongWait` |
| A hidden chat | its notification has neither name nor word | `PlayAppTest.aWordIsToldQuietlyAndAHiddenChatSaysNothing` |
| The page is open while the other one deletes the thread | it says so | `PlayAppTest.aDeletedChainIsSaidOnItsPage` |
| A small phone with the largest letters | everything can be read and touched | `PlayAppTest.looksSmallWithLargeText` |
| Many long and short words | none lies on another one, none outside | `PlayAppTest.noWordLiesOnAnother` |
| The reminder on a phone that saves its battery | may come later than planned | PHONE: a real alarm on a real phone |
