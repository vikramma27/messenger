# Edge cases: two games in the chat of two people

"Guess what I am doing" and the word chain. Both are played whenever there is time, over encrypted messages.

| Case | What holds | Proof |
|---|---|---|
| The answer before the guess | not on the guesser's phone: only a seal (SHA-256 with 128 random bits and more), and of a photo only the place where it lies, never its key | `PlaysTest.theAnswerOpensWithTheGuessOnBothPhones` |
| The one who asked is offline when the guess is made | the guess is kept and cannot be changed; the answer opens by itself when that phone is back | `PlaysTest.theOneWhoAskedIsAwayAndTheGuessWaits` |
| The same, as the person sees it | the card says that the answer lies only on the other phone | `PlayAppTest.theOtherPhoneIsOffAndTheAppSaysSo` |
| Both phones restart between question, guess and answer | nothing is lost | `PlaysTest.aRestartInBetweenLosesNothing` |
| A changed app opens another answer than the sealed one | it is not shown, and said; the true one is still taken, and stays | `PlaysTest.anAnswerThatWasChangedIsNotBelieved` |
| Nonsense, a guess for somebody else, a second guess | left out; the first guess counts | `PlaysTest.nonsenseTwiceAndFromTheWrongSideIsLeftOut` |
| The answer arrives before the guess | hidden until the guess | `PlaysTest.anAnswerBeforeItsGuessStaysHidden` |
| The question is deleted | its answer goes with it, a late guess brings nothing back | `PlaysTest.aDeletedQuestionTakesItsAnswerAlong` |
| Both ask at the same moment | two questions, each with its own answer | `PlaysTest.twoQuestionsAtOnceAndNeitherIsLost` |
| Empty, equal or too long choices; editing; blocked | refused with a sentence; a sealed question stays as it was; after unblocking it goes on | `PlaysTest.whatIsAskedHasThreeDifferentChoices` |
| An older app on the other side | reads the three choices, or the first word, and that the newest version is needed | `PlaysTest.anOlderAppReadsWordsAndNeverTheAnswer` |
| Forwarded, or quoted | only the words, neither answer nor photo | `PlaysTest.forwardedAndAnsweredItGivesNothingAway` |
| Editing and forwarding in the menu of the message | not offered | `PlayAppTest.aQuestionCannotBeChangedOrPassedOn` |
| A second phone of the one who asks, or who guesses | the second one can answer while the first is off; the guess is seen on both | `PlaysTest.aSecondPhoneAnswersToo` |
| A finger touches the wrong choice | the guess needs a second touch | `PlayAppTest.theyAskAndIGuessOnceAndThePhotoIsUnveiled` |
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
| Messages disappear in this chat | the thread stays, a question goes | `PlaysTest.aChainStaysWhereMessagesDisappear` |
| A thread without end | full after 300 words, and worked out in under a second | `PlaysTest.aLongThreadIsFullInTime` |
| No word comes to mind | a hint after six hours; there is one for every letter | `PlayAppTest.everyLetterHasAHint` |
| The hint in Tamil | only after the wait, and it fits | `PlayAppTest.tamilAndAHintAfterALongWait` |
| A hidden chat | its notification has neither name nor word | `PlayAppTest.aWordIsToldQuietlyAndAHiddenChatSaysNothing` |
| The page is open while the other one deletes the thread | it says so | `PlayAppTest.aDeletedChainIsSaidOnItsPage` |
| A small phone with the largest letters | everything can be read and touched | `PlayAppTest.looksSmallWithLargeText` |
| Many long and short words | none lies on another one, none outside | `PlayAppTest.noWordLiesOnAnother` |
| The phone that asked sleeps deeply when the guess comes | the message wakes it as every message does; how fast is up to Android and its maker | PHONE: a sleeping phone of a maker that ends apps |
| The reminder on a phone that saves its battery | may come later than planned | PHONE: a real alarm on a real phone |
