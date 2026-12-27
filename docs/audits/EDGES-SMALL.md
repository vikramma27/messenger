# Edge cases: calling back, played, words with a forward, the bar for bold, leaving quietly, polls with an end

Small things people know from other messengers (27 December 2026). A row is closed by a test that triggers it, by a step on the virtual phone, or it says why it cannot be triggered here.

## Calling back

| case | what happens | closed by |
|---|---|---|
| A missed call stands in the chat | its torn thread ties, and the phone rings the same way (voice or video) | `fromTheChat` |
| The other person is blocked, no longer connected, or the group was left | no button: there is nobody to call | `notWhereNobodyCanBeCalled` |
| Several missed calls of one person, and one already answered by a call back | only the newest one that nobody answered offers it in the list of calls | `fromTheListOfCalls` |
| The narrowest phone, the largest text | in the list the sign takes the place of the words; it says "Call back" to a screen reader | `CallBackTest.onTheNarrowestPhoneWithTheLargestText` |
| Another app sends the same request | nothing rings: the request carries a word only this app knows | `anotherAppCannotRing` |
| The chat is hidden | it is opened with the lock first, then it rings | `aHiddenChatIsOpenedFirst` |
| The chat was deleted meanwhile | a line says so, nothing rings | `aChatThatIsGone` |

## Played

| case | what happens | closed by |
|---|---|---|
| A voice message is played twice, and on again after a pause | the sender hears it once, with the first time | `theSenderHearsWhoListenedAndWhenOnce` |
| One's own voice message, a photo, words | nothing is told | `onlyVoiceMessagesOfOthersCount` |
| Read receipts are off, on either side | nobody hears it, and nobody sees it | `withoutReadReceiptsNobodyHearsIt` |
| A group | the bubble says by how many, the details say who and when | `inAGroupByEachOfThem`, `inAGroupByHowMany` |
| The message is deleted or runs out | what is known about its playing goes with it | `itGoesWithTheMessage` |
| Played on the other phone of the same person | this one knows it too, and the sender still hears it once | `theOwnOtherPhoneKnows` |
| A backup with and without messages | kept with the messages, never without them | `aBackupKeepsIt` |
| The sender has an older app (1.1.0) | it leaves the unknown word out, and the chat goes on | `anOlderAppLeavesItOut`, older:small |

## Words with what is passed on

| case | what happens | closed by |
|---|---|---|
| Several chats at once | each gets the words first, then the messages | `toTwoChats`, `ownWordsGoBeforeWhatIsForwarded` |
| Nothing of the messages is left (deleted, or its file is gone) | the words do not go alone | `ownWordsGoBeforeWhatIsForwarded` |
| No words, or only spaces | as before | `withoutALine` |
| The lock appears while one writes | the words are still there | `theLineOutlivesTheLock` |

## The bar over the keyboard

| case | what happens | closed by |
|---|---|---|
| Touched twice | on, and off again, the words as they were | `onAndOffAgain` |
| Bold inside struck through, two that overlap | they lie over each other; no sign is ever left open | `oneOverTheOther` |
| Several lines, a web address among the words | each line gets its own signs; an address is never changed | `lineByLineAndNeverInAnAddress` |
| Part of a letter with marks, an emoji of several signs | the choice grows to whole letters | `lettersWithMarksStayWhole` |
| A sign that stands in the words already | nothing changes, and a line says why | `offAgainAndWhatCannotBe` |
| Any words, any choice | taking it off again gives back every word | `noWordIsEverLost` |
| The list of chats, a notification, a quote | the words alone, without signs | `theListOfChatsShowsTheWordsAlone` |
| Writing from the right | signs and threads stand on the right side | `fromTheRight` |
| A phone that lies down, with its keyboard | the bar and one line fit | `lyingDownOverTheKeyboard` |
| The other one has an older app | it reads *bold* as bold, and a quote or a list as lines that begin with > and - | older:small |

## Leaving quietly

| case | what happens | closed by |
|---|---|---|
| Several admins | each has the line, the other members have none | `onlyTheAdminsAreTold` |
| The only admin leaves | whoever keeps the group from then on is told, also on a phone that was away | `whoeverKeepsTheGroupIsTold` |
| Somebody who blocked the one who leaves | the list of members is right, no line | `alsoFromSomebodyBlocked` |
| Everybody else is an admin | there is no choice: all of them would be told | `amongAdminsThereIsNoChoice` |
| A member has an older app (1.1.0) | it knows that somebody left and shows its line to everybody there; the question says so before | `anOlderAppUnderstandsThatSomebodyLeft`, older:small |

## Polls with an end, hidden chats, the keyboard

| case | what happens | closed by |
|---|---|---|
| The time comes while one looks at the poll | it closes there | `itClosesWhileOneLooks` |
| Chosen in time, but it arrives after the end | it counts | `aPollClosesByItself` |
| Chosen after the end in an older app, which does not know the end | it does not count in newer apps; the older one shows the poll open until whoever asked closes it | `aPollClosesByItself` |
| A poll is passed on | the question anew, without votes; an end that is over does not go along | `aPollClosesByItself`, `aPollIsPassedOn` |
| A picture of the screen in a hidden chat, or in what was opened out of it | Android refuses it; elsewhere it stays possible | `nobodyTakesAPictureOfAHiddenChat` |
| Names, search, captions, notes | the keyboard is asked to learn nothing, unless the person allows it | `noFieldTeachesTheKeyboard` |

## The thread through Settings, one's own page and the details of a person or a group

| case | what happens | closed by |
|---|---|---|
| A row is touched while the thread still comes down | the touch counts at once; the thread takes none | `aTouchReachesTheRowWhileTheThreadStillComesDown` |
| A touch while the last swing is not over | it begins anew where the finger is, and comes to rest | `aTouchPlucksItAndItComesToRest` |
| The page is held, moved and let go | that is no touch: nothing is plucked | `scrollingIsNoTouch` |
| Back from a page that was opened out of it | everything is tied already, nothing runs a second time | `comingBackEverythingIsTied` |
| "Less movement", or animations switched off in Android | thread and knots stand there from the first picture; a touch moves nothing | `withLessMovementItStandsThereAtOnce` |
| Notifications are switched off | the bell in the cloth becomes the crossed bell | `theSignInTheClothGoesWithTheSwitch` |
| The narrowest phone, the largest text, lying down, a tablet, at night | the thread stays in the margin, no word is cut or covered | `ThreadedTest.onTheSmallestPhoneWithTheLargestLetters`, `ThreadedTest.lyingDown`, `ThreadedTest.onATablet` |
| The handle has no room beside the face: large letters, a narrow phone, 24 characters | face and pencil stand above, the words take the whole card; the handle stays on one line | `theHandleOnTheCardStaysInOnePiece` |

## Questions

| case | what happens | closed by |
|---|---|---|
| A question with much text on a phone that lies down | the cloth is wider and all of it is in sight at once | `QuestionsTest.lyingDown`, `LeaveAppTest.lyingDown` |
| The same with the largest letters | there is room to read, the end comes by scrolling, both buttons stay whole; what goes on fades out at the seam | `lyingDownWithTheLargestLetters`, `QuestionsTest.onTheSmallestPhoneWithTheLargestLetters` |
| Somebody writes a longer question later | the test names it | `noQuestionSaysMoreThanTheOnesTriedHere` |
